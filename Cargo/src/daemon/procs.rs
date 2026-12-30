// ---------------- /proc scan: app process table + initial foreground guess ----------------
// Adapted from sysdaemon in azenith (procs.rs).
use std::fs;
use std::os::unix::fs::MetadataExt;
use std::sync::atomic::{AtomicI32, Ordering};

use crate::common::log::{comp, info};
use crate::daemon::state::is_app;

const SIDEPANEL_APP_PKG: &str = "com.android.azenithspace";
const SIDEPANEL_PROTECTED_ADJ: i32 = -800;
static CACHED_SIDEPANEL_PID: AtomicI32 = AtomicI32::new(0);

#[derive(Clone, Debug)]
pub(crate) struct AppProc {
    pub(crate) pid: i32,
    pub(crate) pkg: String,
    pub(crate) uid: i32,
    /// oom_score_adj: 0 means "top app" (the app the user is looking at).
    pub(crate) adj: i32,
    /// True when cmdline == base package (no `:service`/`:push` suffix).
    pub(crate) is_main: bool,
}

/// Base package of a process name: "com.foo.bar:remote" -> "com.foo.bar".
/// Shells, native binaries and zygote helpers are rejected.
pub(crate) fn base_pkg(name: &str) -> Option<String> {
    let name = name.trim();
    if name.is_empty() || name.contains('/') { return None; }
    let base = name.split(':').next().unwrap_or(name);
    if !base.contains('.') || base.starts_with('.') || base.ends_with("_zygote") { return None; }
    Some(base.to_string())
}

/// Raw process name (argv[0]) from `/proc/<pid>/cmdline`.
pub(crate) fn process_name(pid: i32) -> Option<String> {
    let raw = fs::read(format!("/proc/{pid}/cmdline")).ok()?;
    let first = raw.split(|&b| b == 0).next()?;
    let name = String::from_utf8_lossy(first).trim().to_string();
    (!name.is_empty()).then_some(name)
}

/// True when `pid` is the main process of `pkg` (exact cmdline match, no `:suffix`).
pub(crate) fn is_main_process(pid: i32, pkg: &str) -> bool {
    process_name(pid).as_deref() == Some(pkg)
}

/// Package of a running process, read from /proc/<pid>/cmdline.
pub(crate) fn pkg_of(pid: i32) -> Option<String> {
    let name = process_name(pid)?;
    base_pkg(&name)
}

pub(crate) fn adj_of(pid: i32) -> i32 {
    fs::read_to_string(format!("/proc/{pid}/oom_score_adj"))
        .ok()
        .and_then(|v| v.trim().parse().ok())
        .unwrap_or(999)
}

/// Every running process that belongs to a user app.
pub(crate) fn scan_apps() -> Vec<AppProc> {
    let mut out = Vec::new();
    let Ok(rd) = fs::read_dir("/proc") else { return out; };
    for e in rd.flatten() {
        let Ok(pid) = e.file_name().to_string_lossy().parse::<i32>() else { continue };
        let Ok(md) = e.metadata() else { continue };
        let uid = md.uid() as i32;
        if !is_app(uid) { continue; }
        let Some(raw_name) = process_name(pid) else { continue };
        let Some(pkg) = base_pkg(&raw_name) else { continue };
        let is_main = raw_name == pkg;
        out.push(AppProc { pid, pkg, uid, adj: adj_of(pid), is_main });
    }
    out
}

/// Find the main `com.android.azenithspace` process PID, using a cached PID fast-path.
fn find_sidepanel_app_pid() -> Option<i32> {
    let cached = CACHED_SIDEPANEL_PID.load(Ordering::Relaxed);
    if cached > 0 && process_name(cached).as_deref() == Some(SIDEPANEL_APP_PKG) {
        return Some(cached);
    }
    let Ok(rd) = fs::read_dir("/proc") else { return None; };
    for e in rd.flatten() {
        let Ok(pid) = e.file_name().to_string_lossy().parse::<i32>() else { continue };
        let Ok(md) = e.metadata() else { continue };
        if !is_app(md.uid() as i32) { continue; }
        if process_name(pid).as_deref() == Some(SIDEPANEL_APP_PKG) {
            CACHED_SIDEPANEL_PID.store(pid, Ordering::Relaxed);
            return Some(pid);
        }
    }
    CACHED_SIDEPANEL_PID.store(0, Ordering::Relaxed);
    None
}

/// Protect (`protect = true`) or release (`protect = false`) `com.android.azenithspace`
/// from LMKD during active gaming sessions by adjusting `/proc/<pid>/oom_score_adj`.
pub(crate) fn protect_sidepanel_oom(protect: bool) {
    if protect {
        let Some(pid) = find_sidepanel_app_pid() else { return; };
        let current = adj_of(pid);
        if current > SIDEPANEL_PROTECTED_ADJ {
            let path = format!("/proc/{pid}/oom_score_adj");
            if fs::write(&path, format!("{SIDEPANEL_PROTECTED_ADJ}")).is_ok() {
                info!(
                    comp::DAEMON,
                    "protected sidepanel oom_score_adj: pid={pid} ({current} -> {SIDEPANEL_PROTECTED_ADJ})"
                );
            }
        }
    } else {
        let cached = CACHED_SIDEPANEL_PID.swap(0, Ordering::Relaxed);
        if cached > 0 && process_name(cached).as_deref() == Some(SIDEPANEL_APP_PKG) {
            let current = adj_of(cached);
            if current < 0 {
                let _ = fs::write(format!("/proc/{cached}/oom_score_adj"), "200");
                info!(
                    comp::DAEMON,
                    "released sidepanel oom_score_adj: pid={cached} ({current} -> 200)"
                );
            }
        }
    }
}
