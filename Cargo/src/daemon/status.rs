// ---------------- system status (screen, battery saver, zen, battery, refresh rate) ----------------
// Pure rsbinder transport — zero libbinder_ndk FFI, zero shell forking.
use std::sync::OnceLock;
use std::{thread, time::Duration};

use rsbinder::SIBinder;

use crate::common::log::{comp, error, info, warn};
use crate::daemon::codes::codes;
use crate::daemon::rbinder;
use crate::daemon::state::sys_update;

const STATUS_POLL: Duration = Duration::from_millis(500);
const PROP_CAPACITY: i32 = 4; // BatteryManager.BATTERY_PROPERTY_CAPACITY
const PROP_STATUS: i32 = 6;   // BatteryManager.BATTERY_PROPERTY_STATUS
const RR_MODES_MAX: usize = 32;
const SF_TX_SET_ACTIVE_CONFIG: u32 = 1035;

static SVC_POWER: OnceLock<Option<SIBinder>> = OnceLock::new();
static SVC_NOTIFY: OnceLock<Option<SIBinder>> = OnceLock::new();
static SVC_BATPROP: OnceLock<Option<SIBinder>> = OnceLock::new();
static DISPLAY_CB: OnceLock<SIBinder> = OnceLock::new();

fn refresh_screen(why: &str) {
    let Some(Some(binder)) = SVC_POWER.get() else { return };
    match rbinder::call_i32("power", binder, codes().is_interactive) {
        Some(v) => sys_update(why, |s| s.screen = if v != 0 { "on" } else { "off" }),
        None => warn!(comp::STATUS, "isInteractive failed ({why})"),
    }
}

fn refresh_saver(why: &str) {
    let Some(Some(binder)) = SVC_POWER.get() else { return };
    match rbinder::call_i32("power", binder, codes().is_saver) {
        Some(v) => sys_update(why, |s| s.saver = if v != 0 { "on" } else { "off" }),
        None => warn!(comp::STATUS, "isPowerSaveMode failed ({why})"),
    }
}

fn refresh_zen(why: &str) {
    let Some(Some(binder)) = SVC_NOTIFY.get() else { return };
    match rbinder::call_i32("notification", binder, codes().get_zen) {
        Some(v) => sys_update(why, |s| s.zen = match v {
            0 => "off", 1 => "priority", 2 => "none", 3 => "alarms", _ => "unknown",
        }),
        None => warn!(comp::STATUS, "getZenMode failed ({why})"),
    }
}

// BatteryPropertiesRegistrar.getProperty(id) word layout after transact() strips
// the exception header:
//   [result][presence][lo][hi][string8 len]   API 35+
//   [result][presence][lo][hi]                API 29-34
fn parse_bat_words(w: &[i32]) -> Option<i64> {
    if w.first().copied() != Some(0) {
        return None;
    }
    let (lo, hi) = if w.get(1).copied() == Some(1) {
        (*w.get(2)?, w.get(3).copied().unwrap_or(0))
    } else {
        (*w.get(1)?, w.get(2).copied().unwrap_or(0))
    };
    let v = ((hi as i64) << 32) | (lo as u32 as i64);
    if v == i64::MIN { None } else { Some(v) }
}

fn bat_prop(id: i32) -> Option<i32> {
    let binder = SVC_BATPROP.get()?.as_ref()?;
    let mut reply = rbinder::transact("batteryproperties", binder, codes().bat_prop, |p| {
        let _ = p.write_i32(id);
    })?;
    let mut w = Vec::new();
    while w.len() < 8 {
        match reply.read_i32() {
            Ok(v) => w.push(v),
            Err(_) => break,
        }
    }
    i32::try_from(parse_bat_words(&w)?).ok()
}

fn battery_level_sysfs() -> Option<i32> {
    std::fs::read_to_string("/sys/class/power_supply/battery/capacity")
        .ok()?
        .trim()
        .parse::<i32>()
        .ok()
        .filter(|v| (0..=100).contains(v))
}

fn battery_charging_sysfs() -> Option<&'static str> {
    match std::fs::read_to_string("/sys/class/power_supply/battery/status")
        .ok()?
        .trim()
    {
        "Charging" | "Full" => Some("charging"),
        "Discharging" | "Not charging" => Some("discharging"),
        _ => None,
    }
}

fn battery_level() -> Option<i32> {
    bat_prop(PROP_CAPACITY).filter(|v| (0..=100).contains(v))
}

fn battery_charging() -> Option<&'static str> {
    match bat_prop(PROP_STATUS)? {
        2 | 5 => Some("charging"),
        3 | 4 => Some("discharging"),
        _ => None,
    }
}

fn refresh_battery(why: &str) {
    let lvl = battery_level().or_else(battery_level_sysfs);
    let chg = battery_charging().or_else(battery_charging_sysfs);
    if lvl.is_none() && chg.is_none() {
        return;
    }
    sys_update(why, |s| {
        if let Some(l) = lvl { s.level = l; }
        if let Some(c) = chg { s.charge = c; }
    });
}

// ---------------- binder callbacks ----------------
struct DisplayCallbackStub;

impl rsbinder::Remotable for DisplayCallbackStub {
    fn descriptor() -> &'static str {
        "android.hardware.display.IDisplayManagerCallback"
    }

    fn on_transact(
        &self,
        _code: rsbinder::TransactionCode,
        _reader: &mut rsbinder::Parcel,
        _reply: &mut rsbinder::Parcel,
    ) -> rsbinder::Result<()> {
        refresh_screen("display event");
        Ok(())
    }

    fn on_dump(&self, _writer: &mut dyn std::io::Write, _args: &[String]) -> rsbinder::Result<()> {
        Ok(())
    }
}

fn watch_status() {
    thread::spawn(|| loop {
        refresh_saver("status cycle");
        refresh_zen("status cycle");
        refresh_battery("status cycle");
        crate::daemon::profiler::tick();
        thread::sleep(STATUS_POLL);
    });
}

pub(crate) fn init_status() {
    let c = codes();

    let power = rbinder::service("power");
    if power.is_none() { warn!(comp::STATUS, "power service missing, screen/battery saver not monitored"); }
    let _ = SVC_POWER.set(power);

    let notif = rbinder::service("notification");
    if notif.is_none() { warn!(comp::STATUS, "notification service missing, zen_mode not monitored"); }
    let _ = SVC_NOTIFY.set(notif);

    let batp = rbinder::service("batteryproperties");
    if batp.is_none() { warn!(comp::STATUS, "batteryproperties missing, using sysfs fallback"); }
    let _ = SVC_BATPROP.set(batp);

    match rbinder::service("display") {
        Some(disp) => {
            let binder = rsbinder::Binder::new(DisplayCallbackStub);
            let sibinder = rsbinder::Interface::as_binder(&binder);
            let ok = rbinder::transact("display", &disp, c.disp_reg, |p| {
                let _ = p.write(&sibinder);
            })
            .is_some();
            if ok {
                let _ = DISPLAY_CB.set(sibinder);
                info!(comp::STATUS, "IDisplayManagerCallback registered with display");
            } else {
                error!(comp::STATUS, "display registerCallback denied, screen not monitored");
            }
        }
        None => warn!(comp::STATUS, "display service missing, screen not monitored"),
    }

    refresh_screen("startup");
    refresh_saver("startup");
    refresh_zen("startup");
    refresh_battery("startup");
    watch_status();
}

// ---------------- direct binder refresh rate (SurfaceFlinger 1035) ----------------

fn parse_sf_resolution(span: &str) -> Option<(u32, u32)> {
    if let Some(pos) = span.find("resolution=") {
        let rest = &span[pos + "resolution=".len()..];
        let token = rest
            .split(|c: char| c.is_whitespace() || c == ',' || c == '}')
            .next()?;
        let (w_s, h_s) = token.split_once('x').or_else(|| token.split_once('X'))?;
        let (w, h) = (w_s.parse::<u32>().ok()?, h_s.parse::<u32>().ok()?);
        if w > 0 && h > 0 {
            return Some((w, h));
        }
    }
    let w_pos = span.find("width=")?;
    let h_pos = span.find("height=")?;
    let w_tok = span[w_pos + "width=".len()..]
        .split(|c: char| !c.is_ascii_digit())
        .next()?;
    let h_tok = span[h_pos + "height=".len()..]
        .split(|c: char| !c.is_ascii_digit())
        .next()?;
    let (w, h) = (w_tok.parse::<u32>().ok()?, h_tok.parse::<u32>().ok()?);
    if w > 0 && h > 0 { Some((w, h)) } else { None }
}

fn parse_active_mode_id(line: &str) -> Option<i32> {
    for pat in ["activeConfig=", "activeModeId=", "activeMode="] {
        if let Some(pos) = line.find(pat) {
            let rest = line[pos + pat.len()..].trim_start();
            let digits = rest.split(|c: char| !c.is_ascii_digit()).next()?;
            if !digits.is_empty() {
                if let Ok(id) = digits.parse::<i32>() {
                    return Some(id);
                }
            }
        }
    }
    None
}

/// Parses `(mode_id, hz)` pairs from a `SurfaceFlinger` dump, filtering
/// multi-resolution panels to the active display resolution.
pub(crate) fn parse_sf_rr_modes(sf_out: &str) -> Vec<(i32, i32)> {
    let mut raw: Vec<(i32, i32, Option<(u32, u32)>)> = Vec::new();
    let mut active_res: Option<(u32, u32)> = None;
    let mut active_id: Option<i32> = None;

    for line in sf_out.lines() {
        if active_id.is_none() {
            active_id = parse_active_mode_id(line);
        }
        let line_lower = line.to_ascii_lowercase();
        let is_active_line = line_lower.contains("activemode") || line_lower.contains("active mode");

        let mut search_from = line;
        while let Some(pos) = search_from.find("id=") {
            if pos > 0 && search_from.as_bytes()[pos - 1].is_ascii_alphanumeric() {
                search_from = &search_from[pos + 3..];
                continue;
            }
            let after_id = &search_from[pos + 3..];
            let Some(id_end) = after_id.find(',') else {
                search_from = &search_from[pos + 3..];
                continue;
            };
            let Ok(id) = after_id[..id_end].parse::<i32>() else {
                search_from = &after_id[id_end..];
                continue;
            };
            let span_end = after_id[id_end..]
                .find('}')
                .map(|e| id_end + e)
                .unwrap_or(after_id.len());
            let span = &after_id[id_end..span_end];

            let res = parse_sf_resolution(span);
            if is_active_line && active_res.is_none() && res.is_some() {
                active_res = res;
            }

            let mut hz: Option<i32> = None;
            for pat in ["vsyncRate=", "refreshRate=", "fps=", "Hz="] {
                if let Some(vp) = span.find(pat) {
                    if let Some(first) = span[vp + pat.len()..].split_whitespace().next() {
                        if let Ok(h) = first.parse::<f32>() {
                            if h > 0.0 {
                                hz = Some(h as i32);
                                break;
                            }
                        }
                    }
                }
            }
            if let Some(hz) = hz {
                raw.push((id, hz, res));
            }
            search_from = &after_id[span_end..];
        }
    }

    let target_res = active_res
        .or_else(|| {
            active_id.and_then(|aid| {
                raw.iter()
                    .find(|&&(id, _, _)| id == aid)
                    .and_then(|&(_, _, res)| res)
            })
        })
        .or_else(|| raw.iter().find_map(|&(_, _, res)| res));

    let has_matching_res = target_res
        .map(|tr| raw.iter().any(|&(_, _, res)| res == Some(tr)))
        .unwrap_or(false);

    let mut modes: Vec<(i32, i32)> = Vec::new();
    for &(id, hz, res) in &raw {
        if has_matching_res && res != target_res {
            continue;
        }
        if !modes.iter().any(|&(_, existing)| existing == hz) && modes.len() < RR_MODES_MAX {
            modes.push((id, hz));
        }
    }

    if modes.is_empty() {
        for line in sf_out.lines() {
            for pat in ["vsyncRate=", "refreshRate="] {
                if let Some(pos) = line.find(pat) {
                    if let Some(first) = line[pos + pat.len()..].split_whitespace().next() {
                        if let Ok(hz_f) = first.parse::<f32>() {
                            let hz = hz_f as i32;
                            if hz > 0
                                && !modes.iter().any(|&(_, existing)| existing == hz)
                                && modes.len() < RR_MODES_MAX
                            {
                                modes.push((modes.len() as i32, hz));
                            }
                        }
                    }
                }
            }
        }
    }

    modes.sort_by_key(|&(_, hz)| hz);
    modes
}

/// Select the SurfaceFlinger mode ID for `target_fps` (exact match, else ±2 Hz).
pub(crate) fn select_rr_mode_id(modes: &[(i32, i32)], target_fps: i32) -> Option<i32> {
    let mut fallback: Option<(i32, i32)> = None;
    for &(id, hz) in modes {
        if hz == target_fps {
            return Some(id);
        }
        let diff = (hz - target_fps).abs();
        if diff <= 2 && fallback.map_or(true, |(_, best)| diff < best) {
            fallback = Some((id, diff));
        }
    }
    fallback.map(|(id, _)| id)
}

fn dump_surfaceflinger() -> Option<String> {
    rbinder::dump_service("SurfaceFlinger", &[]).or_else(|| {
        std::process::Command::new("/system/bin/dumpsys")
            .arg("SurfaceFlinger")
            .stdout(std::process::Stdio::piped())
            .stderr(std::process::Stdio::null())
            .output()
            .ok()
            .filter(|o| o.status.success())
            .map(|o| String::from_utf8_lossy(&o.stdout).into_owned())
    })
}

fn call_sf_set_active_config(mode_id: i32) -> bool {
    let binder_ok = rbinder::service_try("SurfaceFlinger", 5)
        .and_then(|sf| {
            rbinder::transact("SurfaceFlinger", &sf, SF_TX_SET_ACTIVE_CONFIG, |p| {
                let _ = p.write_i32(mode_id);
            })
        })
        .is_some();
    if binder_ok {
        return true;
    }
    std::process::Command::new("/system/bin/service")
        .args(["call", "SurfaceFlinger", "1035", "i32", &mode_id.to_string()])
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null())
        .status()
        .map(|s| s.success())
        .unwrap_or(false)
}

fn apply_settings_refresh_rate(target_fps: i32) -> bool {
    let mut any_ok = false;
    let keys = ["min_refresh_rate", "peak_refresh_rate", "user_refresh_rate"];
    for key in keys {
        let mut cmd = std::process::Command::new("/system/bin/settings");
        if target_fps <= 0 {
            cmd.args(["delete", "system", key]);
        } else {
            cmd.args(["put", "system", key, &format!("{target_fps}.0")]);
        }
        if cmd
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status()
            .map(|s| s.success())
            .unwrap_or(false)
        {
            any_ok = true;
        }
    }
    any_ok
}

/// Return supported refresh-rate modes for the active display resolution as a
/// compact JSON array (`[{"id":0,"hz":120},...]`), or `"[]"` if unavailable.
pub(crate) fn refresh_rate_modes_json() -> String {
    let Some(sf_out) = dump_surfaceflinger() else {
        return "[]".to_string();
    };
    let modes = parse_sf_rr_modes(&sf_out);
    let mut json = String::from("[");
    for (i, &(id, hz)) in modes.iter().enumerate() {
        if i > 0 {
            json.push(',');
        }
        json.push_str(&format!("{{\"id\":{id},\"hz\":{hz}}}"));
    }
    json.push(']');
    json
}

/// Switch the active display refresh rate via SurfaceFlinger `1035` (`setActiveConfig`)
/// AND `settings put system {min,peak,user}_refresh_rate` so Android 12–16's
/// `DisplayModeDirector` does not override the lock. Pass `0` to reset to Auto.
pub(crate) fn set_refresh_rate(target_fps: i32) -> bool {
    if target_fps < 0 {
        return false;
    }
    if target_fps == 0 {
        let sf_ok = call_sf_set_active_config(-1);
        let settings_ok = apply_settings_refresh_rate(0);
        info!(comp::STATUS, "set_refresh_rate: reset to auto (sf={sf_ok}, settings={settings_ok})");
        return sf_ok || settings_ok;
    }

    let sf_ok = dump_surfaceflinger()
        .and_then(|sf_out| {
            let modes = parse_sf_rr_modes(&sf_out);
            let id = select_rr_mode_id(&modes, target_fps);
            if id.is_none() {
                warn!(comp::STATUS, "set_refresh_rate: no matching SF mode for {target_fps}Hz (modes={modes:?})");
            }
            id
        })
        .map(call_sf_set_active_config)
        .unwrap_or(false);

    let settings_ok = apply_settings_refresh_rate(target_fps);
    let rate_str = target_fps.to_string();
    crate::common::prop::setprop("persist.vendor.display.refresh_rate", &rate_str);
    crate::common::prop::setprop("persist.sys.display.refresh_rate", &rate_str);

    if sf_ok || settings_ok {
        info!(
            comp::STATUS,
            "set_refresh_rate: applied {target_fps}Hz (sf={sf_ok}, settings={settings_ok})"
        );
        true
    } else {
        warn!(comp::STATUS, "set_refresh_rate: failed to apply {target_fps}Hz");
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bat_words_new_and_old_layouts() {
        assert_eq!(parse_bat_words(&[0, 1, 87, 0, -1]), Some(87));
        assert_eq!(parse_bat_words(&[0, 1, 42, 0]), Some(42));
        assert_eq!(parse_bat_words(&[0, 1, 0, i32::MIN, -1]), None);
        assert_eq!(parse_bat_words(&[1, 1, 87, 0]), None);
    }

    #[test]
    fn filters_multi_resolution_modes_to_active_resolution() {
        let sample = "\
            activeMode={id=0, hwcId=0, resolution=1440x3136, vsyncRate=120.00 Hz, dpi=510}\n\
            {id=0, hwcId=0, resolution=1440x3136, vsyncRate=120.00 Hz, dpi=510}\n\
            {id=1, hwcId=1, resolution=1080x2352, vsyncRate=60.00 Hz, dpi=382}\n\
            {id=3, hwcId=3, resolution=1440x3136, vsyncRate=60.00 Hz, dpi=510}\n\
            {id=5, hwcId=5, resolution=1440x3136, vsyncRate=90.00 Hz, dpi=510}\n";
        let modes = parse_sf_rr_modes(sample);
        assert_eq!(modes, vec![(3, 60), (5, 90), (0, 120)]);
        assert_eq!(select_rr_mode_id(&modes, 90), Some(5));
        assert_eq!(select_rr_mode_id(&modes, 120), Some(0));
    }
}
