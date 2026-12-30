// ---------------- focused task poll (IActivityTaskManager.getFocusedRootTaskInfo) ----------------
//
// IProcessObserver only reports a process when its own foreground flag flips.
// A partial home gesture or missed oneway callback can leave our tracked
// foreground app stale. The focused root task is the authority on what is
// actually on screen, so we poll it lightly (1s, screen-on only) and scan the
// UTF-16 strings in the `RootTaskInfo` reply parcel to recover focus.

use std::sync::OnceLock;
use std::thread;
use std::time::{Duration, Instant};

use crate::common::log::{comp, debug, info};
use crate::daemon::codes::codes;
use crate::daemon::ndk::{call, parcel_words, service_try, P};
use crate::daemon::procs;
use crate::daemon::state;

const POLL: Duration = Duration::from_millis(1000);
/// /proc is only scanned when the process table does not know a candidate, and
/// at most this often.
const SCAN_EVERY: Duration = Duration::from_secs(5);

static SVC_TASK: OnceLock<usize> = OnceLock::new();

fn focused_task_bytes() -> Option<Vec<u8>> {
    let code = codes().focused_task;
    if code == 0 {
        return None;
    }
    let b = *SVC_TASK.get()? as P;
    if b.is_null() {
        return None;
    }
    let reply = call(b, code, |_| {})?;
    parcel_words(reply)
}

fn init_service() -> bool {
    if let Some(&p) = SVC_TASK.get() {
        return p != 0;
    }
    let c = codes();
    if c.focused_task == 0 {
        info!(comp::OBSERVER, "focused task poll disabled (transaction code not found)");
        let _ = SVC_TASK.set(0);
        return false;
    }
    let task = service_try(c"activity_task", c"android.app.IActivityTaskManager", 30);
    if task.is_null() {
        info!(comp::OBSERVER, "focused task poll disabled (activity_task service missing)");
        let _ = SVC_TASK.set(0);
        return false;
    }
    let _ = SVC_TASK.set(task as usize);
    true
}

/// Extract UTF-16 package names from a raw `RootTaskInfo` parcel payload.
pub(crate) fn packages_in(blob: &[u8]) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut i = 0;
    while i + 1 < blob.len() {
        if blob[i + 1] != 0 || !is_pkg_char(blob[i]) {
            i += 1;
            continue;
        }
        let start = i;
        let mut j = i;
        while j + 1 < blob.len() && blob[j + 1] == 0 && is_pkg_char(blob[j]) {
            j += 2;
        }
        let text: String = blob[start..j].iter().step_by(2).map(|&c| c as char).collect();
        let pkg = text.split('/').next().unwrap_or_default();
        if is_package(pkg) && !out.iter().any(|p| p == pkg) {
            out.push(pkg.to_string());
        }
        i = j.max(i + 1);
    }
    out
}

fn first_known(bytes: &[u8], known: &[String]) -> Option<String> {
    packages_in(bytes)
        .into_iter()
        .find(|p| known.iter().any(|k| k == p))
}

fn is_pkg_char(c: u8) -> bool {
    c.is_ascii_alphanumeric() || c == b'.' || c == b'_' || c == b'-'
}

fn is_package(s: &str) -> bool {
    if !s.contains('.') || s.len() > 255 {
        return false;
    }
    let mut count = 0;
    for p in s.split('.') {
        if p.is_empty() || !p.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-') {
            return false;
        }
        count += 1;
    }
    count >= 2
}

pub(crate) fn start() {
    if !init_service() {
        return;
    }

    thread::spawn(|| {
        let mut last_scan: Option<Instant> = None;
        loop {
            thread::sleep(POLL);
            // With the screen off the focused task can be the launcher behind
            // the keyguard; keep the last active app undisturbed.
            if state::screen() == "off" {
                continue;
            }
            let seq = state::focus_seq();
            let Some(bytes) = focused_task_bytes() else { continue };
            if bytes.len() < 8 {
                continue;
            }

            let known = state::known_packages();
            let raw_candidates = packages_in(&bytes);
            let first_known_pkg = first_known(&bytes, &known);
            let top_unknown = raw_candidates
                .first()
                .is_some_and(|top| first_known_pkg.as_deref() != Some(top.as_str()));

            let mut found = if !top_unknown {
                first_known_pkg
                    .as_deref()
                    .and_then(|pkg| state::proc_of_pkg(pkg).map(|(pid, uid)| (pkg.to_string(), pid, uid)))
            } else {
                None
            };

            if found.is_none() {
                let now = Instant::now();
                let can_scan = last_scan.is_none()
                    || last_scan.is_some_and(|t| now.duration_since(t) >= SCAN_EVERY);
                if can_scan {
                    last_scan = Some(now);
                    let apps = procs::scan_apps();
                    found = raw_candidates.into_iter().find_map(|pkg| {
                        apps.iter().find(|a| a.pkg == pkg).map(|a| {
                            state::add_proc(a.pid, &a.pkg, a.uid);
                            (pkg, a.pid, a.uid)
                        })
                    });
                }
                if found.is_none() {
                    found = first_known_pkg
                        .as_deref()
                        .and_then(|pkg| state::proc_of_pkg(pkg).map(|(pid, uid)| (pkg.to_string(), pid, uid)));
                }
            }

            let Some((pkg, pid, uid)) = found else { continue };
            let prev = state::focused_pkg();
            if prev.as_deref() == Some(pkg.as_str()) {
                continue;
            }
            debug!(
                comp::OBSERVER,
                "focused task poll: [{}] -> [{pkg}] pid={pid} uid={uid}",
                prev.unwrap_or_else(|| "none".to_string())
            );
            if !state::set_focused_if_seq(&pkg, pid, uid, "focused task poll", seq) {
                debug!(comp::OBSERVER, "focused task poll: ignoring stale reply for [{pkg}] pid={pid}");
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn parcel_str(s: &str) -> Vec<u8> {
        let mut v = Vec::new();
        v.extend_from_slice(&(s.len() as i32).to_le_bytes());
        for c in s.encode_utf16() {
            v.extend_from_slice(&c.to_le_bytes());
        }
        v.extend_from_slice(&[0, 0]);
        v
    }

    #[test]
    fn extracts_first_known_package_from_utf16_parcel() {
        let mut blob = Vec::new();
        blob.extend_from_slice(&parcel_str("android.intent.action.MAIN"));
        blob.extend_from_slice(&parcel_str("com.garena.game.df/.MainActivity"));
        blob.extend_from_slice(&parcel_str("com.android.launcher3"));
        let known = vec![
            "com.android.launcher3".to_string(),
            "com.garena.game.df".to_string(),
        ];
        assert_eq!(first_known(&blob, &known).as_deref(), Some("com.garena.game.df"));
    }
}
