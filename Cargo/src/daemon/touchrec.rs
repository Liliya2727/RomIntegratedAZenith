//! Native touchscreen recorder (`/dev/input/eventX` evdev) and playback engine
//! (`/dev/uinput` virtual multitouch touchscreen), zero external JSON crate.
//!
//! Exposed to `AZenithSpace` over Binder AIDL v7 (`startTouchRecord`,
//! `playTouchMacro`, `stopTouchMacro`) — 0% `libsu`.

use std::fs::{self, OpenOptions};
use std::io::Write;
use std::mem;
use std::os::unix::io::{AsRawFd, RawFd};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::thread;
use std::time::{Duration, Instant};

use crate::common::log::{comp, info, warn};

const EV_SYN: u16 = 0x00;
const EV_KEY: u16 = 0x01;
const EV_ABS: u16 = 0x03;

const SYN_REPORT: u16 = 0x00;
const BTN_TOUCH: u16 = 0x14a;

const ABS_MT_SLOT: u16 = 0x2f;
const ABS_MT_TOUCH_MAJOR: u16 = 0x30;
const ABS_MT_POSITION_X: u16 = 0x35;
const ABS_MT_POSITION_Y: u16 = 0x36;
const ABS_MT_TRACKING_ID: u16 = 0x39;
const ABS_MT_PRESSURE: u16 = 0x3a;

const INPUT_PROP_DIRECT: libc::c_ulong = 0x01;
const BUS_VIRTUAL: u16 = 0x06;
const MAX_RECORD_EVENTS: usize = 500_000;

const IOC_NONE: u32 = 0;
const IOC_WRITE: u32 = 1;
const IOC_READ: u32 = 2;

const fn ioc(dir: u32, ty: u8, nr: u8, size: usize) -> libc::c_ulong {
    (((dir as u64) << 30) | (((size as u64) & 0x3fff) << 16) | ((ty as u64) << 8) | (nr as u64))
        as libc::c_ulong
}
const fn io_req(ty: u8, nr: u8) -> libc::c_ulong { ioc(IOC_NONE, ty, nr, 0) }
const fn iow(ty: u8, nr: u8, size: usize) -> libc::c_ulong { ioc(IOC_WRITE, ty, nr, size) }
const fn ior(ty: u8, nr: u8, size: usize) -> libc::c_ulong { ioc(IOC_READ, ty, nr, size) }

const UI_DEV_CREATE: libc::c_ulong = io_req(b'U', 1);
const UI_DEV_DESTROY: libc::c_ulong = io_req(b'U', 2);
const UI_DEV_SETUP: libc::c_ulong = iow(b'U', 3, mem::size_of::<UinputSetup>());
const UI_ABS_SETUP: libc::c_ulong = iow(b'U', 4, mem::size_of::<UinputAbsSetup>());
const UI_SET_EVBIT: libc::c_ulong = iow(b'U', 100, mem::size_of::<libc::c_int>());
const UI_SET_KEYBIT: libc::c_ulong = iow(b'U', 101, mem::size_of::<libc::c_int>());
const UI_SET_ABSBIT: libc::c_ulong = iow(b'U', 103, mem::size_of::<libc::c_int>());
const UI_SET_PROPBIT: libc::c_ulong = iow(b'U', 110, mem::size_of::<libc::c_int>());

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct InputEvent {
    tv_sec: libc::c_long,
    tv_usec: libc::c_long,
    ev_type: u16,
    code: u16,
    value: i32,
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct InputAbsInfo {
    value: i32,
    minimum: i32,
    maximum: i32,
    fuzz: i32,
    flat: i32,
    resolution: i32,
}

#[repr(C)]
#[derive(Clone, Copy)]
struct InputId {
    bustype: u16,
    vendor: u16,
    product: u16,
    version: u16,
}

#[repr(C)]
#[derive(Clone, Copy)]
struct UinputSetup {
    id: InputId,
    name: [libc::c_char; 80],
    ff_effects_max: u32,
}

#[repr(C)]
#[derive(Clone, Copy)]
struct UinputAbsSetup {
    code: u16,
    absinfo: InputAbsInfo,
}

static STOP_SIGNAL: AtomicBool = AtomicBool::new(false);
static BUSY: AtomicBool = AtomicBool::new(false);

fn bit_is_set(buf: &[u8], bit: usize) -> bool {
    let idx = bit / 8;
    let mask = 1u8 << (bit % 8);
    idx < buf.len() && (buf[idx] & mask) != 0
}

fn find_touchscreen_dev() -> Option<(String, i32, i32)> {
    let mut best: Option<(String, i32, i32)> = None;
    for i in 0..32 {
        let path = format!("/dev/input/event{i}");
        let Ok(file) = OpenOptions::new().read(true).open(&path) else {
            continue;
        };
        let fd = file.as_raw_fd();
        let mut ev_bits = [0u8; 8];
        let mut abs_bits = [0u8; 16];
        unsafe {
            if libc::ioctl(fd, ior(b'E', 0x20, ev_bits.len()) as _, ev_bits.as_mut_ptr()) < 0 {
                continue;
            }
            if !bit_is_set(&ev_bits, EV_ABS as usize) {
                continue;
            }
            if libc::ioctl(fd, ior(b'E', 0x23, abs_bits.len()) as _, abs_bits.as_mut_ptr()) < 0 {
                continue;
            }
        }
        if !bit_is_set(&abs_bits, ABS_MT_POSITION_X as usize)
            || !bit_is_set(&abs_bits, ABS_MT_POSITION_Y as usize)
        {
            continue;
        }
        let mut abs_x = InputAbsInfo::default();
        let mut abs_y = InputAbsInfo::default();
        unsafe {
            let _ = libc::ioctl(
                fd,
                ior(b'E', 0x40 + ABS_MT_POSITION_X as u8, mem::size_of::<InputAbsInfo>()) as _,
                &mut abs_x,
            );
            let _ = libc::ioctl(
                fd,
                ior(b'E', 0x40 + ABS_MT_POSITION_Y as u8, mem::size_of::<InputAbsInfo>()) as _,
                &mut abs_y,
            );
        }
        if abs_x.maximum > 0 && abs_y.maximum > 0 {
            best = Some((path, abs_x.maximum, abs_y.maximum));
            break;
        }
    }
    best
}

pub(crate) struct TouchRecording {
    pub(crate) max_x: i32,
    pub(crate) max_y: i32,
    pub(crate) duration_ms: u64,
    pub(crate) events: Vec<(u64, u16, u16, i32)>,
}

pub(crate) fn serialize_recording(rec: &TouchRecording) -> String {
    let mut s = String::with_capacity(64 + rec.events.len() * 24);
    s.push_str(&format!(
        "{{\"version\":1,\"max_x\":{},\"max_y\":{},\"duration_ms\":{},\"events\":[",
        rec.max_x, rec.max_y, rec.duration_ms
    ));
    for (idx, &(t, ty, code, val)) in rec.events.iter().enumerate() {
        if idx > 0 {
            s.push(',');
        }
        s.push_str(&format!("[{t},{ty},{code},{val}]"));
    }
    s.push_str("]}");
    s
}

fn extract_json_i64(s: &str, key: &str) -> Option<i64> {
    let needle = format!("\"{key}\":");
    let pos = s.find(&needle)? + needle.len();
    let rest = s[pos..].trim_start();
    let end = rest
        .find(|c: char| !c.is_ascii_digit() && c != '-')
        .unwrap_or(rest.len());
    rest[..end].parse().ok()
}

pub(crate) fn parse_recording(raw: &str) -> Option<TouchRecording> {
    let max_x = extract_json_i64(raw, "max_x").unwrap_or(1080) as i32;
    let max_y = extract_json_i64(raw, "max_y").unwrap_or(2400) as i32;
    let duration_ms = extract_json_i64(raw, "duration_ms").unwrap_or(0).max(0) as u64;
    let ev_pos = raw.find("\"events\":")?;
    let arr_start = raw[ev_pos..].find('[')? + ev_pos + 1;
    let mut events = Vec::new();
    let bytes = raw.as_bytes();
    let mut i = arr_start;
    while i < bytes.len() {
        while i < bytes.len() && bytes[i] != b'[' && bytes[i] != b']' {
            i += 1;
        }
        if i >= bytes.len() || bytes[i] == b']' {
            break;
        }
        let start = i + 1;
        let Some(rel_end) = raw[start..].find(']') else {
            break;
        };
        let chunk = &raw[start..start + rel_end];
        let mut parts = chunk.split(',').map(str::trim);
        if let (Some(t), Some(ty), Some(c), Some(v)) =
            (parts.next(), parts.next(), parts.next(), parts.next())
        {
            if let (Ok(t), Ok(ty), Ok(c), Ok(v)) = (
                t.parse::<u64>(),
                ty.parse::<u16>(),
                c.parse::<u16>(),
                v.parse::<i32>(),
            ) {
                events.push((t, ty, c, v));
            }
        }
        i = start + rel_end + 1;
    }
    Some(TouchRecording { max_x, max_y, duration_ms, events })
}

fn make_app_readable(path: &str) {
    use std::os::unix::fs::{MetadataExt, PermissionsExt};
    let _ = fs::set_permissions(path, fs::Permissions::from_mode(0o666));
    if let Some(parent) = Path::new(path).parent() {
        if let Ok(meta) = fs::metadata(parent) {
            if let Ok(c) = std::ffi::CString::new(path) {
                unsafe {
                    libc::chown(c.as_ptr(), meta.uid(), meta.gid());
                }
            }
        }
    }
}

fn write_status(path: &str, msg: &str) {
    if !path.is_empty() {
        if fs::write(path, msg).is_ok() {
            make_app_readable(path);
        }
    }
}

fn is_safe_macro_path(path: &str) -> bool {
    !path.is_empty() && !path.contains("..") && path.starts_with('/')
}

pub(crate) fn start_record(out_path: String, status_path: String, stop_flag_path: String) -> bool {
    if !is_safe_macro_path(&out_path) {
        return false;
    }
    if BUSY.swap(true, Ordering::AcqRel) {
        return false;
    }
    STOP_SIGNAL.store(false, Ordering::Release);

    thread::spawn(move || {
        let res = run_record_blocking(&out_path, &status_path, &stop_flag_path);
        BUSY.store(false, Ordering::Release);
        if let Err(e) = res {
            warn!(comp::DAEMON, "touchrec record failed: {e}");
            write_status(&status_path, &format!("error:{e}"));
        }
    });
    true
}

fn run_record_blocking(out_path: &str, status_path: &str, stop_flag_path: &str) -> Result<(), String> {
    let (dev_path, max_x, max_y) =
        find_touchscreen_dev().ok_or_else(|| "No touchscreen device found".to_string())?;
    let file = OpenOptions::new()
        .read(true)
        .open(&dev_path)
        .map_err(|e| format!("open {dev_path}: {e}"))?;
    let fd = file.as_raw_fd();
    unsafe {
        let flags = libc::fcntl(fd, libc::F_GETFL);
        libc::fcntl(fd, libc::F_SETFL, flags | libc::O_NONBLOCK);
    }

    write_status(status_path, "standby");
    let mut events: Vec<(u64, u16, u16, i32)> = Vec::with_capacity(4096);
    let mut first_touch_at: Option<Instant> = None;
    let ev_size = mem::size_of::<InputEvent>();

    loop {
        if STOP_SIGNAL.load(Ordering::Acquire)
            || (!stop_flag_path.is_empty() && Path::new(stop_flag_path).exists())
        {
            break;
        }
        let mut pfd = libc::pollfd { fd, events: libc::POLLIN, revents: 0 };
        let pr = unsafe { libc::poll(&mut pfd, 1, 50) };
        if pr <= 0 {
            continue;
        }
        let mut ev = InputEvent::default();
        loop {
            let n = unsafe { libc::read(fd, (&mut ev as *mut InputEvent).cast(), ev_size) };
            if n != ev_size as isize {
                break;
            }
            if ev.ev_type != EV_ABS && ev.ev_type != EV_KEY && ev.ev_type != EV_SYN {
                continue;
            }
            let start = match first_touch_at {
                Some(t) => t,
                None => {
                    let is_touch_down = (ev.ev_type == EV_ABS && ev.code == ABS_MT_TRACKING_ID && ev.value >= 0)
                        || (ev.ev_type == EV_KEY && ev.code == BTN_TOUCH && ev.value == 1);
                    if !is_touch_down {
                        continue;
                    }
                    let now = Instant::now();
                    first_touch_at = Some(now);
                    write_status(status_path, "recording");
                    now
                }
            };
            let t_us = start.elapsed().as_micros() as u64;
            events.push((t_us, ev.ev_type, ev.code, ev.value));
            if events.len() >= MAX_RECORD_EVENTS {
                break;
            }
        }
        if events.len() >= MAX_RECORD_EVENTS {
            break;
        }
    }

    if events.is_empty() {
        write_status(status_path, "error:No touch input recorded");
        return Ok(());
    }
    let duration_ms = events.last().map(|e| e.0 / 1000).unwrap_or(0);
    let rec = TouchRecording { max_x, max_y, duration_ms, events };
    let json = serialize_recording(&rec);
    if let Some(parent) = Path::new(out_path).parent() {
        let _ = fs::create_dir_all(parent);
    }
    fs::write(out_path, json).map_err(|e| format!("write {out_path}: {e}"))?;
    make_app_readable(out_path);
    write_status(status_path, "done");
    info!(comp::DAEMON, "touchrec saved {out_path} ({} ms)", rec.duration_ms);
    Ok(())
}

fn emit_uinput(fd: RawFd, ev_type: u16, code: u16, value: i32) {
    let ev = InputEvent { tv_sec: 0, tv_usec: 0, ev_type, code, value };
    unsafe {
        let _ = libc::write(fd, (&ev as *const InputEvent).cast(), mem::size_of::<InputEvent>());
    }
}

pub(crate) fn start_play(
    file_path: String,
    speed: f32,
    loop_count: i32,
    stop_flag_path: String,
) -> bool {
    if !is_safe_macro_path(&file_path) || !Path::new(&file_path).is_file() {
        return false;
    }
    if BUSY.swap(true, Ordering::AcqRel) {
        return false;
    }
    STOP_SIGNAL.store(false, Ordering::Release);
    let speed = speed.clamp(0.5, 2.0);

    thread::spawn(move || {
        let res = run_play_blocking(&file_path, speed, loop_count, &stop_flag_path);
        BUSY.store(false, Ordering::Release);
        if let Err(e) = res {
            warn!(comp::DAEMON, "touchrec play failed: {e}");
        }
    });
    true
}

fn open_uinput_fallback(max_x: i32, max_y: i32) -> Result<fs::File, String> {
    let uinput = OpenOptions::new()
        .write(true)
        .open("/dev/uinput")
        .map_err(|e| format!("open /dev/uinput: {e}"))?;
    let fd = uinput.as_raw_fd();
    unsafe {
        libc::ioctl(fd, UI_SET_EVBIT as _, EV_SYN as libc::c_int);
        libc::ioctl(fd, UI_SET_EVBIT as _, EV_KEY as libc::c_int);
        libc::ioctl(fd, UI_SET_EVBIT as _, EV_ABS as libc::c_int);
        libc::ioctl(fd, UI_SET_KEYBIT as _, BTN_TOUCH as libc::c_int);
        libc::ioctl(fd, UI_SET_PROPBIT as _, INPUT_PROP_DIRECT);
        for code in [
            ABS_MT_SLOT,
            ABS_MT_TRACKING_ID,
            ABS_MT_POSITION_X,
            ABS_MT_POSITION_Y,
            ABS_MT_TOUCH_MAJOR,
            ABS_MT_PRESSURE,
        ] {
            libc::ioctl(fd, UI_SET_ABSBIT as _, code as libc::c_int);
        }
        let abs_setups = [
            (ABS_MT_SLOT, 0, 9),
            (ABS_MT_TRACKING_ID, 0, 65535),
            (ABS_MT_POSITION_X, 0, max_x.max(1)),
            (ABS_MT_POSITION_Y, 0, max_y.max(1)),
            (ABS_MT_TOUCH_MAJOR, 0, 255),
            (ABS_MT_PRESSURE, 0, 255),
        ];
        for (code, min, max) in abs_setups {
            let setup = UinputAbsSetup {
                code,
                absinfo: InputAbsInfo { minimum: min, maximum: max, ..Default::default() },
            };
            libc::ioctl(fd, UI_ABS_SETUP as _, &setup);
        }
        let mut dev_setup = UinputSetup {
            id: InputId { bustype: BUS_VIRTUAL, vendor: 0x18d1, product: 0x4ee7, version: 1 },
            name: [0; 80],
            ff_effects_max: 0,
        };
        for (i, &b) in b"azenith-touch-macro".iter().enumerate() {
            dev_setup.name[i] = b as libc::c_char;
        }
        libc::ioctl(fd, UI_DEV_SETUP as _, &dev_setup);
        libc::ioctl(fd, UI_DEV_CREATE as _);
    }
    thread::sleep(Duration::from_millis(80));
    Ok(uinput)
}

fn run_play_blocking(
    file_path: &str,
    speed: f32,
    loop_count: i32,
    stop_flag_path: &str,
) -> Result<(), String> {
    let raw = fs::read_to_string(file_path).map_err(|e| format!("read {file_path}: {e}"))?;
    let rec = parse_recording(&raw).ok_or_else(|| "Invalid macro JSON".to_string())?;
    if rec.events.is_empty() {
        return Ok(());
    }

    // Prefer writing directly to the physical touchscreen evdev (so Android's
    // InputReader routes touches to the active display with zero .idc issues).
    // Offset MT slots by +5 on physical evdev so real fingers (slots 0..4) don't collide.
    let phys_open = find_touchscreen_dev().and_then(|(dev_path, _, _)| {
        OpenOptions::new().read(true).write(true).open(&dev_path).ok().map(|f| (f, dev_path))
    });

    let (mut dev_file, is_uinput, slot_offset) = match phys_open {
        Some((f, path)) => {
            info!(comp::DAEMON, "touchrec play via physical evdev {path}");
            (f, false, 5i32)
        }
        None => {
            let f = open_uinput_fallback(rec.max_x, rec.max_y)?;
            info!(comp::DAEMON, "touchrec play via /dev/uinput fallback");
            (f, true, 0i32)
        }
    };
    let fd = dev_file.as_raw_fd();

    let infinite = loop_count <= 0;
    let mut done_loops = 0i32;
    let mut tracking_base = 40_000i32;

    'outer: while infinite || done_loops < loop_count {
        let loop_start = Instant::now();
        if !is_uinput {
            // Ensure first frame targets our offset slot even if recording omitted initial ABS_MT_SLOT
            emit_uinput(fd, EV_ABS, ABS_MT_SLOT, slot_offset);
        }
        for &(t_us, ev_type, code, value) in &rec.events {
            if STOP_SIGNAL.load(Ordering::Acquire)
                || (!stop_flag_path.is_empty() && Path::new(stop_flag_path).exists())
            {
                break 'outer;
            }
            let target_us = (t_us as f64 / speed as f64) as u64;
            let elapsed_us = loop_start.elapsed().as_micros() as u64;
            if target_us > elapsed_us {
                thread::sleep(Duration::from_micros(target_us - elapsed_us));
            }
            let out_val = if !is_uinput && ev_type == EV_ABS && code == ABS_MT_SLOT {
                (value.clamp(0, 4) + slot_offset).min(9)
            } else if !is_uinput && ev_type == EV_ABS && code == ABS_MT_TRACKING_ID && value >= 0 {
                tracking_base = tracking_base.wrapping_add(1).abs().max(10_000);
                tracking_base
            } else if !is_uinput && ev_type == EV_KEY && code == BTN_TOUCH && value == 0 {
                // Skip BTN_TOUCH=0 on physical evdev so we don't cancel a real finger
                continue;
            } else {
                value
            };
            emit_uinput(fd, ev_type, code, out_val);
        }
        done_loops += 1;
    }

    // Always emit clean release for all playback slots before finishing.
    if is_uinput {
        emit_uinput(fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        emit_uinput(fd, EV_KEY, BTN_TOUCH, 0);
        emit_uinput(fd, EV_SYN, SYN_REPORT, 0);
    } else {
        for slot in slot_offset..=9 {
            emit_uinput(fd, EV_ABS, ABS_MT_SLOT, slot);
            emit_uinput(fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        }
        emit_uinput(fd, EV_ABS, ABS_MT_SLOT, 0);
        emit_uinput(fd, EV_SYN, SYN_REPORT, 0);
    }
    let _ = dev_file.flush();
    if is_uinput {
        unsafe {
            libc::ioctl(fd, UI_DEV_DESTROY as _);
        }
    }
    Ok(())
}

pub(crate) fn stop_all() -> bool {
    STOP_SIGNAL.store(true, Ordering::Release);
    true
}

#[cfg(test)]
mod tests {
    use super::{parse_recording, serialize_recording, TouchRecording};

    #[test]
    fn roundtrips_touch_recording_json() {
        let rec = TouchRecording {
            max_x: 1080,
            max_y: 2400,
            duration_ms: 420,
            events: vec![(0, 3, 53, 500), (16000, 0, 0, 0)],
        };
        let json = serialize_recording(&rec);
        let parsed = parse_recording(&json).expect("parse");
        assert_eq!(parsed.max_x, 1080);
        assert_eq!(parsed.max_y, 2400);
        assert_eq!(parsed.duration_ms, 420);
        assert_eq!(parsed.events, rec.events);
    }
}
