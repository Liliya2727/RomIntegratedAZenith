//! CPU governor detection, saving/restoring and installation, plus the HWUI
//! renderer.
//!
//! Governor lifecycle:
//!
//! 1. **Startup (`init_cpu_governor`)**: read the current governor on `cpu0`.
//!    If it is `"performance"` (or `"powersave"`), pick a non-performance
//!    fallback from `scaling_available_governors` (AZenith fallback order).
//!    Save that governor as the boot baseline (`cpugov::save`), then apply
//!    `custom_default_cpu_gov` if set (or the fallback if we had to leave
//!    `"performance"`).
//! 2. **Profile switch (`performance` / `eco`)**: re-read the current governor
//!    on `cpu0` first. If it is neither `"performance"` nor `"powersave"`,
//!    update the saved baseline (so manual user governor changes in balanced
//!    mode are preserved). If it *is* `"performance"`/`"powersave"` (e.g.
//!    `performance -> eco`), keep the existing saved baseline — or pick a
//!    fallback if nothing was saved yet. Only then apply the profile's target
//!    governor (respecting `custom_*_cpu_gov` and Lite Mode).
//! 3. **`balanced`**: apply `custom_default_cpu_gov` if set; otherwise restore
//!    the saved baseline (falling back via `scaling_available_governors` if
//!    none exists or if it is `"performance"`).

use std::fs;

use crate::cmd::settings::utils::common_chmod as chmod;
use crate::cmd::settings::utils::{getprop, log_info, resetprop, setprop};
use crate::common::cpugov;
use crate::common::log::{comp, warn};

const CPU0_DIR: &str = "/sys/devices/system/cpu/cpu0/cpufreq";

/// AZenith fallback order when the kernel boots on `"performance"` (or no
/// valid non-mode baseline is saved).
const FALLBACK_GOVS: [&str; 13] = [
    "scx",
    "schedhorizon",
    "walt",
    "sched_pixel",
    "sugov_ext",
    "uag",
    "schedplus",
    "energy_step",
    "ondemand",
    "schedutil",
    "interactive",
    "conservative",
    "powersave",
];

/// Governor currently set on cpu0 — read fresh from sysfs.
pub(crate) fn current() -> String {
    fs::read_to_string(format!("{CPU0_DIR}/scaling_governor"))
        .unwrap_or_default()
        .trim()
        .to_string()
}

fn available_governors() -> String {
    fs::read_to_string(format!("{CPU0_DIR}/scaling_available_governors")).unwrap_or_default()
}

/// Pick the first non-`"performance"` governor from `FALLBACK_GOVS` present in
/// `available` (whitespace-separated `scaling_available_governors`).
fn pick_fallback_governor(available: &str) -> Option<&'static str> {
    let tokens: Vec<&str> = available.split_whitespace().collect();
    FALLBACK_GOVS
        .iter()
        .copied()
        .find(|&gov| tokens.contains(&gov))
}

fn is_mode_governor(gov: &str) -> bool {
    gov == "performance" || gov == "powersave"
}

/// Resolve a safe non-`"performance"` baseline from `cur` and `available`.
fn resolve_baseline(cur: &str, available: &str) -> Option<String> {
    let cur = cur.trim();
    if !cur.is_empty() && !is_mode_governor(cur) {
        return Some(cur.to_string());
    }
    pick_fallback_governor(available).map(str::to_string)
}

/// Snapshot the current non-mode governor as the baseline.
///
/// - If `current()` is neither `"performance"` nor `"powersave"`, save it
///   (updating any previous baseline so manual tweaks while in balanced mode
///   are remembered).
/// - Otherwise (e.g. direct `performance <-> eco` switch or boot-boost on
///   `"performance"`), keep an existing valid saved baseline, or fall back to
///   `scaling_available_governors` if none is saved yet.
fn refresh_baseline() -> String {
    let cur = current();
    if !cur.is_empty() && !is_mode_governor(&cur) {
        if cpugov::saved() != cur {
            cpugov::save(&cur);
            log_info(comp::SETTINGS_CPU, &format!("saved baseline governor gov={cur}"));
        }
        return cur;
    }

    let saved = cpugov::saved();
    if !saved.is_empty() && !is_mode_governor(&saved) {
        return saved;
    }

    if let Some(fb) = resolve_baseline(&cur, &available_governors()) {
        cpugov::save(&fb);
        log_info(
            comp::SETTINGS_CPU,
            &format!("current governor is '{cur}', saved fallback baseline gov={fb}"),
        );
        return fb;
    }

    saved
}

fn write_gov_node(path: &str, gov: &str, lock: bool) -> bool {
    chmod(path, 0o644);
    let ok = fs::write(path, gov).is_ok();
    if lock {
        chmod(path, 0o444);
    }
    ok
}

/// Write `gov` to every cpufreq policy (`policy*/scaling_governor`, falling
/// back to `cpu*/cpufreq/scaling_governor`). `lock = true` restores `0o444`
/// (used by `performance`/`eco`); `lock = false` leaves `0o644` (`balanced`).
pub(crate) fn setgov_locked(gov: &str, lock: bool) -> bool {
    let mut touched = false;
    let mut succeeded = false;

    if let Ok(paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*/scaling_governor") {
        for path in paths.flatten() {
            if let Some(p_str) = path.to_str() {
                touched = true;
                if write_gov_node(p_str, gov, lock) {
                    succeeded = true;
                }
            }
        }
    }

    if !touched {
        if let Ok(paths) = glob::glob("/sys/devices/system/cpu/cpu*/cpufreq/scaling_governor") {
            for path in paths.flatten() {
                if let Some(p_str) = path.to_str() {
                    if write_gov_node(p_str, gov, lock) {
                        succeeded = true;
                    }
                }
            }
        }
    }

    succeeded
}

#[cfg(soc = "mediatek")]
pub(crate) fn setgov(gov: &str) {
    let _ = setgov_locked(gov, true);
}

fn apply(gov: &str, lock: bool, why: &str) {
    if setgov_locked(gov, lock) {
        log_info(comp::SETTINGS_CPU, &format!("{why} gov={gov}"));
    } else {
        warn!(comp::SETTINGS_CPU, "failed to apply governor gov={gov} ({why})");
    }
}

/// Boot-time governor initialization: capture a non-`"performance"` baseline
/// (using the AZenith fallback list if the kernel booted on `"performance"`),
/// persist it, and apply `custom_default_cpu_gov` or the fallback if needed.
pub(crate) fn init_cpu_governor() {
    let cur = current();
    let baseline = refresh_baseline();

    let custom = getprop("persist.sys.azenithIntg.custom_default_cpu_gov");
    if !custom.is_empty() {
        apply(&custom, false, "using custom default governor");
        return;
    }

    if is_mode_governor(&cur) && !baseline.is_empty() && baseline != cur {
        apply(&baseline, false, "applying fallback baseline governor");
    } else {
        log_info(comp::SETTINGS_CPU, &format!("keeping kernel baseline gov={baseline}"));
    }
}

/// `balanced` — restore the saved baseline (or `custom_default_cpu_gov`),
/// leaving the governor node unlocked (`0o644`).
pub(crate) fn apply_balanced_governor() {
    let custom = getprop("persist.sys.azenithIntg.custom_default_cpu_gov");
    if !custom.is_empty() {
        apply(&custom, false, "using custom governor");
        return;
    }

    let baseline = refresh_baseline();
    if baseline.is_empty() {
        warn!(comp::SETTINGS_CPU, "no baseline governor available to restore");
        return;
    }
    apply(&baseline, false, "restoring baseline governor");
}

/// Resolve the target governor for `performance` (respecting `lite_mode` and
/// `custom_performance_cpu_gov`).
pub(crate) fn resolve_performance_governor(lite_mode: bool) -> String {
    let custom = getprop("persist.sys.azenithIntg.custom_performance_cpu_gov");
    if !custom.is_empty() {
        return custom;
    }
    if lite_mode {
        let custom_def = getprop("persist.sys.azenithIntg.custom_default_cpu_gov");
        if !custom_def.is_empty() {
            return custom_def;
        }
        let saved = cpugov::saved();
        if !saved.is_empty() {
            return saved;
        }
        if let Some(fb) = pick_fallback_governor(&available_governors()) {
            return fb.to_string();
        }
    }
    "performance".to_string()
}

/// `performance` — refresh baseline first, then apply the mode governor.
pub(crate) fn apply_performance_governor(lite_mode: bool) {
    let _ = refresh_baseline();
    let target = resolve_performance_governor(lite_mode);
    let why = if !getprop("persist.sys.azenithIntg.custom_performance_cpu_gov").is_empty() {
        "using custom performance governor"
    } else if lite_mode {
        "applying lite-mode governor"
    } else {
        "applying mode governor"
    };
    apply(&target, !lite_mode, why);
}

/// `eco` — refresh baseline first, then apply `custom_powersave_cpu_gov` or
/// `"powersave"`.
pub(crate) fn apply_powersave_governor() {
    let _ = refresh_baseline();
    let custom = getprop("persist.sys.azenithIntg.custom_powersave_cpu_gov");
    if !custom.is_empty() {
        apply(&custom, true, "using custom powersave governor");
        return;
    }
    apply("powersave", true, "applying mode governor");
}

pub(crate) fn setrender(renderer: &str) {
    if renderer == "default" || renderer.is_empty() {
        setprop("debug.hwui.renderer", "");
        setprop("debug.renderengine.backend", "");
        setprop("debug.hwui.render_thread", "");
        setprop("debug.skia.threaded_mode", "");
        resetprop("ro.hwui.use_vulkan", "");

        log_info(comp::SETTINGS_RENDERER, "reset to default");
        return;
    }

    setprop("debug.hwui.renderer", renderer);

    if renderer.contains("threaded") {
        setprop("debug.hwui.render_thread", "true");
        if renderer.contains("skia") {
            setprop("debug.skia.threaded_mode", "true");
        } else {
            setprop("debug.skia.threaded_mode", "false");
        }
    } else {
        setprop("debug.hwui.render_thread", "false");
        setprop("debug.skia.threaded_mode", "false");
    }

    match renderer {
        "skiavk" | "skiavkthreaded" | "vulkan" => {
            setprop("debug.renderengine.backend", "vulkan");
            resetprop("ro.hwui.use_vulkan", "true");
        }
        "skiagl" | "skiaglthreaded" | "gles" | "opengl" | "openglthreaded" => {
            setprop("debug.renderengine.backend", "gles");
            resetprop("ro.hwui.use_vulkan", "false");
        }
        "software" => {
            setprop("debug.renderengine.backend", "");
            resetprop("ro.hwui.use_vulkan", "false");
        }
        _ => {
            if renderer.contains("vk") || renderer.contains("vulkan") {
                setprop("debug.renderengine.backend", "vulkan");
                resetprop("ro.hwui.use_vulkan", "true");
            } else if renderer.contains("gl") || renderer.contains("gles") {
                setprop("debug.renderengine.backend", "gles");
                resetprop("ro.hwui.use_vulkan", "false");
            } else {
                setprop("debug.renderengine.backend", "");
            }
        }
    }
    log_info(comp::SETTINGS_RENDERER, &format!("renderer applied renderer={}", renderer));
}

pub(crate) fn init_renderer() {
    let renderer = getprop("persist.sys.azenithConfIntg.renderer");

    if renderer.is_empty() || renderer.eq_ignore_ascii_case("default") {
        log_info(comp::SETTINGS_RENDERER, "default renderer, skipping setup");
        return;
    }

    log_info(comp::SETTINGS_RENDERER, &format!("applying renderer renderer={}", renderer));
    setrender(&renderer);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn picks_non_performance_fallback_in_priority_order() {
        let avail = "conservative ondemand userspace powersave performance schedutil";
        assert_eq!(pick_fallback_governor(avail), Some("ondemand"));

        let avail_mtk = "performance powersave sugov_ext schedutil";
        assert_eq!(pick_fallback_governor(avail_mtk), Some("sugov_ext"));

        let avail_only_perf = "performance";
        assert_eq!(pick_fallback_governor(avail_only_perf), None);
    }

    #[test]
    fn resolve_baseline_keeps_non_mode_and_falls_back_from_performance() {
        let avail = "performance powersave walt schedutil";
        assert_eq!(resolve_baseline("schedutil", avail).as_deref(), Some("schedutil"));
        assert_eq!(resolve_baseline("performance", avail).as_deref(), Some("walt"));
        assert_eq!(resolve_baseline("powersave", avail).as_deref(), Some("walt"));
    }
}
