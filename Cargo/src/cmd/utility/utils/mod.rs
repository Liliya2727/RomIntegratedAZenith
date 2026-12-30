//! Helpers and functions of the `utility` command (the former `binutils` crate).
//!
//! Everything is a thin layer over [`crate::common`]: properties, the forked
//! shell and node writes come from there. What is left is the CPU/governor,
//! thermal, trim and renderer work itself.

pub(crate) mod logging;
pub(crate) use self::logging::*;

use std::thread;
use std::time::Duration;

use glob::glob;

use crate::common::log::comp;
use crate::common::{fs as common_fs, prop, shell};

/// `persist.sys.azenithConfIntg.fstrim` — whether the module wants the trim run.
pub(crate) fn get_fstrim_state() -> String {
    prop::getprop("persist.sys.azenithConfIntg.fstrim")
}

/// Apply the CPU governor to every policy, then log the outcome once.
///
/// The node writes go through [`crate::common::fs::write_val`], which handles
/// the `chmod 644 → write → chmod 444` dance and logs each node once under
/// `[common.fs]`; this function only reports the aggregate result.
pub(crate) fn setsgov(gov: &str) {
    match glob("/sys/devices/system/cpu/cpu*/cpufreq/scaling_governor") {
        Ok(paths) => {
            let mut applied = false;
            for path in paths.flatten() {
                if let Some(p_str) = path.to_str() {
                    if common_fs::write_val(gov, p_str, &common_fs::node_name(p_str), true, comp::UTILITY_CPU) {
                        applied = true;
                    }
                }
            }
            if applied {
                log_info(comp::UTILITY_CPU, &format!("governor applied gov={}", gov));
            } else {
                log_warn(comp::UTILITY_CPU, &format!("governor not applied gov={} reason=no_paths", gov));
            }
        }
        Err(e) => log_error(comp::UTILITY_CPU, &format!("governor glob failed err={}", e)),
    }
}

/// Start or stop the thermal-core companion (`sys.azenith-rianixiathermalcore`).
pub(crate) fn setthermalcore(state: &str) {
    if state == "1" {
        if shell::system(comp::UTILITY_SHELL, "sys.azenith-rianixiathermalcore &") != 0 {
            log_error(comp::UTILITY_THERMAL, "spawn failed");
            return;
        }
        thread::sleep(Duration::from_millis(200));
        match shell::capture(comp::UTILITY_SHELL, "pgrep -f sys.azenith-rianixiathermalcore") {
            Some(pid) if !pid.is_empty() => log_info(comp::UTILITY_THERMAL, &format!("started pid={}", pid)),
            Some(_) => log_warn(comp::UTILITY_THERMAL, "started but pid not found"),
            None => log_error(comp::UTILITY_THERMAL, "pgrep failed"),
        }
    } else if shell::system(comp::UTILITY_SHELL, "pkill -9 -f sys.azenith-rianixiathermalcore") != 0 {
        log_error(comp::UTILITY_THERMAL, "stop failed");
    } else {
        log_info(comp::UTILITY_THERMAL, "stopped");
    }
}

/// Run `fstrim` through the framework, falling back to `sm fstrim`.
pub(crate) fn fstrim() {
    if get_fstrim_state() != "1" {
        return;
    }

    log_debug(comp::UTILITY_FSTRIM, "trying native framework");
    let mut status = shell::system(comp::UTILITY_SHELL, "vdc fstrim dotrim");
    if status != 0 {
        log_debug(comp::UTILITY_FSTRIM, "native failed, retrying via sm");
        status = shell::system(comp::UTILITY_SHELL, "sm fstrim");
    }

    if status == 0 {
        log_info(comp::UTILITY_FSTRIM, "trimmed unused blocks");
    } else {
        log_error(comp::UTILITY_FSTRIM, &format!("all trim commands failed status={}", status));
    }
}

pub(crate) fn enable_dnd() {
    if shell::system(comp::UTILITY_SHELL, "cmd notification set_dnd priority") == 0 {
        log_info(comp::UTILITY_DND, "enabled");
    } else {
        log_error(comp::UTILITY_DND, "enable failed");
    }
}

pub(crate) fn disable_dnd() {
    if shell::system(comp::UTILITY_SHELL, "cmd notification set_dnd off") == 0 {
        log_info(comp::UTILITY_DND, "disabled");
    } else {
        log_error(comp::UTILITY_DND, "disable failed");
    }
}

/// Switch display refresh rate to `rate` fps: tries direct SurfaceFlinger
/// binder transaction `1035` first (filtered by active resolution, zero fork),
/// falling back to `am broadcast` only if binder is unavailable.
pub(crate) fn setrefreshrates(rate: &str) {
    let target_fps = rate.parse::<i32>().unwrap_or(60);

    if crate::daemon::status::set_refresh_rate(target_fps) {
        log_info(comp::UTILITY_REFRESH, &format!("applied fps={} via binder", target_fps));
        return;
    }

    let status = shell::system(comp::UTILITY_SHELL, &format!(
        "am broadcast -a zx.azenith.SET_FPS -n zx.azenith/.RefreshRateReceiver --ei fps {}",
        target_fps
    ));

    if status == 0 {
        log_info(comp::UTILITY_REFRESH, &format!("applied fps={}", target_fps));
    } else {
        log_warn(comp::UTILITY_REFRESH, "receiver did not report success");
    }
}

/// Restart the whole module: kill the daemons, mark the state stopped, run
/// `service.sh` again.
pub(crate) fn restartservice() {
    let _ = shell::system(comp::UTILITY_SHELL, "pkill -9 -f sys.azenith-rianixiathermalcore");
    let _ = shell::system(comp::UTILITY_SHELL, "pkill -9 -f sys.azenith-service");
    let _ = shell::system(comp::UTILITY_SHELL, "pkill -9 -f sys.azenith-appmonitoring");

    // init.azenith.rc triggers on `state=1`; any other value keeps the service
    // down. "stopped" would also never match a later start, so use "0".
    prop::setprop("persist.sys.azenithIntg.state", "0");

    if shell::system(comp::UTILITY_SHELL, "sh /data/adb/modules/AZenith/service.sh &") != 0 {
        log_error(comp::DAEMON, "service restart failed");
    } else {
        log_info(comp::DAEMON, "services restarted");
    }
}

/// Map a renderer selection (`skiavk`, `skiavkthreaded`, `skiagl`,
/// `skiaglthreaded`, plus legacy aliases) to
/// `(debug.hwui.renderer, debug.renderengine.backend, ro.hwui.use_vulkan)`.
pub(crate) fn resolve_renderer_props(
    renderer: &str,
    sdk: u32,
) -> Option<(&'static str, &'static str, &'static str)> {
    let key = renderer.trim().to_ascii_lowercase();
    if key.is_empty() || key == "default" {
        return None;
    }

    let is_android_12_plus = sdk >= 31;
    match key.as_str() {
        "skiavk" | "vulkan" => Some((
            "skiavk",
            if is_android_12_plus { "skiavk" } else { "vulkan" },
            "true",
        )),
        "skiavkthreaded" => Some((
            "skiavk",
            if is_android_12_plus { "skiavkthreaded" } else { "vulkan" },
            "true",
        )),
        "skiagl" | "gles" | "opengl" | "openglthreaded" => Some((
            "skiagl",
            if is_android_12_plus { "skiagl" } else { "gles" },
            "false",
        )),
        "skiaglthreaded" => Some((
            "skiagl",
            if is_android_12_plus { "skiaglthreaded" } else { "gles" },
            "false",
        )),
        other => {
            if other.contains("vk") || other.contains("vulkan") {
                Some((
                    "skiavk",
                    if is_android_12_plus { "skiavk" } else { "vulkan" },
                    "true",
                ))
            } else if other.contains("gl") || other.contains("gles") {
                Some((
                    "skiagl",
                    if is_android_12_plus { "skiagl" } else { "gles" },
                    "false",
                ))
            } else {
                None
            }
        }
    }
}

/// Apply a HWUI + RenderEngine renderer selection (or reset to platform default).
pub(crate) fn setrender(renderer: &str) {
    let sdk = prop::getprop("ro.build.version.sdk")
        .trim()
        .parse::<u32>()
        .unwrap_or(31);

    let Some((hwui_renderer, re_backend, use_vulkan)) = resolve_renderer_props(renderer, sdk)
    else {
        prop::setprop("debug.hwui.renderer", "");
        prop::setprop("debug.renderengine.backend", "");
        prop::setprop("debug.hwui.render_thread", "");
        prop::setprop("debug.skia.threaded_mode", "");
        prop::resetprop("ro.hwui.use_vulkan", "");

        log_info(comp::UTILITY_RENDERER, "resetting renderers to default");
        return;
    };

    prop::setprop("debug.hwui.renderer", hwui_renderer);
    prop::setprop("debug.renderengine.backend", re_backend);
    prop::resetprop("ro.hwui.use_vulkan", use_vulkan);

    log_info(
        comp::UTILITY_RENDERER,
        &format!(
            "renderer applied requested={} hwui={} renderengine={} sdk={}",
            renderer, hwui_renderer, re_backend, sdk
        ),
    );
}

#[cfg(test)]
mod tests {
    use super::resolve_renderer_props;

    #[test]
    fn default_and_empty_reset_renderer() {
        assert_eq!(resolve_renderer_props("default", 34), None);
        assert_eq!(resolve_renderer_props("", 30), None);
    }

    #[test]
    fn android_12_plus_maps_four_renderers() {
        assert_eq!(resolve_renderer_props("skiavk", 34), Some(("skiavk", "skiavk", "true")));
        assert_eq!(
            resolve_renderer_props("skiavkthreaded", 34),
            Some(("skiavk", "skiavkthreaded", "true"))
        );
        assert_eq!(resolve_renderer_props("skiagl", 31), Some(("skiagl", "skiagl", "false")));
        assert_eq!(
            resolve_renderer_props("skiaglthreaded", 31),
            Some(("skiagl", "skiaglthreaded", "false"))
        );
    }

    #[test]
    fn android_10_11_uses_legacy_renderengine_backends() {
        assert_eq!(resolve_renderer_props("skiavk", 30), Some(("skiavk", "vulkan", "true")));
        assert_eq!(resolve_renderer_props("skiavkthreaded", 29), Some(("skiavk", "vulkan", "true")));
        assert_eq!(resolve_renderer_props("skiagl", 30), Some(("skiagl", "gles", "false")));
        assert_eq!(resolve_renderer_props("skiaglthreaded", 30), Some(("skiagl", "gles", "false")));
    }
}

/// Print `true`/`false` and exit 0/1 — the caller reads the exit status, not
/// the text, but keeping the text makes the command usable by hand.
pub(crate) fn check_mali_path() {
    if has_mali_node() {
        println!("true");
        std::process::exit(0);
    } else {
        println!("false");
        std::process::exit(1);
    }
}

/// `true` when a Mali devfreq node exists, so the caller knows whether the GPU
/// tweaks have anything to act on.
fn has_mali_node() -> bool {
    glob("/sys/class/devfreq/*.mali")
        .map(|mut paths| paths.next().is_some())
        .unwrap_or(false)
}
