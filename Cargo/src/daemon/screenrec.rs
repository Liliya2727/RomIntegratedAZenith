// Copyright (C) 2026-2027 Zexshia
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
// http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

//! Embedded video + internal/mic audio screen recorder controller, ported from
//! upstream AZenith (`archdaemon/src/screenrec.rs`).
//!
//! When built with `Cargo/screenrec/out/{libazenith_screenrec_arm64.so,azenith_screenrec.dex}`
//! (`cfg(screenrec_embedded)`), the daemon embeds both artifacts directly inside
//! `vendor.azenith-service`, extracts them to `/data/local/tmp/azenith_screenrec/`
//! only while a recording is active (cleaned up on stop), and launches
//! `app_process64` under UID/GID 2000 (`shell`) so Android 13+ `AudioPolicy`
//! internal audio loopback + mic mixing work without root in the UI app.
//!
//! When built without embedded assets (e.g. local dev/test without Android SDK `d8`),
//! falls back to `/system/bin/screenrecord` (video-only).

use std::fs::{self, OpenOptions};
use std::path::Path;
use std::process::{Child, Command, Stdio};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use crate::common::log::{comp, info, warn};

const RUNTIME_DIR: &str = "/data/local/tmp/azenith_screenrec";
#[cfg(screenrec_embedded)]
const RUNTIME_SO: &str = "/data/local/tmp/azenith_screenrec/libazenith_screenrec.so";
#[cfg(screenrec_embedded)]
const RUNTIME_DEX: &str = "/data/local/tmp/azenith_screenrec/azenith_screenrec.dex";

#[cfg(screenrec_embedded)]
const SHELL_UID: u32 = 2000;
#[cfg(screenrec_embedded)]
const SHELL_GID: u32 = 2000;
#[cfg(screenrec_embedded)]
const APP_PROCESS_BIN: &str = "/system/bin/app_process64";

#[cfg(screenrec_embedded)]
const SCREENREC_SO_BYTES: &[u8] = include_bytes!("../../screenrec/out/libazenith_screenrec_arm64.so");
#[cfg(screenrec_embedded)]
const SCREENREC_DEX_BYTES: &[u8] = include_bytes!("../../screenrec/out/azenith_screenrec.dex");

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ScreenRecParams {
    pub(crate) width: i32,
    pub(crate) height: i32,
    pub(crate) bitrate: i32,
    pub(crate) fps: i32,
    pub(crate) audio_mode: u8,
    pub(crate) out_path: String,
}

struct ActiveSession {
    child: Child,
    pid: i32,
    out_path: String,
    uses_app_process: bool,
}

struct ScreenRecManager {
    active: Option<ActiveSession>,
    state: String,
    last_cmd_ms: u64,
}

static MANAGER: OnceLock<Mutex<ScreenRecManager>> = OnceLock::new();

fn manager() -> &'static Mutex<ScreenRecManager> {
    MANAGER.get_or_init(|| {
        Mutex::new(ScreenRecManager {
            active: None,
            state: "idle".to_string(),
            last_cmd_ms: 0,
        })
    })
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

fn default_out_path() -> String {
    let sec = now_ms() / 1000;
    format!("/sdcard/Movies/AZenith/AZenith_Rec_{sec}.mp4")
}

fn is_valid_out_path(path: &str) -> bool {
    if path.is_empty() || path.contains('\0') || path.contains('\n') || path.contains('\r') {
        return false;
    }
    let allowed_prefix = path.starts_with("/sdcard/") || path.starts_with("/storage/emulated/0/");
    if !allowed_prefix || !path.ends_with(".mp4") {
        return false;
    }
    !Path::new(path)
        .components()
        .any(|c| matches!(c, std::path::Component::ParentDir))
}

/// Parse screen-record options from either:
/// - Upstream positional format: `"<width> <height> <bitrate> <fps> [audioMode] <outPath>"`
/// - Key-value format: `"size=1280x720 bitrate=8000000 fps=60 audio=1"`
pub(crate) fn parse_params(opts: &str) -> ScreenRecParams {
    let trimmed = opts.trim().strip_prefix("start").map(str::trim).unwrap_or(opts.trim());
    let parts: Vec<&str> = trimmed.split_whitespace().collect();

    // Upstream positional format: "<w> <h> <bitrate> <fps> [audio] <outPath>"
    if parts.len() >= 5 && !parts[0].contains('=') {
        let width = parts[0].parse::<i32>().unwrap_or(1280).clamp(352, 4096) & !15;
        let height = parts[1].parse::<i32>().unwrap_or(720).clamp(352, 4096) & !15;
        let bitrate = parts[2].parse::<i32>().unwrap_or(6_000_000).clamp(500_000, 100_000_000);
        let fps = parts[3].parse::<i32>().unwrap_or(60).clamp(15, 120);
        let (audio_mode, out_path) =
            if parts.len() >= 6 && matches!(parts[4], "0" | "1" | "2" | "3") {
                (parts[4].parse::<u8>().unwrap_or(1), parts[5..].join(" "))
            } else {
                (1, parts[4..].join(" "))
            };
        let safe_out = if is_valid_out_path(&out_path) {
            out_path
        } else {
            default_out_path()
        };
        return ScreenRecParams {
            width,
            height,
            bitrate,
            fps,
            audio_mode: audio_mode.min(3),
            out_path: safe_out,
        };
    }

    // Key-value fallback format
    let mut width = 1280;
    let mut height = 720;
    let mut bitrate = 6_000_000;
    let mut fps = 60;
    let mut audio_mode = 1u8;
    let mut out_path = default_out_path();

    for token in parts {
        if let Some(val) = token.strip_prefix("bitrate=") {
            if let Ok(bps) = val.parse::<i32>() {
                bitrate = bps.clamp(500_000, 100_000_000);
            }
        } else if let Some(val) = token.strip_prefix("size=") {
            let mut it = val.split('x');
            if let (Some(w), Some(h), None) = (it.next(), it.next(), it.next()) {
                if let (Ok(wi), Ok(hi)) = (w.parse::<i32>(), h.parse::<i32>()) {
                    width = wi.clamp(352, 4096) & !15;
                    height = hi.clamp(352, 4096) & !15;
                }
            }
        } else if let Some(val) = token.strip_prefix("fps=") {
            if let Ok(f) = val.parse::<i32>() {
                fps = f.clamp(15, 120);
            }
        } else if let Some(val) = token.strip_prefix("audio=") {
            if let Ok(a) = val.parse::<u8>() {
                audio_mode = a.min(3);
            }
        } else if let Some(val) = token.strip_prefix("out=") {
            if is_valid_out_path(val) {
                out_path = val.to_string();
            }
        }
    }

    ScreenRecParams {
        width,
        height,
        bitrate,
        fps,
        audio_mode,
        out_path,
    }
}

static RUNTIME_ENV_CACHE: OnceLock<Vec<(String, String)>> = OnceLock::new();

fn load_android_runtime_env() -> Vec<(String, String)> {
    if let Some(cached) = RUNTIME_ENV_CACHE.get() {
        return cached.clone();
    }

    const KEEP_KEYS: &[&str] = &[
        "ANDROID_ROOT",
        "ANDROID_ASSETS",
        "ANDROID_DATA",
        "ANDROID_STORAGE",
        "ANDROID_ART_ROOT",
        "ANDROID_I18N_ROOT",
        "ANDROID_TZDATA_ROOT",
        "EXTERNAL_STORAGE",
        "DOWNLOAD_CACHE",
        "BOOTCLASSPATH",
        "DEX2OATBOOTCLASSPATH",
    ];

    if let Ok(rd) = fs::read_dir("/proc") {
        for entry in rd.flatten() {
            let Ok(pid) = entry.file_name().to_string_lossy().parse::<i32>() else {
                continue;
            };
            let Ok(cmdline) = fs::read(format!("/proc/{pid}/cmdline")) else {
                continue;
            };
            let first = cmdline.split(|&b| b == 0).next().unwrap_or(&[]);
            if first != b"system_server" && first != b"zygote64" && first != b"zygote" {
                continue;
            }
            if let Ok(raw_env) = fs::read(format!("/proc/{pid}/environ")) {
                let mut vars = Vec::new();
                for kv in raw_env.split(|&b| b == 0) {
                    if let Some(eq) = kv.iter().position(|&b| b == b'=') {
                        let k = String::from_utf8_lossy(&kv[..eq]);
                        if KEEP_KEYS.contains(&k.as_ref()) {
                            let v = String::from_utf8_lossy(&kv[eq + 1..]);
                            vars.push((k.into_owned(), v.into_owned()));
                        }
                    }
                }
                if vars.iter().any(|(k, _)| k == "BOOTCLASSPATH") {
                    let _ = RUNTIME_ENV_CACHE.set(vars.clone());
                    return vars;
                }
            }
        }
    }

    let mut vars = Vec::new();
    if let Ok(rc) = fs::read_to_string("/init.environ.rc") {
        for line in rc.lines() {
            let trimmed = line.trim();
            if let Some(rest) = trimmed.strip_prefix("export ") {
                let mut it = rest.split_whitespace();
                if let (Some(k), Some(v)) = (it.next(), it.next()) {
                    if KEEP_KEYS.contains(&k) {
                        vars.push((k.to_string(), v.to_string()));
                    }
                }
            }
        }
    }
    if vars.iter().any(|(k, _)| k == "BOOTCLASSPATH") {
        let _ = RUNTIME_ENV_CACHE.set(vars.clone());
    }
    vars
}

fn cleanup_runtime_assets() {
    let _ = fs::remove_dir_all(RUNTIME_DIR);
}

#[cfg(screenrec_embedded)]
fn chmod_path(path: &str, mode: u32) {
    use std::os::unix::fs::PermissionsExt;
    let _ = fs::set_permissions(path, fs::Permissions::from_mode(mode));
}

#[cfg(screenrec_embedded)]
fn chown_shell(path: &str) {
    if let Ok(c) = std::ffi::CString::new(path) {
        unsafe {
            libc::chown(c.as_ptr(), SHELL_UID, SHELL_GID);
        }
    }
}

#[cfg(screenrec_embedded)]
fn ensure_file_bytes(path: &str, expected: &[u8], mode: u32) -> std::io::Result<()> {
    let needs_write = match fs::read(path) {
        Ok(existing) => existing.as_slice() != expected,
        Err(_) => true,
    };
    if needs_write {
        let tmp = format!("{path}.tmp");
        fs::write(&tmp, expected)?;
        fs::rename(&tmp, path)?;
    }
    chmod_path(path, mode);
    chown_shell(path);
    Ok(())
}

#[cfg(screenrec_embedded)]
fn ensure_runtime_assets() -> std::io::Result<()> {
    fs::create_dir_all(RUNTIME_DIR)?;
    chmod_path(RUNTIME_DIR, 0o755);
    chown_shell(RUNTIME_DIR);
    ensure_file_bytes(RUNTIME_SO, SCREENREC_SO_BYTES, 0o755)?;
    ensure_file_bytes(RUNTIME_DEX, SCREENREC_DEX_BYTES, 0o644)?;
    Ok(())
}

fn trigger_media_scan(out_path: &str) {
    let path = out_path.to_string();
    let _ = std::thread::Builder::new()
        .name("screenrec-scan".into())
        .spawn(move || {
            let mut cmd = Command::new("/system/bin/content");
            for (k, v) in load_android_runtime_env() {
                cmd.env(k, v);
            }
            let _ = cmd
                .args(["call", "--uri", "content://media", "--method", "scan_file", "--arg", &path])
                .stdin(Stdio::null())
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .status();
        });
}

fn screenrec_log_path() -> String {
    format!("{}/screenrec.log", crate::common::paths::API_DIR)
}

pub(crate) fn state() -> String {
    let mut mgr = manager().lock().unwrap_or_else(|e| e.into_inner());
    // Reap if child exited unexpectedly.
    if let Some(sess) = mgr.active.as_mut() {
        if let Ok(Some(status)) = sess.child.try_wait() {
            let finished = mgr.active.take().unwrap();
            let exists = fs::metadata(&finished.out_path).map(|m| m.len() > 0).unwrap_or(false);
            if status.success() && exists {
                mgr.state = format!("saved {}", finished.out_path);
                trigger_media_scan(&finished.out_path);
            } else {
                let hint = fs::read_to_string(screenrec_log_path())
                    .ok()
                    .and_then(|s| s.lines().last().map(|l| l.trim().to_string()))
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| format!("exit {}", status.code().unwrap_or(-1)));
                mgr.state = format!("error {hint}");
            }
            cleanup_runtime_assets();
        }
    }
    if mgr.state.is_empty() {
        "idle".to_string()
    } else {
        mgr.state.clone()
    }
}

pub(crate) fn start(opts: &str) -> bool {
    let params = parse_params(opts);
    let mut mgr = manager().lock().unwrap_or_else(|e| e.into_inner());

    let now = now_ms();
    if now.saturating_sub(mgr.last_cmd_ms) < 250 && mgr.active.is_some() {
        return true;
    }
    mgr.last_cmd_ms = now;

    if let Some(sess) = mgr.active.as_mut() {
        if let Ok(Some(_)) = sess.child.try_wait() {
            mgr.active = None;
        } else {
            return true;
        }
    }

    if let Some(parent) = Path::new(&params.out_path).parent() {
        let _ = fs::create_dir_all(parent);
    }

    #[cfg(screenrec_embedded)]
    {
        if let Err(e) = ensure_runtime_assets() {
            warn!(comp::DAEMON, "screenrec asset extraction failed: {e}");
            mgr.state = format!("error runtime assets: {e}");
            return false;
        }

        let log_path = screenrec_log_path();
        let (stdout_cfg, stderr_cfg) = match OpenOptions::new()
            .create(true)
            .write(true)
            .truncate(true)
            .open(&log_path)
        {
            Ok(f) => {
                chmod_path(&log_path, 0o644);
                let f2 = f.try_clone().ok();
                (Stdio::from(f), f2.map(Stdio::from).unwrap_or_else(Stdio::null))
            }
            Err(_) => (Stdio::null(), Stdio::null()),
        };

        use std::os::unix::process::CommandExt;
        let mut cmd = Command::new(APP_PROCESS_BIN);
        for (k, v) in load_android_runtime_env() {
            cmd.env(k, v);
        }
        cmd.arg("/system/bin")
            .arg("zx.azenith.screenrec.ScreenRecMain")
            .arg(RUNTIME_SO)
            .arg(&params.out_path)
            .arg(params.width.to_string())
            .arg(params.height.to_string())
            .arg(params.bitrate.to_string())
            .arg(params.fps.to_string())
            .arg(params.audio_mode.to_string())
            .env("CLASSPATH", RUNTIME_DEX)
            .stdin(Stdio::null())
            .stdout(stdout_cfg)
            .stderr(stderr_cfg);

        unsafe {
            cmd.pre_exec(|| {
                libc::setsid();
                let groups: [libc::gid_t; 4] = [2000, 1015, 1028, 9997];
                let _ = libc::setgroups(groups.len() as _, groups.as_ptr());
                let _ = libc::setgid(SHELL_GID);
                let _ = libc::setuid(SHELL_UID);
                Ok(())
            });
        }

        return match cmd.spawn() {
            Ok(child) => {
                let pid = child.id() as i32;
                let start_ms = now_ms();
                info!(
                    comp::DAEMON,
                    "screenrec (app_process) started pid={pid} {}x{} @{}fps audio={} out={}",
                    params.width, params.height, params.fps, params.audio_mode, params.out_path
                );
                mgr.state = format!("recording {pid} {start_ms} {}", params.out_path);
                mgr.active = Some(ActiveSession {
                    child,
                    pid,
                    out_path: params.out_path,
                    uses_app_process: true,
                });
                true
            }
            Err(e) => {
                warn!(comp::DAEMON, "screenrec app_process64 spawn failed: {e}");
                mgr.state = format!("error spawn failed: {e}");
                cleanup_runtime_assets();
                false
            }
        };
    }

    #[cfg(not(screenrec_embedded))]
    {
        let mut cmd = Command::new("/system/bin/screenrecord");
        cmd.args([
            "--size",
            &format!("{}x{}", params.width, params.height),
            "--bit-rate",
            &params.bitrate.to_string(),
            &params.out_path,
        ])
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());

        let _ = OpenOptions::new().create(true).write(true).open(screenrec_log_path());
        match cmd.spawn() {
            Ok(child) => {
                let pid = child.id() as i32;
                let start_ms = now_ms();
                info!(
                    comp::DAEMON,
                    "screenrec (fallback) started pid={pid} {}x{} out={}",
                    params.width, params.height, params.out_path
                );
                mgr.state = format!("recording {pid} {start_ms} {}", params.out_path);
                mgr.active = Some(ActiveSession {
                    child,
                    pid,
                    out_path: params.out_path,
                    uses_app_process: false,
                });
                true
            }
            Err(e) => {
                warn!(comp::DAEMON, "screenrecord fallback spawn failed: {e}");
                mgr.state = format!("error {e}");
                false
            }
        }
    }
}

pub(crate) fn stop() -> bool {
    let mut mgr = manager().lock().unwrap_or_else(|e| e.into_inner());
    let Some(mut sess) = mgr.active.take() else {
        return false;
    };

    let sig = if sess.uses_app_process { libc::SIGTERM } else { libc::SIGINT };
    unsafe {
        libc::kill(sess.pid, sig);
    }

    let mut exited = false;
    for _ in 0..50 {
        match sess.child.try_wait() {
            Ok(Some(_)) => {
                exited = true;
                break;
            }
            Ok(None) => std::thread::sleep(Duration::from_millis(50)),
            Err(_) => break,
        }
    }
    if !exited {
        unsafe {
            libc::kill(sess.pid, libc::SIGKILL);
        }
        let _ = sess.child.wait();
    }

    let exists = fs::metadata(&sess.out_path).map(|m| m.len() > 0).unwrap_or(false);
    if exists {
        mgr.state = format!("saved {}", sess.out_path);
        trigger_media_scan(&sess.out_path);
        info!(comp::DAEMON, "screenrec saved: {}", sess.out_path);
    } else {
        mgr.state = "idle".to_string();
    }
    cleanup_runtime_assets();
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_upstream_positional_opts() {
        let p = parse_params("start 1280 720 8000000 60 3 /sdcard/Movies/AZenith/test.mp4");
        assert_eq!(p.width, 1280);
        assert_eq!(p.height, 720);
        assert_eq!(p.bitrate, 8_000_000);
        assert_eq!(p.fps, 60);
        assert_eq!(p.audio_mode, 3);
        assert_eq!(p.out_path, "/sdcard/Movies/AZenith/test.mp4");
    }

    #[test]
    fn parses_key_value_opts_and_rejects_traversal() {
        let p = parse_params("size=1920x1080 bitrate=12000000 fps=90 audio=1 out=/sdcard/../etc/passwd.mp4");
        assert_eq!(p.width, 1920);
        assert_eq!(p.height, 1072); // 1080 aligned down to 16px macroblock boundary
        assert_eq!(p.bitrate, 12_000_000);
        assert_eq!(p.fps, 90);
        assert_eq!(p.audio_mode, 1);
        assert!(p.out_path.starts_with("/sdcard/Movies/AZenith/"));
    }
}
