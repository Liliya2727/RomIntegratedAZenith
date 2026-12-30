// ---------------- profiler (profile switching, mirrors jni/src/profile/* in AZenith) ----------------
// Profiles write API/current_profile + API/gameinfo and then run the profile
// engine in `cmd::settings` directly. The mode decision is made from binder
// events: a gamelist app in the foreground (IProcessObserver) -> performance,
// battery saver -> eco, everything else -> balanced, with the 10s screen-off
// grace period of the C loop.
use std::collections::BTreeSet;
use std::ffi::c_char;
use std::fs;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc;
use std::sync::Mutex;
use std::thread;
use std::time::{Duration, Instant};

use crate::common::log::{comp, debug, info};
use crate::daemon::state::{saver, screen, write_atomic};

// Digenerate dari Config.toml (lihat Cargo/build.rs dan crate::common::paths).
pub(crate) use crate::common::paths::{CURRENT_PROFILE as PROFILE_FILE, GAMEINFO as GAMEINFO_FILE};

// ProfileMode in AZenith.h
pub(crate) const MODE_PERF: u8 = 1;
pub(crate) const MODE_BALANCED: u8 = 2;
pub(crate) const MODE_ECO: u8 = 3;

const SCREEN_OFF_GRACE: Duration = Duration::from_secs(10);

static CUR: Mutex<u8> = Mutex::new(0); // 0 = nothing applied yet
static AUTO_MODE: AtomicBool = AtomicBool::new(true); // false = manual profile lock
static GLOBAL_DND_ACTIVE: AtomicBool = AtomicBool::new(false); // tracks auto-DND enabled by profiler
static GRACE: Mutex<Option<Instant>> = Mutex::new(None); // screen-off grace period
static TX: Mutex<Option<mpsc::Sender<u8>>> = Mutex::new(None); // profile worker

fn drop_foreground_immediate() -> bool {
    crate::common::prop::getprop("persist.sys.azenithIntg.dropforeground") == "1"
}

fn boost_game_priority(pids: &BTreeSet<i32>) {
    if crate::common::prop::getprop("persist.sys.azenithConfIntg.iosched") != "1" || pids.is_empty() {
        return;
    }
    let pids_vec: Vec<i32> = pids.iter().copied().collect();
    std::thread::spawn(move || {
        // IOPRIO_WHO_PROCESS = 1, IOPRIO_CLASS_BE = 2, prio = 0 (highest best-effort)
        const IOPRIO_WHO_PROCESS: libc::c_int = 1;
        const IOPRIO_BE_HIGH: libc::c_int = (2 << 13) | 0;
        let mut boosted = 0usize;
        for pid in pids_vec {
            if pid <= 0 { continue; }
            unsafe {
                if libc::setpriority(libc::PRIO_PROCESS, pid as libc::id_t, -10) == 0 {
                    boosted += 1;
                }
                let _ = libc::syscall(libc::SYS_ioprio_set, IOPRIO_WHO_PROCESS, pid, IOPRIO_BE_HIGH);
            }
        }
        if boosted > 0 {
            info!(comp::PROFILER, "app_priority: boosted nice=-10 & ionice=BE:0 for {boosted} pid(s)");
        }
    });
}

fn preload_game_pages(pids: &BTreeSet<i32>) {
    if crate::common::prop::getprop("persist.sys.azenithConfIntg.APreload") != "1" || pids.is_empty() {
        return;
    }
    let pid = match pids.iter().next().copied() {
        Some(p) if p > 0 => p,
        _ => return,
    };
    std::thread::spawn(move || {
        let Ok(maps) = fs::read_to_string(format!("/proc/{pid}/maps")) else {
            return;
        };
        let mut files = BTreeSet::new();
        for line in maps.lines() {
            let Some(path) = line.split_whitespace().nth(5) else { continue; };
            if !path.starts_with("/data/app/") {
                continue;
            }
            if path.ends_with(".apk") || path.ends_with(".so") || path.ends_with(".odex") || path.ends_with(".vdex") {
                files.insert(path.to_string());
                if files.len() >= 64 {
                    break;
                }
            }
        }
        let mut warmed = 0usize;
        for path in files {
            if let Ok(file) = fs::File::open(&path) {
                use std::os::unix::io::AsRawFd;
                unsafe {
                    if libc::posix_fadvise(file.as_raw_fd(), 0, 0, libc::POSIX_FADV_WILLNEED) == 0 {
                        warmed += 1;
                    }
                }
            }
        }
        if warmed > 0 {
            info!(comp::PROFILER, "app_preload: warmed page cache for {warmed} mapped file(s) of pid={pid}");
        }
    });
}

fn sync_global_dnd(entering_perf: bool, active_pkg: Option<&str>) {
    if entering_perf {
        let perapp_handles = active_pkg.is_some_and(crate::daemon::perapp::has_dnd_override);
        if !perapp_handles
            && crate::common::prop::getprop("persist.sys.azenithConfIntg.dnd") == "1"
            && !GLOBAL_DND_ACTIVE.swap(true, Ordering::AcqRel)
        {
            std::thread::spawn(|| {
                crate::cmd::utility::set_dnd(true);
                info!(comp::PROFILER, "auto-dnd: enabled for gaming session");
            });
        }
    } else if GLOBAL_DND_ACTIVE.swap(false, Ordering::AcqRel) {
        std::thread::spawn(|| {
            crate::cmd::utility::set_dnd(false);
            info!(comp::PROFILER, "auto-dnd: disabled on leaving performance mode");
        });
    }
}

/// Returns true when `persist.sys.azenithIntg.disabletweak` is "1".
/// When disabled, the profile mode is still decided and written to
/// `current_profile`, but no sysfs/governor/tweak writes happen — including
/// the `initialize` boot phase.
fn disable_tweak() -> bool {
    crate::common::prop::getprop("persist.sys.azenithIntg.disabletweak") == "1"
}

// Worker that applies profiles. A profile writes sysfs and forks helper
// commands, so running it inline would block a binder callback and hold the
// state lock for the whole run; queue it on a dedicated thread instead.
pub(crate) fn init() {
    info!(comp::PROFILER, "profiler initialized");
    let (tx, rx) = mpsc::channel::<u8>();
    *TX.lock().unwrap_or_else(|e| e.into_inner()) = Some(tx);
    thread::spawn(move || {
        let mut last = 0u8;
        while let Ok(mode) = rx.recv() {
            if mode == last { continue; }
            if run_profile(mode) {
                last = mode;
            }
        }
    });
}

fn queue_profile(mode: u8) {
    let tx = TX.lock().unwrap_or_else(|e| e.into_inner()).as_ref().cloned();
    match tx {
        Some(t) => { let _ = t.send(mode); }
        None => { let _ = run_profile(mode); } // init() not called yet
    }
}

pub(crate) fn mode_name(m: u8) -> &'static str {
    match m {
        0 => "none",
        MODE_PERF => "performance",
        MODE_BALANCED => "balanced",
        MODE_ECO => "eco",
        _ => "unknown",
    }
}

// Current profile mode number (0=none, 1=performance, 2=balanced, 3=eco).
pub(crate) fn cur_mode() -> u8 {
    *CUR.lock().unwrap_or_else(|e| e.into_inner())
}

// Name of the profile currently applied (for state.toml).
pub(crate) fn cur_name() -> &'static str {
    mode_name(cur_mode())
}

pub(crate) fn is_auto_mode() -> bool {
    AUTO_MODE.load(Ordering::Acquire)
}

pub(crate) fn set_auto_mode(auto: bool) {
    let prev = AUTO_MODE.swap(auto, Ordering::AcqRel);
    info!(comp::PROFILER, "auto_mode: {} -> {}", prev, auto);
    if auto {
        let mut g = crate::daemon::state::st();
        crate::daemon::state::apply(&mut *g, "auto mode enabled");
    }
}

/// Lock the profiler to a specific manual mode (`1`=performance, `2`=balanced,
/// `3`=eco), disabling auto-switching until `set_auto_mode(true)` is called.
pub(crate) fn set_manual_profile(mode: u8) -> bool {
    if !matches!(mode, MODE_PERF | MODE_BALANCED | MODE_ECO) {
        return false;
    }
    AUTO_MODE.store(false, Ordering::Release);
    *GRACE.lock().unwrap_or_else(|e| e.into_inner()) = None;
    let active = crate::daemon::state::st().active.clone();
    apply(mode, &active, "manual profile");
    crate::daemon::state::refresh_state("manual profile");
    true
}

fn time_str() -> String {
    unsafe {
        let mut t: libc::timespec = std::mem::zeroed();
        libc::clock_gettime(libc::CLOCK_REALTIME, &mut t);
        let mut tm: libc::tm = std::mem::zeroed();
        libc::localtime_r(&t.tv_sec, &mut tm);
        let mut buf = [0u8; 32];
        let n = libc::strftime(buf.as_mut_ptr() as *mut c_char, buf.len(), c"%H:%M:%S".as_ptr(), &tm);
        String::from_utf8_lossy(&buf[..n]).into_owned()
    }
}

fn uid_of(pid: i32) -> i32 {
    fs::read_to_string(format!("/proc/{pid}/status"))
        .ok()
        .and_then(|s| s.lines().find(|l| l.starts_with("Uid:"))
            .and_then(|l| l.split_whitespace().nth(1))
            .and_then(|v| v.parse().ok()))
        .unwrap_or(0)
}

// gameinfo: "<pkg> <pid> <uid>\nTime: HH:MM:SS\n" or "NULL 0 0\nTime: HH:MM:SS\n"
fn write_gameinfo(active: &Option<(String, BTreeSet<i32>)>) {
    let t = time_str();
    let body = match active {
        Some((pkg, pids)) => {
            let pid = pids.iter().next().copied().unwrap_or(0);
            format!("{pkg} {pid} {}\nTime: {t}\n", uid_of(pid))
        }
        None => format!("NULL 0 0\nTime: {t}\n"),
    };
    write_atomic(GAMEINFO_FILE, &body);
}

// The profiler functions live in `cmd::settings`; call them in this process so
// the daemon stays one binary and profile state (governor, debug flags) is
// shared instead of being lost between re-exec'd children.
fn run_profile(mode: u8) -> bool {
    if disable_tweak() {
        info!(comp::PROFILER, "disabletweak=1, skipping profile apply mode={}", mode_name(mode));
        return false;
    }
    let t = Instant::now();
    crate::cmd::settings::apply_mode(mode);
    info!(comp::PROFILER, "profile apply finished mode={} in {:.0?}", mode_name(mode), t.elapsed());
    true
}

// Boot phase: mode 0 — the governor/IO/Mali init, thermal, networking,
// kernel/VM tweaks, FSTrim and prefs that the one-shot shell script
// (AZenith_config) used to run. The daemon owns it now so a fork without that
// script still gets it.
//
// Called once from `main` *before the binder thread pool starts*, on purpose:
// after that a callback can reach `queue_profile`, which either hands the
// profile to the worker (racing this call) or runs it synchronously on the
// callback thread (because `TX` is not set yet) — either way a profile could be
// applied before `initialize` had a chance to seed the governor defaults.
pub(crate) fn run_initialize() {
    let _ = run_profile(0);
}

fn apply(mode: u8, active: &Option<(String, BTreeSet<i32>)>, why: &str) {
    let from = {
        let mut c = CUR.lock().unwrap_or_else(|e| e.into_inner());
        let f = *c;
        *c = mode;
        f
    };
    info!(comp::PROFILER, "profile: [{}] -> [{}] ({why})", mode_name(from), mode_name(mode));
    if mode == MODE_PERF {
        if let Some((pkg, pids)) = active {
            crate::daemon::perapp::apply_for_game(pkg);
            sync_global_dnd(true, Some(pkg.as_str()));
            boost_game_priority(pids);
            preload_game_pages(pids);
        } else {
            sync_global_dnd(true, None);
        }
    } else {
        crate::daemon::perapp::restore_active();
        sync_global_dnd(false, None);
    }
    write_gameinfo(active);
    write_atomic(PROFILE_FILE, &format!("{mode}\n"));
    queue_profile(mode);
    broadcast_profile_change(mode, active, is_auto_mode());
}

fn broadcast_profile_change(mode: u8, active: &Option<(String, BTreeSet<i32>)>, is_auto: bool) {
    let mode_str = mode_name(mode);
    let mode_num = mode.to_string();
    let auto_str = if is_auto { "true" } else { "false" };
    let pkg_opt = match active {
        Some((pkg, _)) if !pkg.is_empty() && pkg != "NULL" => Some(pkg.clone()),
        _ => None,
    };
    std::thread::spawn(move || {
        // 1. Existing ROM overlay broadcast
        let mut cmd = std::process::Command::new("/system/bin/am");
        cmd.env("PATH", crate::common::shell::PATH)
            .args([
                "broadcast",
                "--user", "0",
                "-a", "com.rianixia.settings.SHOW_NOTIFICATION",
                "-n", "com.rianixia.settings.overlay/com.rianixia.settings.overlay.OverlayService",
                "--es", "category", "azenith",
                "--es", "profile", mode_str,
            ]);
        if let Some(ref pkg) = pkg_opt {
            cmd.args(["--es", "pkg", pkg]);
        }
        let _ = cmd
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status();

        // 2. AZenithSpace profile notification + auto-switch toast + sidepanel trigger
        let mut space_cmd = std::process::Command::new("/system/bin/am");
        space_cmd.env("PATH", crate::common::shell::PATH)
            .args([
                "broadcast",
                "--user", "0",
                "-a", "com.android.azenithspace.ACTION_PROFILE_CHANGED",
                "-n", "com.android.azenithspace/.SidePanelReceiver",
                "--es", "profile", mode_str,
                "--ei", "mode", &mode_num,
                "--ez", "auto", auto_str,
            ]);
        if let Some(ref pkg) = pkg_opt {
            space_cmd.args(["--es", "pkg", pkg]);
        }
        let _ = space_cmd
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status();
    });
}

// Decide the profile from the current state. Called after every foreground/died/status change.
pub(crate) fn checkup(active: &Option<(String, BTreeSet<i32>)>, why: &str) {
    if !is_auto_mode() {
        debug!(comp::PROFILER, "auto_mode=false, keeping manual profile [{}] ({why})", cur_name());
        return;
    }
    let cur = *CUR.lock().unwrap_or_else(|e| e.into_inner());
    let screen_off = screen() == "off";
    let saver_on = saver() == "on";

    let want = if active.is_some() && !screen_off {
        MODE_PERF
    } else if saver_on {
        MODE_ECO
    } else {
        MODE_BALANCED
    };

    // Screen off while a game is running: keep performance for 10s (grace period),
    // unless `persist.sys.azenithIntg.dropforeground` is "1" (immediate drop).
    let mut grace = GRACE.lock().unwrap_or_else(|e| e.into_inner());
    if cur == MODE_PERF && want != MODE_PERF && active.is_some() && screen_off && !drop_foreground_immediate() {
        match *grace {
            None => {
                *grace = Some(Instant::now());
                info!(comp::PROFILER, "screen off grace period started (timeout=10s, keep performance)");
            }
            Some(t) => debug!(comp::PROFILER, "grace period active {:.0}s ({why})", t.elapsed().as_secs_f32()),
        }
        return;
    }
    *grace = None;

    if want == cur {
        debug!(comp::PROFILER, "profile unchanged [{}] ({why})", mode_name(want));
        return;
    }
    apply(want, active, why);
}

// Called from the status poll cycle: drops performance once the grace period expires.
pub(crate) fn tick() {
    let expired = {
        let g = GRACE.lock().unwrap_or_else(|e| e.into_inner());
        matches!(*g, Some(t) if t.elapsed() >= SCREEN_OFF_GRACE)
    };
    if !expired { return; }
    info!(comp::PROFILER, "grace period expired, dropping performance");
    *GRACE.lock().unwrap_or_else(|e| e.into_inner()) = None;
    let mut g = crate::daemon::state::st();
    crate::daemon::state::apply(&mut *g, "grace period expired");
}
