//! Per-app game override store & runtime apply/restore engine.
//!
//! Persists overrides in `{GAMELIST_DIR}/perapp.conf` (one line per package:
//! `pkg|perf_lite_mode|dnd_on_gaming|refresh_rate|renderer|bypass_charging`)
//! with zero external serialization crates and atomic writes.
//!
//! When the profiler enters Performance mode for a game, `apply_for_game(pkg)`
//! applies any non-`"default"` overrides and records what it changed so
//! `restore_active()` cleanly reverts them when the game session ends.

use std::collections::BTreeMap;
use std::fs;
use std::sync::{Mutex, OnceLock};

use crate::common::log::{comp, info};
use crate::common::paths::{GAMELIST_DIR, PERAPP_FILE};
use crate::daemon::state::write_atomic;

#[derive(Clone, Debug, PartialEq, Eq)]
pub(crate) struct AppOverride {
    pub(crate) perf_lite_mode: String,
    pub(crate) dnd_on_gaming: String,
    pub(crate) refresh_rate: String,
    pub(crate) renderer: String,
    pub(crate) bypass_charging: String,
}

impl Default for AppOverride {
    fn default() -> Self {
        Self {
            perf_lite_mode: "default".to_string(),
            dnd_on_gaming: "default".to_string(),
            refresh_rate: "default".to_string(),
            renderer: "default".to_string(),
            bypass_charging: "default".to_string(),
        }
    }
}

impl AppOverride {
    pub(crate) fn is_all_default(&self) -> bool {
        self.perf_lite_mode == "default"
            && self.dnd_on_gaming == "default"
            && self.refresh_rate == "default"
            && self.renderer == "default"
            && self.bypass_charging == "default"
    }

    fn serialize_line(&self, pkg: &str) -> String {
        format!(
            "{pkg}|{}|{}|{}|{}|{}",
            self.perf_lite_mode,
            self.dnd_on_gaming,
            self.refresh_rate,
            self.renderer,
            self.bypass_charging,
        )
    }

    fn parse_line(line: &str) -> Option<(String, Self)> {
        let parts: Vec<&str> = line.trim().split('|').collect();
        if parts.len() < 6 {
            return None;
        }
        let pkg = parts[0].trim();
        if !crate::daemon::apps::looks_like_package(pkg) {
            return None;
        }
        Some((
            pkg.to_string(),
            Self {
                perf_lite_mode: sanitize_value(parts[1]),
                dnd_on_gaming: sanitize_value(parts[2]),
                refresh_rate: sanitize_value(parts[3]),
                renderer: sanitize_value(parts[4]),
                bypass_charging: sanitize_value(parts[5]),
            },
        ))
    }

    pub(crate) fn to_kv_string(&self) -> String {
        format!(
            "perf_lite_mode={}\ndnd_on_gaming={}\nrefresh_rate={}\nrenderer={}\nbypass_charging={}\n",
            self.perf_lite_mode,
            self.dnd_on_gaming,
            self.refresh_rate,
            self.renderer,
            self.bypass_charging,
        )
    }
}

fn sanitize_value(raw: &str) -> String {
    let v = raw.trim();
    if v.is_empty()
        || v.len() > 32
        || !v.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '.' || c == '-')
    {
        "default".to_string()
    } else {
        v.to_string()
    }
}

fn store_path() -> &'static str {
    PERAPP_FILE
}

fn store() -> &'static Mutex<BTreeMap<String, AppOverride>> {
    static STORE: OnceLock<Mutex<BTreeMap<String, AppOverride>>> = OnceLock::new();
    STORE.get_or_init(|| {
        let mut map = BTreeMap::new();
        if let Ok(raw) = fs::read_to_string(store_path()) {
            for line in raw.lines() {
                if let Some((pkg, ov)) = AppOverride::parse_line(line) {
                    if !ov.is_all_default() {
                        map.insert(pkg, ov);
                    }
                }
            }
        }
        Mutex::new(map)
    })
}

fn flush_locked(map: &BTreeMap<String, AppOverride>) {
    let mut out = String::new();
    for (pkg, ov) in map {
        if !ov.is_all_default() {
            out.push_str(&ov.serialize_line(pkg));
            out.push('\n');
        }
    }
    let _ = fs::create_dir_all(GAMELIST_DIR);
    write_atomic(store_path(), &out);
}

pub(crate) fn set_key(pkg: &str, key: &str, value: &str) -> bool {
    if !crate::daemon::apps::looks_like_package(pkg) {
        return false;
    }
    let val = sanitize_value(value);
    let mut map = store().lock().unwrap_or_else(|e| e.into_inner());
    if key == "reset" {
        map.remove(pkg);
        flush_locked(&map);
        info!(comp::DAEMON, "perapp: reset overrides for {pkg}");
        return true;
    }

    let entry = map.entry(pkg.to_string()).or_default();
    match key {
        "perf_lite_mode" => entry.perf_lite_mode = val,
        "dnd_on_gaming" => entry.dnd_on_gaming = val,
        "refresh_rate" => entry.refresh_rate = val,
        "renderer" => entry.renderer = val,
        "bypass_charging" => entry.bypass_charging = val,
        _ => return false,
    }
    if entry.is_all_default() {
        map.remove(pkg);
    }
    flush_locked(&map);
    info!(comp::DAEMON, "perapp: {pkg} {key}={value}");
    true
}

pub(crate) fn get_kv(pkg: &str) -> String {
    if !crate::daemon::apps::looks_like_package(pkg) {
        return String::new();
    }
    let map = store().lock().unwrap_or_else(|e| e.into_inner());
    map.get(pkg).map(AppOverride::to_kv_string).unwrap_or_default()
}

pub(crate) fn has_dnd_override(pkg: &str) -> bool {
    let map = store().lock().unwrap_or_else(|e| e.into_inner());
    map.get(pkg).is_some_and(|ov| ov.dnd_on_gaming != "default")
}

pub(crate) fn get_override(pkg: &str) -> Option<AppOverride> {
    let map = store().lock().unwrap_or_else(|e| e.into_inner());
    map.get(pkg).cloned()
}

// ---------------- Runtime apply / restore ----------------

#[derive(Default)]
struct ActiveApplied {
    pkg: String,
    saved_lite: Option<String>,
    dnd_applied: bool,
    rr_applied: bool,
    saved_renderer: Option<String>,
    bypass_applied: bool,
}

static ACTIVE_APPLIED: Mutex<Option<ActiveApplied>> = Mutex::new(None);

fn is_truthy(v: &str) -> bool {
    matches!(v.to_ascii_lowercase().as_str(), "1" | "true" | "yes" | "on")
}

/// Apply per-app overrides for `pkg` when entering Performance mode.
/// Must be called before `apply_mode(MODE_PERF)` so `perf_lite_mode` takes effect
/// during the profile run, and spawns non-blocking helpers for DND/RR/renderer/bypass.
pub(crate) fn apply_for_game(pkg: &str) {
    // Restore any previous game's overrides first if switching directly between games.
    {
        let active = ACTIVE_APPLIED.lock().unwrap_or_else(|e| e.into_inner());
        if active.as_ref().is_some_and(|a| a.pkg == pkg) {
            return;
        }
    }
    restore_active();

    let Some(ov) = get_override(pkg) else {
        return;
    };
    if ov.is_all_default() {
        return;
    }

    let mut applied = ActiveApplied {
        pkg: pkg.to_string(),
        ..Default::default()
    };

    // 1. Lite mode override (sync prop write so profile engine sees it immediately)
    if ov.perf_lite_mode != "default" {
        let prev = crate::common::prop::getprop("persist.sys.azenithConfIntg.litemode");
        let next = if is_truthy(&ov.perf_lite_mode) { "1" } else { "0" };
        if prev != next {
            applied.saved_lite = Some(prev);
            crate::common::prop::setprop("persist.sys.azenithConfIntg.litemode", next);
            info!(comp::PROFILER, "perapp[{pkg}]: litemode -> {next}");
        }
    }

    // 2. DND override
    let dnd_target = if ov.dnd_on_gaming != "default" {
        Some(is_truthy(&ov.dnd_on_gaming))
    } else {
        None
    };
    if let Some(true) = dnd_target {
        applied.dnd_applied = true;
    }

    // 3. Refresh rate override
    let rr_target = ov.refresh_rate.parse::<i32>().ok().filter(|&hz| hz > 0);
    if rr_target.is_some() {
        applied.rr_applied = true;
    }

    // 4. Renderer override
    let renderer_target = if ov.renderer != "default" {
        let prev = crate::common::prop::getprop("persist.sys.azenithConfIntg.renderer");
        applied.saved_renderer = Some(prev);
        Some(ov.renderer.clone())
    } else {
        None
    };

    // 5. Bypass charging override
    let bypass_target = if ov.bypass_charging != "default" {
        Some(is_truthy(&ov.bypass_charging))
    } else {
        None
    };
    if let Some(true) = bypass_target {
        applied.bypass_applied = true;
    }

    *ACTIVE_APPLIED.lock().unwrap_or_else(|e| e.into_inner()) = Some(applied);

    let pkg_owned = pkg.to_string();
    std::thread::spawn(move || {
        if let Some(enable) = dnd_target {
            crate::cmd::utility::set_dnd(enable);
            info!(comp::PROFILER, "perapp[{pkg_owned}]: dnd -> {enable}");
        }
        if let Some(hz) = rr_target {
            let _ = crate::daemon::status::set_refresh_rate(hz);
            info!(comp::PROFILER, "perapp[{pkg_owned}]: refresh_rate -> {hz}Hz");
        }
        if let Some(ref r) = renderer_target {
            crate::cmd::utility::setrender(r);
            info!(comp::PROFILER, "perapp[{pkg_owned}]: renderer -> {r}");
        }
        if let Some(enable) = bypass_target {
            let _ = crate::daemon::tools::set_bypass_charging(enable);
            info!(comp::PROFILER, "perapp[{pkg_owned}]: bypass_charging -> {enable}");
        }
    });
}

/// Revert any per-app overrides that were applied for the active game session.
pub(crate) fn restore_active() {
    let Some(applied) = ACTIVE_APPLIED.lock().unwrap_or_else(|e| e.into_inner()).take() else {
        return;
    };
    if let Some(prev_lite) = applied.saved_lite {
        let val = if prev_lite.is_empty() { "0" } else { prev_lite.as_str() };
        crate::common::prop::setprop("persist.sys.azenithConfIntg.litemode", val);
    }

    let pkg = applied.pkg;
    let dnd = applied.dnd_applied;
    let rr = applied.rr_applied;
    let saved_renderer = applied.saved_renderer;
    let bypass = applied.bypass_applied;

    if dnd || rr || saved_renderer.is_some() || bypass {
        std::thread::spawn(move || {
            if dnd {
                crate::cmd::utility::set_dnd(false);
            }
            if rr {
                let _ = crate::daemon::status::set_refresh_rate(0);
            }
            if let Some(prev) = saved_renderer {
                let r = if prev.is_empty() { "default" } else { prev.as_str() };
                crate::cmd::utility::setrender(r);
            }
            if bypass {
                let _ = crate::daemon::tools::set_bypass_charging(false);
            }
            info!(comp::PROFILER, "perapp[{pkg}]: overrides restored");
        });
    }
}

#[cfg(test)]
mod tests {
    use super::AppOverride;

    #[test]
    fn roundtrips_perapp_line() {
        let ov = AppOverride {
            perf_lite_mode: "true".into(),
            dnd_on_gaming: "true".into(),
            refresh_rate: "120".into(),
            renderer: "skiavk".into(),
            bypass_charging: "default".into(),
        };
        let line = ov.serialize_line("com.miHoYo.GenshinImpact");
        let (pkg, parsed) = AppOverride::parse_line(&line).expect("parse");
        assert_eq!(pkg, "com.miHoYo.GenshinImpact");
        assert_eq!(parsed, ov);
    }
}
