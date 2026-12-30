// ---------------- transaction codes (cache + native VDEX/DEX resolver) ----------------
use std::fs;
use std::sync::OnceLock;

use crate::common::android_ffi::prop_get;
use crate::common::log::{comp, debug, error, info, warn};

pub(crate) struct Codes {
    pub(crate) reg: u32,
    pub(crate) fg_act: u32,
    pub(crate) fg_svc: u32,
    pub(crate) died: u32,
    pub(crate) pm_name: u32,
    pub(crate) is_interactive: u32,
    pub(crate) is_saver: u32,
    pub(crate) get_zen: u32,
    pub(crate) disp_reg: u32,
    pub(crate) bat_prop: u32,
    pub(crate) proc_started: u32,
    pub(crate) focused_task: u32,
}

static CODES: OnceLock<Codes> = OnceLock::new();
pub(crate) fn codes() -> &'static Codes { CODES.get().unwrap() }
pub(crate) fn set_codes(c: Codes) { let _ = CODES.set(c); }

const Q: [&str; 12] = [
    "android.app.IActivityManager.Stub::TRANSACTION_registerProcessObserver",
    "android.app.IProcessObserver.Stub::TRANSACTION_onForegroundActivitiesChanged",
    "android.app.IProcessObserver.Stub::TRANSACTION_onForegroundServicesChanged",
    "android.app.IProcessObserver.Stub::TRANSACTION_onProcessDied",
    "android.content.pm.IPackageManager.Stub::TRANSACTION_getNameForUid",
    "android.os.IPowerManager.Stub::TRANSACTION_isInteractive",
    "android.os.IPowerManager.Stub::TRANSACTION_isPowerSaveMode",
    "android.app.INotificationManager.Stub::TRANSACTION_getZenMode",
    "android.hardware.display.IDisplayManager.Stub::TRANSACTION_registerCallback",
    "android.os.IBatteryPropertiesRegistrar.Stub::TRANSACTION_getProperty",
    "android.app.IProcessObserver.Stub::TRANSACTION_onProcessStarted",
    "android.app.IActivityTaskManager.Stub::TRANSACTION_getFocusedRootTaskInfo",
];

// Android 10-11 have getFocusedStackInfo; Android 12 renamed it to
// getFocusedRootTaskInfo.
const FOCUSED_STACK_Q: &str =
    "android.app.IActivityTaskManager.Stub::TRANSACTION_getFocusedStackInfo";

fn prop(k: &str) -> String {
    prop_get(k).unwrap_or_default()
}

fn parse_codes(text: &str) -> Option<Codes> {
    let get = |q: &str| {
        text.lines()
            .find_map(|l| {
                let (k, v) = l.rsplit_once(' ')?;
                if k == q { v.parse::<u32>().ok() } else { None }
            })
            .unwrap_or(0)
    };
    let proc_started = get(Q[10]);
    let c = Codes {
        reg: get(Q[0]),
        fg_act: get(Q[1]),
        fg_svc: get(Q[2]),
        died: get(Q[3]),
        pm_name: get(Q[4]),
        is_interactive: get(Q[5]),
        is_saver: get(Q[6]),
        get_zen: get(Q[7]),
        disp_reg: get(Q[8]),
        bat_prop: get(Q[9]),
        proc_started: if proc_started != 0 { proc_started } else { 1 },
        focused_task: {
            let root = get(Q[11]);
            if root != 0 { root } else { get(FOCUSED_STACK_Q) }
        },
    };
    // bat_prop is optional (the battery field becomes "unknown" if it is missing)
    let req = [
        c.reg,
        c.fg_act,
        c.died,
        c.pm_name,
        c.is_interactive,
        c.is_saver,
        c.get_zen,
        c.disp_reg,
    ];
    req.iter().all(|&v| v != 0).then_some(c)
}

fn log_codes(c: &Codes) {
    info!(
        comp::CODES,
        "transaction codes: registerProcessObserver={} fgActivities={} fgServices={} processDied={} onProcessStarted={} getNameForUid={}",
        c.reg, c.fg_act, c.fg_svc, c.died, c.proc_started, c.pm_name
    );
    info!(
        comp::CODES,
        "transaction codes: isInteractive={} isPowerSaveMode={} getZenMode={} registerDisplayCallback={} getProperty={} focusedTask={}",
        c.is_interactive, c.is_saver, c.get_zen, c.disp_reg, c.bat_prop, c.focused_task
    );
}

/// FNV-1a marker of the query list so adding/changing queries invalidates stale caches.
fn cache_marker() -> String {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for q in Q.iter() {
        for b in q.as_bytes() {
            h ^= *b as u64;
            h = h.wrapping_mul(0x0000_0100_0000_01b3);
        }
    }
    format!("#{:016x}", h)
}

fn cache_is_current(text: &str) -> bool {
    text.lines().next().map(str::trim) == Some(cache_marker().as_str())
}

pub(crate) fn load_codes() -> Option<Codes> {
    let sdk = prop("ro.build.version.sdk");
    let inc: String = prop("ro.build.version.incremental")
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { '_' })
        .collect();
    let cache = format!("{}.{sdk}.{inc}", crate::common::paths::CODES_CACHE);
    info!(comp::CODES, "device: sdk={sdk} incremental={inc}");

    if let Ok(t) = fs::read_to_string(&cache)
        && cache_is_current(&t)
        && let Some(c) = parse_codes(&t)
    {
        info!(comp::CODES, "transaction codes from cache: {cache}");
        log_codes(&c);
        return Some(c);
    }

    let mut queries: Vec<&'static str> = Q.to_vec();
    if sdk.parse::<u32>().map(|v| v < 31).unwrap_or(false) {
        queries.push(FOCUSED_STACK_Q);
    }

    info!(comp::CODES, "cache missing/invalid, resolving transaction codes natively from VDEX/DEX");
    let t0 = std::time::Instant::now();
    let out = crate::daemon::dex::resolve_queries(&queries);
    debug!(
        comp::CODES,
        "native VDEX/DEX resolver finished in {} ms, output:\n{}",
        t0.elapsed().as_millis(),
        out.trim_end()
    );

    let Some(c) = parse_codes(&out) else {
        error!(comp::CODES, "native VDEX/DEX resolver output incomplete, required codes not found");
        return None;
    };
    let cached_body = format!("{}\n{}", cache_marker(), out);
    match fs::write(&cache, cached_body) {
        Ok(()) => info!(comp::CODES, "transaction codes saved to cache: {cache}"),
        Err(e) => warn!(comp::CODES, "failed to save cache {cache}: {e}"),
    }
    log_codes(&c);
    if c.bat_prop == 0 {
        warn!(comp::CODES, "getProperty code not found, battery field not monitored");
    }
    Some(c)
}
