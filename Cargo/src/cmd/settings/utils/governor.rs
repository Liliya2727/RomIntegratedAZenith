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
use crate::cmd::settings::utils::{getprop, log_info, write_lock, write_unlock};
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
    crate::cmd::utility::setrender(renderer);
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

// ---------------- I/O Scheduler (per-profile) ----------------

const IO_SCHED_BASELINE_FILE: &str = "default_io_sched";
const MALI_GOV_BASELINE_FILE: &str = "default_mali_gov";

/// Extract the active token inside `[...]` from a kernel `/sys/block/*/queue/scheduler` line,
/// e.g. `"none [mq-deadline] kyber bfq"` -> `Some("mq-deadline")`.
pub(crate) fn parse_active_io_scheduler(raw: &str) -> Option<String> {
    let start = raw.find('[')?;
    let end = raw[start + 1..].find(']')?;
    let sched = raw[start + 1..start + 1 + end].trim();
    if sched.is_empty() { None } else { Some(sched.to_string()) }
}

fn block_scheduler_paths() -> Vec<String> {
    let mut out = Vec::new();
    if let Ok(entries) = std::fs::read_dir("/sys/block") {
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.starts_with("loop") || name.starts_with("ram") || name.starts_with("zram") {
                continue;
            }
            let sched_path = format!("/sys/block/{name}/queue/scheduler");
            if std::path::Path::new(&sched_path).exists() {
                out.push(sched_path);
            }
        }
    }
    out
}

fn saved_baseline_file(filename: &str) -> String {
    let path = format!("{}/{filename}", crate::common::paths::API_DIR);
    std::fs::read_to_string(path)
        .map(|s| s.trim().to_string())
        .unwrap_or_default()
}

fn write_baseline_file(filename: &str, value: &str) {
    if value.is_empty() {
        return;
    }
    let _ = std::fs::create_dir_all(crate::common::paths::API_DIR);
    let path = format!("{}/{filename}", crate::common::paths::API_DIR);
    let _ = std::fs::write(path, format!("{value}\n"));
}

fn apply_io_scheduler_value(sched: &str, lock: bool, why: &str) {
    if sched.is_empty() || sched.eq_ignore_ascii_case("default") {
        return;
    }
    let mut applied = 0usize;
    for path in block_scheduler_paths() {
        let avail = std::fs::read_to_string(&path).unwrap_or_default();
        let supported = avail
            .split_whitespace()
            .any(|tok| tok.trim_matches(|c| c == '[' || c == ']') == sched);
        if !supported {
            continue;
        }
        if lock {
            write_lock(sched, &path);
        } else {
            write_unlock(sched, &path);
        }
        applied += 1;
    }
    if applied > 0 {
        log_info(comp::SETTINGS_PROFILE, &format!("applied io_sched={sched} blocks={applied} ({why})"));
    }
}

pub(crate) fn init_io_scheduler() {
    let baseline = block_scheduler_paths()
        .into_iter()
        .find_map(|p| std::fs::read_to_string(p).ok().and_then(|s| parse_active_io_scheduler(&s)))
        .unwrap_or_default();
    if !baseline.is_empty() {
        write_baseline_file(IO_SCHED_BASELINE_FILE, &baseline);
        crate::common::prop::setprop("persist.sys.azenithIntg.default_balanced_IO", &baseline);
    }
    let custom = getprop("persist.sys.azenithIntg.custom_default_balanced_IO");
    if !custom.is_empty() {
        apply_io_scheduler_value(&custom, false, "custom default I/O scheduler");
    }
}

pub(crate) fn apply_balanced_io() {
    let custom = getprop("persist.sys.azenithIntg.custom_default_balanced_IO");
    if !custom.is_empty() {
        apply_io_scheduler_value(&custom, false, "custom balanced I/O");
        return;
    }
    let baseline = saved_baseline_file(IO_SCHED_BASELINE_FILE);
    if !baseline.is_empty() {
        apply_io_scheduler_value(&baseline, false, "baseline balanced I/O");
    }
}

pub(crate) fn apply_performance_io() {
    let custom = getprop("persist.sys.azenithIntg.custom_performance_IO");
    if !custom.is_empty() {
        apply_io_scheduler_value(&custom, true, "custom performance I/O");
    }
}

pub(crate) fn apply_powersave_io() {
    let custom = getprop("persist.sys.azenithIntg.custom_powersave_IO");
    if !custom.is_empty() {
        apply_io_scheduler_value(&custom, true, "custom powersave I/O");
    }
}

// ---------------- Mali GPU Governor (per-profile) ----------------

fn mali_governor_paths() -> Vec<String> {
    let mut out = Vec::new();
    for pattern in [
        "/sys/class/devfreq/*mali*/governor",
        "/sys/devices/platform/*mali*/devfreq/*/governor",
        "/sys/devices/platform/soc/*mali*/devfreq/*/governor",
    ] {
        if let Ok(paths) = glob::glob(pattern) {
            for p in paths.flatten() {
                if let Some(s) = p.to_str() {
                    let s = s.to_string();
                    if !out.contains(&s) {
                        out.push(s);
                    }
                }
            }
        }
    }
    out
}

fn apply_mali_gov_value(gov: &str, lock: bool, why: &str) {
    if gov.is_empty() || gov.eq_ignore_ascii_case("default") {
        return;
    }
    let mut applied = 0usize;
    for path in mali_governor_paths() {
        let avail_path = path.replace("/governor", "/available_governors");
        if let Ok(avail) = std::fs::read_to_string(&avail_path) {
            if !avail.split_whitespace().any(|g| g == gov) {
                continue;
            }
        }
        if lock {
            write_lock(gov, &path);
        } else {
            write_unlock(gov, &path);
        }
        applied += 1;
    }
    if applied > 0 {
        log_info(comp::SETTINGS_PROFILE, &format!("applied mali_gov={gov} nodes={applied} ({why})"));
    }
}

pub(crate) fn init_mali_governor() {
    let baseline = mali_governor_paths()
        .into_iter()
        .find_map(|p| std::fs::read_to_string(p).ok().map(|s| s.trim().to_string()))
        .filter(|s| !s.is_empty())
        .unwrap_or_default();
    if !baseline.is_empty() {
        write_baseline_file(MALI_GOV_BASELINE_FILE, &baseline);
        crate::common::prop::setprop("persist.sys.azenithIntg.default_maligpu_gov", &baseline);
    }
    let custom = getprop("persist.sys.azenithIntg.custom_default_maligpu_gov");
    if !custom.is_empty() {
        apply_mali_gov_value(&custom, false, "custom default Mali governor");
    }
}

pub(crate) fn apply_balanced_mali_gov() {
    let custom = getprop("persist.sys.azenithIntg.custom_default_maligpu_gov");
    if !custom.is_empty() {
        apply_mali_gov_value(&custom, false, "custom balanced Mali governor");
        return;
    }
    let baseline = saved_baseline_file(MALI_GOV_BASELINE_FILE);
    if !baseline.is_empty() {
        apply_mali_gov_value(&baseline, false, "baseline balanced Mali governor");
    }
}

pub(crate) fn apply_performance_mali_gov() {
    let custom = getprop("persist.sys.azenithIntg.custom_performance_maligpu_gov");
    if !custom.is_empty() {
        apply_mali_gov_value(&custom, true, "custom performance Mali governor");
    }
}

pub(crate) fn apply_powersave_mali_gov() {
    let custom = getprop("persist.sys.azenithIntg.custom_powersave_maligpu_gov");
    if !custom.is_empty() {
        apply_mali_gov_value(&custom, true, "custom powersave Mali governor");
    }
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

    #[test]
    fn parses_active_bracketed_io_scheduler() {
        assert_eq!(
            parse_active_io_scheduler("none [mq-deadline] kyber bfq\n").as_deref(),
            Some("mq-deadline")
        );
        assert_eq!(parse_active_io_scheduler("[none]").as_deref(), Some("none"));
        assert_eq!(parse_active_io_scheduler("none kyber"), None);
    }
}
