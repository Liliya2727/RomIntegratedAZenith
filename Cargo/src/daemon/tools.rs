//! Phase 6 daemon-side tools exposed over Binder AIDL v5:
//! - Live FPS sampling (`live_fps`)
//! - Bypass / standby charging (`set_bypass_charging`, `is_bypass_charging`)
//! - Screenshot (`take_screenshot`)
//! - Screen recorder (`start_screen_record`, `stop_screen_record`, `screen_record_state`)

use std::ffi::c_char;
use std::fs;
use std::path::Path;
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use crate::common::log::{comp, info, warn};

// ---------------- Timestamp helper ----------------

fn timestamp_slug() -> String {
    unsafe {
        let mut t: libc::timespec = std::mem::zeroed();
        libc::clock_gettime(libc::CLOCK_REALTIME, &mut t);
        let mut tm: libc::tm = std::mem::zeroed();
        libc::localtime_r(&t.tv_sec, &mut tm);
        let mut buf = [0u8; 32];
        let n = libc::strftime(
            buf.as_mut_ptr() as *mut c_char,
            buf.len(),
            c"%Y%m%d_%H%M%S".as_ptr(),
            &tm,
        );
        String::from_utf8_lossy(&buf[..n]).into_owned()
    }
}

fn now_epoch_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

// ---------------- Live FPS sampler ----------------

struct FpsCache {
    last_fps: i32,
    sampled_at: Option<Instant>,
    cached_pkg: String,
    cached_layer: String,
    timestats_enabled: bool,
    prev_total_frames: Option<(u64, Instant)>,
}

static FPS_CACHE: Mutex<FpsCache> = Mutex::new(FpsCache {
    last_fps: 0,
    sampled_at: None,
    cached_pkg: String::new(),
    cached_layer: String::new(),
    timestats_enabled: false,
    prev_total_frames: None,
});

/// Parse cumulative `totalFrames = <N>` from `SurfaceFlinger --timestats -dump`.
pub(crate) fn parse_sf_timestats_total_frames(raw: &str) -> Option<u64> {
    for line in raw.lines() {
        let trimmed = line.trim();
        if let Some(rest) = trimmed.strip_prefix("totalFrames = ") {
            if let Ok(n) = rest.trim().parse::<u64>() {
                return Some(n);
            }
        }
    }
    None
}

fn dump_sf_timestats(args: &[&str]) -> Option<String> {
    crate::daemon::rbinder::dump_service("SurfaceFlinger", args).or_else(|| {
        let mut cmd_args = Vec::with_capacity(args.len() + 1);
        cmd_args.push("SurfaceFlinger");
        cmd_args.extend_from_slice(args);
        Command::new("/system/bin/dumpsys")
            .args(&cmd_args)
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .output()
            .ok()
            .filter(|o| o.status.success())
            .map(|o| String::from_utf8_lossy(&o.stdout).into_owned())
    })
}

fn sample_sf_timestats_fps() -> Option<i32> {
    let need_enable = {
        let cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        !cache.timestats_enabled
    };
    if need_enable {
        let _ = dump_sf_timestats(&["--timestats", "-enable"]);
        let mut cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        cache.timestats_enabled = true;
    }

    let raw = dump_sf_timestats(&["--timestats", "-dump"])?;
    let total = parse_sf_timestats_total_frames(&raw)?;
    let now = Instant::now();

    let mut cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
    let prev = cache.prev_total_frames.replace((total, now));
    let Some((prev_frames, prev_at)) = prev else {
        return None;
    };
    if total < prev_frames {
        // Counter reset
        return None;
    }
    let dt = now.duration_since(prev_at).as_secs_f64();
    if dt < 0.15 {
        return Some(cache.last_fps);
    }
    let df = (total - prev_frames) as f64;
    let fps = (df / dt).round() as i32;
    Some(fps.clamp(0, 240))
}

/// Parse `dumpsys SurfaceFlinger --latency <layer>` output into an integer FPS.
///
/// Format:
/// - Line 0: refresh period in nanoseconds (e.g. `16666666`)
/// - Lines 1..=128: `<desiredPresentTime>\t<actualPresentTime>\t<frameReadyTime>` in ns.
///   Sentinel `0` or `i64::MAX` (`9223372036854775807`) entries are skipped.
pub(crate) fn parse_sf_latency_fps(raw: &str) -> i32 {
    let mut lines = raw.lines();
    let Some(first) = lines.next() else {
        return 0;
    };
    let refresh_ns: i64 = first.trim().parse().unwrap_or(0);
    if refresh_ns <= 0 {
        return 0;
    }

    let mut present_ns: Vec<i64> = Vec::with_capacity(128);
    for line in lines {
        let mut cols = line.split_whitespace();
        let _desired = cols.next();
        let Some(actual_str) = cols.next() else {
            continue;
        };
        let Ok(actual) = actual_str.parse::<i64>() else {
            continue;
        };
        if actual <= 0 || actual == i64::MAX {
            continue;
        }
        present_ns.push(actual);
    }
    if present_ns.len() < 2 {
        return 0;
    }

    present_ns.sort_unstable();
    let latest = *present_ns.last().unwrap();
    let window_start = latest.saturating_sub(1_000_000_000);
    let in_window: Vec<i64> = present_ns
        .into_iter()
        .filter(|&t| t >= window_start)
        .collect();
    if in_window.len() < 2 {
        return 0;
    }

    let span_ns = (*in_window.last().unwrap() - in_window[0]).max(1);
    let frames = (in_window.len() - 1) as f64;
    let fps = (frames * 1_000_000_000.0 / span_ns as f64).round() as i32;
    fps.clamp(0, 240)
}

fn find_layer_for_pkg(pkg: &str) -> Option<String> {
    let out = Command::new("/system/bin/dumpsys")
        .args(["SurfaceFlinger", "--list"])
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .output()
        .ok()?;
    let text = String::from_utf8_lossy(&out.stdout);

    // Prefer SurfaceView[pkg/...] (games almost always render to a SurfaceView BLAST layer),
    // then fall back to any layer containing the package name.
    let mut fallback: Option<String> = None;
    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() || !line.contains(pkg) {
            continue;
        }
        if line.contains("SurfaceView[") && !line.contains("Background for") {
            return Some(line.to_string());
        }
        if fallback.is_none() && !line.contains("Background for") {
            fallback = Some(line.to_string());
        }
    }
    fallback
}

/// Parse `dumpsys gfxinfo <pkg> framestats` (`PROFILEDATA` CSV rows) into FPS.
/// Column 13 is `FrameCompleted` (ns); column 1 is `IntendedVsync` (ns).
pub(crate) fn parse_gfxinfo_fps(raw: &str) -> i32 {
    let mut in_data = false;
    let mut timestamps: Vec<i64> = Vec::with_capacity(128);
    for line in raw.lines() {
        let trimmed = line.trim();
        if trimmed == "---PROFILEDATA---" {
            in_data = !in_data;
            continue;
        }
        if !in_data || trimmed.starts_with("Flags,") {
            continue;
        }
        let cols: Vec<&str> = trimmed.split(',').collect();
        if cols.len() < 14 {
            continue;
        }
        let Ok(flags) = cols[0].trim().parse::<i64>() else {
            continue;
        };
        if flags != 0 {
            continue;
        }
        let Ok(completed_ns) = cols[13].trim().parse::<i64>() else {
            continue;
        };
        if completed_ns > 0 {
            timestamps.push(completed_ns);
        }
    }
    if timestamps.len() < 2 {
        return 0;
    }
    timestamps.sort_unstable();
    let latest = *timestamps.last().unwrap();
    let window_start = latest.saturating_sub(1_000_000_000);
    let in_window: Vec<i64> = timestamps
        .into_iter()
        .filter(|&t| t >= window_start)
        .collect();
    if in_window.len() < 2 {
        return 0;
    }
    let span_ns = (*in_window.last().unwrap() - in_window[0]).max(1);
    let frames = (in_window.len() - 1) as f64;
    ((frames * 1_000_000_000.0 / span_ns as f64).round() as i32).clamp(0, 240)
}

/// On-demand Live FPS reading (cached 600ms).
///
/// Order:
/// 1. Pure-Binder `SurfaceFlinger --timestats -dump` (`totalFrames` delta) —
///    works on all Android 10–16 Vulkan/OpenGL/SurfaceView games without shell forks.
/// 2. `dumpsys SurfaceFlinger --latency <layer>` for the active foreground package.
/// 3. `dumpsys gfxinfo <pkg> framestats` fallback.
pub(crate) fn live_fps() -> i32 {
    {
        let cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(at) = cache.sampled_at {
            if at.elapsed() < Duration::from_millis(600) {
                return cache.last_fps;
            }
        }
    }

    if let Some(ts_fps) = sample_sf_timestats_fps() {
        let mut cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        cache.last_fps = ts_fps;
        cache.sampled_at = Some(Instant::now());
        return ts_fps;
    }

    let active_pkg = crate::daemon::state::st()
        .active
        .as_ref()
        .map(|(p, _)| p.clone())
        .or_else(crate::daemon::state::focused_pkg)
        .unwrap_or_default();
    if active_pkg.is_empty() || active_pkg == "NULL" {
        let mut cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        cache.last_fps = 0;
        cache.sampled_at = Some(Instant::now());
        return 0;
    }

    let cached_layer = {
        let cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
        if cache.cached_pkg == active_pkg && !cache.cached_layer.is_empty() {
            Some(cache.cached_layer.clone())
        } else {
            None
        }
    };

    let layer = cached_layer.or_else(|| find_layer_for_pkg(&active_pkg));
    let mut fps = 0;
    let mut resolved_layer = String::new();

    if let Some(ref l) = layer {
        resolved_layer = l.clone();
        if let Ok(out) = Command::new("/system/bin/dumpsys")
            .args(["SurfaceFlinger", "--latency", l])
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .output()
        {
            fps = parse_sf_latency_fps(&String::from_utf8_lossy(&out.stdout));
        }
        if fps == 0 {
            if let Some(fresh) = find_layer_for_pkg(&active_pkg) {
                if fresh != *l {
                    resolved_layer = fresh.clone();
                    if let Ok(out) = Command::new("/system/bin/dumpsys")
                        .args(["SurfaceFlinger", "--latency", &fresh])
                        .stdout(Stdio::piped())
                        .stderr(Stdio::null())
                        .output()
                    {
                        fps = parse_sf_latency_fps(&String::from_utf8_lossy(&out.stdout));
                    }
                }
            }
        }
    }

    // Fallback: `dumpsys gfxinfo <pkg> framestats` (works on Android 10-16 BLAST layers).
    if fps == 0 {
        if let Ok(out) = Command::new("/system/bin/dumpsys")
            .args(["gfxinfo", &active_pkg, "framestats"])
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .output()
        {
            fps = parse_gfxinfo_fps(&String::from_utf8_lossy(&out.stdout));
        }
    }

    let mut cache = FPS_CACHE.lock().unwrap_or_else(|e| e.into_inner());
    cache.last_fps = fps;
    cache.sampled_at = Some(Instant::now());
    cache.cached_pkg = active_pkg;
    cache.cached_layer = resolved_layer;
    fps
}

// ---------------- FPS Session Recorder ----------------

static FPS_REC_ACTIVE: AtomicBool = AtomicBool::new(false);
static FPS_REC_STATE: Mutex<String> = Mutex::new(String::new());

fn set_fps_rec_state(s: String) {
    *FPS_REC_STATE.lock().unwrap_or_else(|e| e.into_inner()) = s;
}

pub(crate) fn fps_record_state() -> String {
    let s = FPS_REC_STATE.lock().unwrap_or_else(|e| e.into_inner()).clone();
    if s.is_empty() { "idle".to_string() } else { s }
}

struct TelemetrySample {
    t: u64,
    fps: i32,
    ft_avg: f64,
    cpu_temp: Option<f64>,
    bat_temp: Option<f64>,
    gpu_freq_khz: Option<u64>,
    gpu_load: Option<f64>,
    cpu_freq_l: Option<u64>,
    cpu_freq_m: Option<u64>,
    cpu_freq_b: Option<u64>,
    cpu_load: Option<f64>,
    ma: Option<f64>,
    mv: Option<f64>,
    bat_lvl: Option<i32>,
}

fn read_f64(path: &str) -> Option<f64> {
    fs::read_to_string(path).ok()?.trim().parse::<f64>().ok()
}

fn read_u64(path: &str) -> Option<u64> {
    fs::read_to_string(path).ok()?.trim().parse::<u64>().ok()
}

fn read_proc_stat_totals() -> Option<(u64, u64)> {
    let raw = fs::read_to_string("/proc/stat").ok()?;
    let line = raw.lines().next()?;
    let nums: Vec<u64> = line
        .split_whitespace()
        .skip(1)
        .filter_map(|s| s.parse::<u64>().ok())
        .collect();
    if nums.len() < 4 {
        return None;
    }
    let idle = nums[3].saturating_add(nums.get(4).copied().unwrap_or(0));
    let total: u64 = nums.iter().sum();
    Some((total, idle))
}

fn read_cpu_temp_c() -> Option<f64> {
    let mut best: Option<f64> = None;
    if let Ok(entries) = fs::read_dir("/sys/class/thermal") {
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if !name.starts_with("thermal_zone") {
                continue;
            }
            let base = entry.path();
            let ztype = fs::read_to_string(base.join("type"))
                .unwrap_or_default()
                .to_ascii_lowercase();
            if !(ztype.contains("cpu") || ztype.contains("soc") || ztype.contains("tsens") || ztype.contains("mtktscpu")) {
                continue;
            }
            if let Some(raw) = read_f64(&base.join("temp").to_string_lossy()) {
                let c = if raw > 200.0 { raw / 1000.0 } else { raw };
                if (15.0..=120.0).contains(&c) {
                    best = Some(best.map_or(c, |prev| prev.max(c)));
                }
            }
        }
    }
    best
}

fn read_bat_temp_c() -> Option<f64> {
    let raw = read_f64("/sys/class/power_supply/battery/temp")?;
    let c = if raw > 200.0 { raw / 10.0 } else { raw };
    if (0.0..=90.0).contains(&c) { Some(c) } else { None }
}

fn read_bat_ma_mv_lvl() -> (Option<f64>, Option<f64>, Option<i32>) {
    let ma = read_f64("/sys/class/power_supply/battery/current_now").map(|v| {
        let a = v.abs();
        if a > 10_000.0 { a / 1000.0 } else { a }
    });
    let mv = read_f64("/sys/class/power_supply/battery/voltage_now").map(|v| {
        if v > 10_000.0 { v / 1000.0 } else { v }
    });
    let lvl = read_u64("/sys/class/power_supply/battery/capacity")
        .map(|v| v as i32)
        .filter(|&v| (1..=100).contains(&v));
    (ma, mv, lvl)
}

fn read_gpu_freq_and_load() -> (Option<u64>, Option<f64>) {
    let freq_khz = [
        "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
        "/sys/class/kgsl/kgsl-3d0/gpuclk",
    ]
    .iter()
    .find_map(|p| read_u64(p))
    .or_else(|| {
        glob::glob("/sys/class/devfreq/*mali*/cur_freq")
            .ok()?
            .flatten()
            .find_map(|p| read_u64(&p.to_string_lossy()))
    })
    .map(|raw| if raw > 10_000_000 { raw / 1000 } else { raw });

    let load = fs::read_to_string("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")
        .ok()
        .and_then(|s| s.trim().trim_end_matches('%').trim().parse::<f64>().ok())
        .or_else(|| read_f64("/sys/module/ged/parameters/gpu_loading"))
        .or_else(|| {
            glob::glob("/sys/class/devfreq/*mali*/utilization")
                .ok()?
                .flatten()
                .find_map(|p| read_f64(&p.to_string_lossy()))
        })
        .map(|v| v.clamp(0.0, 100.0));

    (freq_khz, load)
}

fn read_cpu_cluster_freqs() -> (Option<u64>, Option<u64>, Option<u64>) {
    let mut policies: Vec<(u32, u64)> = Vec::new();
    if let Ok(entries) = fs::read_dir("/sys/devices/system/cpu/cpufreq") {
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            let Some(id_str) = name.strip_prefix("policy") else { continue; };
            let Ok(id) = id_str.parse::<u32>() else { continue; };
            if let Some(khz) = read_u64(&entry.path().join("scaling_cur_freq").to_string_lossy()) {
                if khz > 0 {
                    policies.push((id, khz));
                }
            }
        }
    }
    policies.sort_by_key(|&(id, _)| id);
    match policies.len() {
        0 => (None, None, None),
        1 => (Some(policies[0].1), None, None),
        2 => (Some(policies[0].1), None, Some(policies[1].1)),
        _ => (
            Some(policies[0].1),
            Some(policies[1].1),
            Some(policies.last().unwrap().1),
        ),
    }
}

fn opt_f64_csv(v: Option<f64>) -> String {
    v.map(|x| format!("{x:.1}")).unwrap_or_default()
}

fn opt_u64_csv(v: Option<u64>) -> String {
    v.map(|x| x.to_string()).unwrap_or_default()
}

fn opt_i32_csv(v: Option<i32>) -> String {
    v.map(|x| x.to_string()).unwrap_or_default()
}

pub(crate) fn start_fps_record(pkg: &str) -> bool {
    if FPS_REC_ACTIVE.swap(true, Ordering::AcqRel) {
        return true;
    }
    let clean_pkg = if pkg.trim().is_empty() {
        crate::daemon::state::st()
            .active
            .as_ref()
            .map(|(p, _)| p.clone())
            .unwrap_or_else(|| "session".to_string())
    } else {
        pkg.trim().to_string()
    };
    let slug = format!(
        "FPS_{}_{}",
        clean_pkg.replace(|c: char| !c.is_ascii_alphanumeric() && c != '.', "_"),
        timestamp_slug()
    );
    let csv_name = format!("{slug}.csv");
    set_fps_rec_state(format!("recording {csv_name}"));

    std::thread::spawn(move || {
        let dir = "/sdcard/Android/data/com.android.azenithspace/files/frameratedata";
        let _ = fs::create_dir_all(dir);
        let csv_path = format!("{dir}/{csv_name}");
        let json_path = format!("{dir}/{slug}.json");
        let start_epoch_sec = now_epoch_ms() / 1000;
        let started_at = Instant::now();
        let profile = fs::read_to_string(format!("{}/current_profile", crate::common::paths::API_DIR))
            .map(|s| s.trim().to_string())
            .ok()
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "1".to_string());

        let mut prev_stat = read_proc_stat_totals();
        let mut samples: Vec<TelemetrySample> = Vec::with_capacity(600);

        while FPS_REC_ACTIVE.load(Ordering::Acquire) {
            let fps = live_fps();
            let cur_stat = read_proc_stat_totals();
            let cpu_load = match (prev_stat, cur_stat) {
                (Some((pt, pi)), Some((ct, ci))) if ct > pt => {
                    let dt = (ct - pt) as f64;
                    let di = ci.saturating_sub(pi) as f64;
                    Some(((dt - di) / dt * 100.0).clamp(0.0, 100.0))
                }
                _ => None,
            };
            prev_stat = cur_stat;

            if fps > 0 {
                let elapsed_sec = started_at.elapsed().as_secs();
                let (gpu_freq_khz, gpu_load) = read_gpu_freq_and_load();
                let (cpu_freq_l, cpu_freq_m, cpu_freq_b) = read_cpu_cluster_freqs();
                let (ma, mv, bat_lvl) = read_bat_ma_mv_lvl();
                samples.push(TelemetrySample {
                    t: elapsed_sec,
                    fps,
                    ft_avg: 1000.0 / (fps as f64),
                    cpu_temp: read_cpu_temp_c(),
                    bat_temp: read_bat_temp_c(),
                    gpu_freq_khz,
                    gpu_load,
                    cpu_freq_l,
                    cpu_freq_m,
                    cpu_freq_b,
                    cpu_load,
                    ma,
                    mv,
                    bat_lvl,
                });
            }
            std::thread::sleep(Duration::from_secs(1));
        }

        let duration_sec = started_at.elapsed().as_secs().max(samples.len() as u64);
        if samples.len() < 5 {
            set_fps_rec_state("too_short".to_string());
            return;
        }

        let mut csv = String::from(
            "t,fps,ft_avg,cpu_temp,bat_temp,gpu_freq,gpu_load,cpu_freq_l,cpu_freq_m,cpu_freq_b,cpu_load,ma,mv,bat_lvl\n",
        );
        let mut fps_vals: Vec<i32> = Vec::with_capacity(samples.len());
        let mut cpu_temp_max: Option<f64> = None;
        let mut bat_temps: Vec<f64> = Vec::new();
        let mut power_mw_vals: Vec<f64> = Vec::new();

        for s in &samples {
            csv.push_str(&format!(
                "{},{},{:.1},{},{},{},{},{},{},{},{},{},{},{}\n",
                s.t,
                s.fps,
                s.ft_avg,
                opt_f64_csv(s.cpu_temp),
                opt_f64_csv(s.bat_temp),
                opt_u64_csv(s.gpu_freq_khz),
                opt_f64_csv(s.gpu_load),
                opt_u64_csv(s.cpu_freq_l),
                opt_u64_csv(s.cpu_freq_m),
                opt_u64_csv(s.cpu_freq_b),
                opt_f64_csv(s.cpu_load),
                opt_f64_csv(s.ma),
                opt_f64_csv(s.mv),
                opt_i32_csv(s.bat_lvl),
            ));
            fps_vals.push(s.fps);
            if let Some(ct) = s.cpu_temp {
                cpu_temp_max = Some(cpu_temp_max.map_or(ct, |prev| prev.max(ct)));
            }
            if let Some(bt) = s.bat_temp {
                bat_temps.push(bt);
            }
            if let (Some(ma), Some(mv)) = (s.ma, s.mv) {
                if ma > 0.0 && mv > 0.0 {
                    power_mw_vals.push((ma * mv) / 1000.0);
                }
            }
        }
        let _ = fs::write(&csv_path, csv);

        fps_vals.sort_unstable();
        let sum: i64 = fps_vals.iter().map(|&v| v as i64).sum();
        let avg_f = sum as f64 / fps_vals.len() as f64;
        let avg = avg_f.round() as i32;
        let min = *fps_vals.first().unwrap_or(&0);
        let max = *fps_vals.last().unwrap_or(&0);
        let low1 = fps_vals[(fps_vals.len() / 100).min(fps_vals.len() - 1)] as f64;
        let low01 = fps_vals[(fps_vals.len() / 1000).min(fps_vals.len() - 1)] as f64;
        let jank_threshold = (avg_f * 0.75).max(1.0);
        let jank = samples.iter().filter(|s| (s.fps as f64) < jank_threshold).count();

        let mut extra_fields = String::new();
        if cpu_temp_max.is_some() || !bat_temps.is_empty() {
            let mut tparts: Vec<String> = Vec::new();
            if let Some(ct) = cpu_temp_max {
                tparts.push(format!("\"cpu_max\":{ct:.1}"));
            }
            if let (Some(&first), Some(&last)) = (bat_temps.first(), bat_temps.last()) {
                let bmin = bat_temps.iter().copied().fold(f64::INFINITY, f64::min);
                let bmax = bat_temps.iter().copied().fold(f64::NEG_INFINITY, f64::max);
                let delta = last - first;
                tparts.push(format!("\"bat_start\":{first:.1}"));
                tparts.push(format!("\"bat_end\":{last:.1}"));
                tparts.push(format!("\"bat_delta\":{delta:.1}"));
                tparts.push(format!("\"bat_min\":{bmin:.1}"));
                tparts.push(format!("\"bat_max\":{bmax:.1}"));
            }
            extra_fields.push_str(&format!(",\"temp\":{{{}}}", tparts.join(",")));
        }
        if !power_mw_vals.is_empty() {
            let avg_mw = (power_mw_vals.iter().sum::<f64>() / power_mw_vals.len() as f64).round() as i32;
            extra_fields.push_str(&format!(",\"power\":{{\"avg_mw\":{avg_mw}}}"));
        }

        let json = format!(
            "{{\"version\":1,\"pkg\":\"{clean_pkg}\",\"profile\":\"{profile}\",\"start\":{start_epoch_sec},\"duration\":{duration_sec},\"stop_reason\":\"manual\",\"incomplete\":false,\"fps\":{{\"avg\":{avg},\"min\":{min},\"max\":{max},\"low1\":{low1:.1},\"low01\":{low01:.1}}},\"jank\":{jank}{extra_fields}}}\n"
        );
        let _ = fs::write(&json_path, json);
        set_fps_rec_state(format!("saved {csv_name}"));
        info!(comp::DAEMON, "fps record saved: {csv_path} (avg={avg}, samples={})", fps_vals.len());
    });
    true
}

pub(crate) fn stop_fps_record() -> bool {
    FPS_REC_ACTIVE.swap(false, Ordering::AcqRel)
}

// ---------------- Bypass / Standby Charging ----------------

struct BypassSpec {
    path: &'static str,
    enable_val: &'static str,
    disable_val: &'static str,
}

/// Complete upstream safe OEM bypass/standby-charging node table (ported from
/// `AZenith/archdaemon/src/bypass/nodes.rs`, excluding Samsung's hazardous
/// `store_mode`, `batt_slate_mode`, and `test_mode` nodes).
const BYPASS_CANDIDATES: &[BypassSpec] = &[
    BypassSpec { path: "/sys/class/power_supply/battery/input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/battery_input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/charger_control", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/charge_disable", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/charge_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/battery_charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/device/Charging_Enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/usb/input_suspend", enable_val: "1", disable_val: "0" },

    // MediaTek / Transsion
    BypassSpec { path: "/sys/devices/platform/charger/bypass_charger", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/proc/mtk_battery_cmd/current_cmd", enable_val: "0 1", disable_val: "0 0" },
    BypassSpec { path: "/sys/devices/platform/charger/tran_aichg_disable_charger", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/platform/mt-battery/disable_charger", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/proc/mtk_battery_cmd/en_power_path", enable_val: "0", disable_val: "1" },

    // Xiaomi (MCA / XM power)
    BypassSpec { path: "/sys/devices/platform/soc/soc:mca_charge_interface/input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:mca_charge_interface/charge_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:mca_business_charger/stop_handle_charge", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/xm_power/charger/charge_interface/input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/xm_power/charger/charger_common/stop_handle_charge", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/xm_power/charger/charge_interface/charge_enable", enable_val: "0", disable_val: "1" },

    // OPLUS / OnePlus / Realme
    BypassSpec { path: "/sys/class/oplus_chg/battery/mmi_charging_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/mmi_charging_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/virtual/oplus_chg/battery/mmi_charging_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:oplus,chg_intf/oplus_chg/battery/mmi_charging_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:oplus,chg_intf/oplus_chg/battery/chg_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:oplus,chg_intf/oplus_chg/battery/cool_down", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/op_disable_charge", enable_val: "1", disable_val: "0" },

    // Qualcomm
    BypassSpec { path: "/sys/class/qcom-battery/input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/qcom-battery/charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/qcom-battery/cool_mode", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/qcom-battery/batt_protect_en", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/qcom-battery/battery_protected", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/platform/soc/soc:qcom,pmic_glink/soc:qcom,pmic_glink:qcom,battery_charger/force_charger_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/soc/qpnp-smbcharger-18/power_supply/battery/battery_charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/module/qpnp_adaptive_charge/parameters/blocking", enable_val: "1", disable_val: "0" },

    // Google Pixel
    BypassSpec { path: "/sys/devices/platform/soc/soc:google,charger/charge_disable", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/kernel/debug/google_charger/chg_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/kernel/debug/google_charger/input_suspend", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/platform/google,charger/charge_stop_level", enable_val: "5", disable_val: "100" },
    BypassSpec { path: "/sys/kernel/debug/google_charger/chg_mode", enable_val: "0", disable_val: "1" },

    // ASUS / Huawei / Nubia / Samsung safe / Misc OEM
    BypassSpec { path: "/sys/class/asuslib/charger_limit_en", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/asuslib/charging_suspend_en", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/devices/platform/huawei_charger/enable_charger", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/hw_power/charger/charge_data/enable_charger", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/kernel/nubia_charge/charger_bypass", enable_val: "on", disable_val: "off" },
    BypassSpec { path: "/sys/class/power_supply/battery/siop_level", enable_val: "0", disable_val: "100" },
    BypassSpec { path: "/sys/class/power_supply/battery/hmt_ta_charge", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/battery/restricted_charging", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery_ext/smart_charging_interruption", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/stop_charge", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/battery/connect_disable", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/ac/charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/dc/charging_enabled", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/charge_data/enable_charger", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/chargalg/disable_charging", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/bq2589x_charger/enable_charging", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/class/power_supply/main/cool_mode", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/sys/class/power_supply/maxfg/offmode_charger", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/proc/driver/charger_limit_enable", enable_val: "1", disable_val: "0" },
    BypassSpec { path: "/proc/driver/charger_limit", enable_val: "5", disable_val: "100" },
    BypassSpec { path: "/sys/devices/platform/lge-unified-nodes/charging_enable", enable_val: "0", disable_val: "1" },
    BypassSpec { path: "/sys/devices/platform/lge-unified-nodes/charging_completed", enable_val: "1", disable_val: "0" },
];

static BYPASS_ACTIVE: AtomicBool = AtomicBool::new(false);
static BYPASS_NODE_IDX: Mutex<Option<usize>> = Mutex::new(None);

pub(crate) fn set_bypass_charging(enabled: bool) -> bool {
    // If disabling and we remember which node was enabled, disable that exact node first.
    if !enabled {
        let saved_idx = *BYPASS_NODE_IDX.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(idx) = saved_idx {
            if let Some(spec) = BYPASS_CANDIDATES.get(idx) {
                if fs::write(spec.path, spec.disable_val).is_ok() {
                    BYPASS_ACTIVE.store(false, Ordering::Release);
                    *BYPASS_NODE_IDX.lock().unwrap_or_else(|e| e.into_inner()) = None;
                    info!(comp::DAEMON, "bypass_charging: disabled ({} = {})", spec.path, spec.disable_val);
                    return true;
                }
            }
        }
    }

    for (idx, spec) in BYPASS_CANDIDATES.iter().enumerate() {
        if !Path::new(spec.path).exists() {
            continue;
        }
        let val = if enabled { spec.enable_val } else { spec.disable_val };
        match fs::write(spec.path, val) {
            Ok(()) => {
                BYPASS_ACTIVE.store(enabled, Ordering::Release);
                *BYPASS_NODE_IDX.lock().unwrap_or_else(|e| e.into_inner()) = if enabled { Some(idx) } else { None };
                info!(
                    comp::DAEMON,
                    "bypass_charging: {} ({} = {})",
                    if enabled { "enabled" } else { "disabled" },
                    spec.path,
                    val
                );
                return true;
            }
            Err(e) => {
                warn!(comp::DAEMON, "bypass_charging: write {} failed: {e}", spec.path);
            }
        }
    }

    warn!(comp::DAEMON, "bypass_charging: no writable charger node found");
    BYPASS_ACTIVE.store(false, Ordering::Release);
    false
}

pub(crate) fn is_bypass_charging() -> bool {
    BYPASS_ACTIVE.load(Ordering::Acquire)
}

// ---------------- Screenshot ----------------

pub(crate) fn take_screenshot() -> String {
    let out_dir = "/sdcard/Pictures/Screenshots";
    let _ = fs::create_dir_all(out_dir);
    let out_path = format!("{out_dir}/AZenith_{}.png", timestamp_slug());
    let ok = Command::new("/system/bin/screencap")
        .args(["-p", &out_path])
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .status()
        .map(|s| s.success())
        .unwrap_or(false);
    if ok && fs::metadata(&out_path).map(|m| m.len() > 0).unwrap_or(false) {
        info!(comp::DAEMON, "screenshot saved: {out_path}");
        out_path
    } else {
        let _ = fs::remove_file(&out_path);
        warn!(comp::DAEMON, "screenshot failed");
        String::new()
    }
}

// ---------------- Screen Recorder ----------------
// Delegated to `crate::daemon::screenrec` (embedded AZenith video + internal/mic audio).

pub(crate) fn screen_record_state() -> String {
    crate::daemon::screenrec::state()
}

pub(crate) fn start_screen_record(opts: &str) -> bool {
    crate::daemon::screenrec::start(opts)
}

pub(crate) fn stop_screen_record() -> bool {
    crate::daemon::screenrec::stop()
}

// ---------------- Auto-grant AZenithSpace permissions ----------------

const SPACE_PKG: &str = "com.android.azenithspace";
const SPACE_MEDIA_LISTENER: &str =
    "com.android.azenithspace/com.android.azenithspace.ui.sidepanel.ZXSidePanelMediaListenerService";

const SPACE_RUNTIME_PERMS: &[&str] = &[
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.READ_MEDIA_IMAGES",
];

const SPACE_APPOPS: &[&str] = &[
    "SYSTEM_ALERT_WINDOW",
    "WRITE_SETTINGS",
    "GET_USAGE_STATS",
];

/// Best-effort auto-grant of runtime permissions, appops, and notification
/// listener access to `com.android.azenithspace` when installed. Runs in a
/// background thread at boot so it never delays daemon startup.
pub(crate) fn grant_space_permissions_async() {
    std::thread::spawn(|| {
        let installed = Command::new("/system/bin/cmd")
            .args(["package", "path", SPACE_PKG])
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .output()
            .map(|o| o.status.success() && !o.stdout.is_empty())
            .unwrap_or(false);
        if !installed {
            return;
        }
        for perm in SPACE_RUNTIME_PERMS {
            let _ = Command::new("/system/bin/pm")
                .args(["grant", SPACE_PKG, perm])
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .status();
        }
        for op in SPACE_APPOPS {
            let _ = Command::new("/system/bin/appops")
                .args(["set", SPACE_PKG, op, "allow"])
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .status();
        }
        let _ = Command::new("/system/bin/cmd")
            .args(["notification", "allow_listener", SPACE_MEDIA_LISTENER])
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
        info!(comp::DAEMON, "auto-granted runtime permissions & appops for {SPACE_PKG}");
    });
}

#[cfg(test)]
mod tests {
    use super::{parse_gfxinfo_fps, parse_sf_latency_fps, parse_sf_timestats_total_frames};

    #[test]
    fn parses_sf_timestats_total_frames() {
        let sample = "SurfaceFlinger TimeStats:\n  totalFrames = 123456\n  missedFrames = 4\n";
        assert_eq!(parse_sf_timestats_total_frames(sample), Some(123456));
    }

    #[test]
    fn parses_60fps_sf_latency() {
        let mut s = String::from("16666666\n");
        let base: i64 = 1_000_000_000_000;
        for i in 0..61 {
            let t = base + i * 16_666_667;
            s.push_str(&format!("{t}\t{t}\t{t}\n"));
        }
        let fps = parse_sf_latency_fps(&s);
        assert!((59..=61).contains(&fps), "expected ~60 fps, got {fps}");
    }

    #[test]
    fn parses_gfxinfo_framestats_60fps() {
        let mut s = String::from("---PROFILEDATA---\nFlags,IntendedVsync,Vsync,OldestInputEvent,NewestInputEvent,HandleInputStart,AnimationStart,PerformTraversalsStart,DrawStart,SyncQueued,SyncStart,IssueDrawCommandsStart,SwapBuffers,FrameCompleted\n");
        let base: i64 = 2_000_000_000_000;
        for i in 0..61 {
            let t = base + i * 16_666_667;
            s.push_str(&format!("0,{t},0,0,0,0,0,0,0,0,0,0,0,{t}\n"));
        }
        s.push_str("---PROFILEDATA---\n");
        let fps = parse_gfxinfo_fps(&s);
        assert!((59..=61).contains(&fps), "expected ~60 fps, got {fps}");
    }
}
