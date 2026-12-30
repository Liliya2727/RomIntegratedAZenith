// ---------------- hosted service: vendor.azenith.IAZenithService ----------------
// Runs on the daemon's shared rsbinder transport (`daemon::rbinder`).
// Transaction codes come from the generated AIDL bindings; the .aidl under
// Cargo/aidl is the single source of truth and must be appended to in order
// (declaration order == transaction order).

use rsbinder::{hub, BinderResult, Interface};

include!(concat!(env!("OUT_DIR"), "/bindings.rs"));

use vendor::azenith::IAZenithService::{BnAZenithService, IAZenithService};

use crate::common::log::{comp, error, info};
use crate::common::paths::STATE_FILE;
use crate::daemon::{applist, perapp, profiler, status, tools, touchrec};

pub(crate) const IFACE_VERSION: i32 = 7;

const SERVICE_NAME: &str = "vendor.azenith.IAZenithService/default";

const CONF_PREFIX: &str = "persist.sys.azenithConfIntg.";
const INTG_PREFIX: &str = "persist.sys.azenithIntg.";

fn valid_config_key(key: &str) -> bool {
    !key.is_empty() && key.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
}

/// Resolve an AIDL config key to a validated `persist.sys.azenith*` property.
/// Accepts either:
/// - bare key (`"litemode"`) -> `"persist.sys.azenithConfIntg.litemode"`
/// - full `persist.sys.azenithConfIntg.<key>`
/// - full `persist.sys.azenithIntg.<key>` (rejecting `"state"` on write)
fn resolve_config_prop(key: &str, allow_state: bool) -> Option<String> {
    if let Some(suffix) = key.strip_prefix(CONF_PREFIX) {
        return valid_config_key(suffix).then(|| key.to_string());
    }
    if let Some(suffix) = key.strip_prefix(INTG_PREFIX) {
        if !allow_state && suffix == "state" {
            return None;
        }
        return valid_config_key(suffix).then(|| key.to_string());
    }
    valid_config_key(key).then(|| format!("{CONF_PREFIX}{key}"))
}

struct AZenithService;

impl Interface for AZenithService {}

impl IAZenithService for AZenithService {
    fn getApiVersion(&self) -> BinderResult<i32> {
        Ok(IFACE_VERSION)
    }

    fn setDisabled(&self, disabled: bool) -> BinderResult<bool> {
        let v = if disabled { "1" } else { "0" };
        crate::common::prop::setprop("persist.sys.azenithIntg.disabletweak", v);
        Ok(true)
    }

    fn isDisabled(&self) -> BinderResult<bool> {
        Ok(crate::common::prop::getprop("persist.sys.azenithIntg.disabletweak") == "1")
    }

    fn setConfig(&self, key: &str, value: &str) -> BinderResult<bool> {
        let Some(prop) = resolve_config_prop(key, false) else {
            error!(comp::DAEMON, "aidl: rejected config key '{key}'");
            return Ok(false);
        };
        crate::common::prop::setprop(&prop, value);
        if prop == "persist.sys.azenithConfIntg.schemeconfig" {
            std::thread::spawn(|| {
                crate::cmd::settings::apply_scheme_config(true);
            });
        }
        Ok(true)
    }

    fn addGame(&self, pkg: &str) -> BinderResult<bool> {
        Ok(crate::daemon::apps::looks_like_package(pkg) && applist::set_game(pkg, true))
    }

    fn removeGame(&self, pkg: &str) -> BinderResult<bool> {
        Ok(crate::daemon::apps::looks_like_package(pkg) && applist::set_game(pkg, false))
    }

    fn getGames(&self) -> BinderResult<String> {
        Ok(applist::games().join("\n"))
    }

    fn getState(&self) -> BinderResult<String> {
        Ok(std::fs::read_to_string(STATE_FILE).unwrap_or_default())
    }

    fn getConfig(&self, key: &str) -> BinderResult<String> {
        let Some(prop) = resolve_config_prop(key, true) else {
            return Ok(String::new());
        };
        Ok(crate::common::prop::getprop(&prop))
    }

    fn setProfile(&self, mode: i32) -> BinderResult<bool> {
        let Ok(mode_u8) = u8::try_from(mode) else {
            return Ok(false);
        };
        Ok(profiler::set_manual_profile(mode_u8))
    }

    fn getProfile(&self) -> BinderResult<i32> {
        Ok(i32::from(profiler::cur_mode()))
    }

    fn setAutoMode(&self, auto: bool) -> BinderResult<bool> {
        profiler::set_auto_mode(auto);
        Ok(true)
    }

    fn isAutoMode(&self) -> BinderResult<bool> {
        Ok(profiler::is_auto_mode())
    }

    fn setRefreshRate(&self, fps: i32) -> BinderResult<bool> {
        Ok(status::set_refresh_rate(fps))
    }

    fn getRefreshRateModes(&self) -> BinderResult<String> {
        Ok(status::refresh_rate_modes_json())
    }

    fn setRenderer(&self, renderer: &str) -> BinderResult<bool> {
        let renderer = renderer.to_string();
        crate::common::prop::setprop("persist.sys.azenithConfIntg.renderer", &renderer);
        std::thread::spawn(move || {
            crate::cmd::utility::setrender(&renderer);
        });
        Ok(true)
    }

    fn setDnd(&self, enabled: bool) -> BinderResult<bool> {
        std::thread::spawn(move || {
            crate::cmd::utility::set_dnd(enabled);
        });
        Ok(true)
    }

    fn clearBackgroundApps(&self) -> BinderResult<bool> {
        std::thread::spawn(|| {
            crate::cmd::settings::clear_background_apps();
        });
        Ok(true)
    }

    fn getLiveFps(&self) -> BinderResult<i32> {
        Ok(tools::live_fps())
    }

    fn setBypassCharging(&self, enabled: bool) -> BinderResult<bool> {
        Ok(tools::set_bypass_charging(enabled))
    }

    fn isBypassCharging(&self) -> BinderResult<bool> {
        Ok(tools::is_bypass_charging())
    }

    fn takeScreenshot(&self) -> BinderResult<String> {
        Ok(tools::take_screenshot())
    }

    fn startScreenRecord(&self, opts: &str) -> BinderResult<bool> {
        Ok(tools::start_screen_record(opts))
    }

    fn stopScreenRecord(&self) -> BinderResult<bool> {
        Ok(tools::stop_screen_record())
    }

    fn getScreenRecordState(&self) -> BinderResult<String> {
        Ok(tools::screen_record_state())
    }

    fn setAppConfig(&self, pkg: &str, key: &str, value: &str) -> BinderResult<bool> {
        Ok(perapp::set_key(pkg, key, value))
    }

    fn getAppConfig(&self, pkg: &str) -> BinderResult<String> {
        Ok(perapp::get_kv(pkg))
    }

    fn startFpsRecord(&self, pkg: &str) -> BinderResult<bool> {
        Ok(tools::start_fps_record(pkg))
    }

    fn stopFpsRecord(&self) -> BinderResult<bool> {
        Ok(tools::stop_fps_record())
    }

    fn getFpsRecordState(&self) -> BinderResult<String> {
        Ok(tools::fps_record_state())
    }

    fn startTouchRecord(&self, out_path: &str, status_path: &str, stop_flag_path: &str) -> BinderResult<bool> {
        Ok(touchrec::start_record(
            out_path.to_string(),
            status_path.to_string(),
            stop_flag_path.to_string(),
        ))
    }

    fn playTouchMacro(&self, file_path: &str, speed: f32, loop_count: i32, stop_flag_path: &str) -> BinderResult<bool> {
        Ok(touchrec::start_play(
            file_path.to_string(),
            speed,
            loop_count,
            stop_flag_path.to_string(),
        ))
    }

    fn stopTouchMacro(&self) -> BinderResult<bool> {
        Ok(touchrec::stop_all())
    }
}

/// Registers `vendor.azenith.IAZenithService/default` on the shared rsbinder
/// transport.
pub(crate) fn start_binder_server() {
    if !crate::daemon::rbinder::init() {
        error!(comp::DAEMON, "aidl: rsbinder transport unavailable");
        return;
    }
    let binder = BnAZenithService::new_binder(AZenithService);
    match hub::add_service(SERVICE_NAME, binder.as_binder()) {
        Ok(()) => info!(comp::DAEMON, "aidl: service registered as {SERVICE_NAME}"),
        Err(e) => error!(comp::DAEMON, "aidl: add_service failed: {e}"),
    }
}

#[cfg(test)]
mod tests {
    use super::resolve_config_prop;

    #[test]
    fn resolves_bare_and_prefixed_keys() {
        assert_eq!(
            resolve_config_prop("litemode", false).as_deref(),
            Some("persist.sys.azenithConfIntg.litemode")
        );
        assert_eq!(
            resolve_config_prop("persist.sys.azenithConfIntg.schemeconfig", false).as_deref(),
            Some("persist.sys.azenithConfIntg.schemeconfig")
        );
        assert_eq!(
            resolve_config_prop("persist.sys.azenithIntg.custom_default_cpu_gov", false).as_deref(),
            Some("persist.sys.azenithIntg.custom_default_cpu_gov")
        );
        assert_eq!(resolve_config_prop("persist.sys.azenithIntg.state", false), None);
        assert_eq!(
            resolve_config_prop("persist.sys.azenithIntg.state", true).as_deref(),
            Some("persist.sys.azenithIntg.state")
        );
        assert_eq!(resolve_config_prop("ro.build.version", false), None);
        assert_eq!(resolve_config_prop("bad.key", false), None);
        assert_eq!(resolve_config_prop("", false), None);
    }
}
