//! System property access, shared by the daemon and the companion commands.

use std::process::Command;

use crate::common::android_ffi;
use crate::common::log::{comp, Lv, log_write};

// Path semua file di Config.toml (root repo) — jangan tambah path hardcoded di sini.

/// Returns the property value, or `""` when unset/empty (zero-fork bionic call).
pub(crate) fn getprop(key: &str) -> String {
    android_ffi::prop_get(key).unwrap_or_default()
}

/// Set a property. An empty `val` deletes it, which only the Magisk/KSU
/// `resetprop` tool can do (it also overrides `ro.*` values).
pub(crate) fn resetprop(key: &str, val: &str) {
    let status = if val.is_empty() {
        Command::new("resetprop").arg("--delete").arg(key).status()
    } else {
        Command::new("resetprop").arg(key).arg(val).status()
    };

    if let Err(e) = status {
        log_write(Lv::Error, comp::COMMON_PROP, &format!("resetprop failed key={} err={}", key, e));
    }
}

/// Set a property via bionic `__system_property_set` (zero-fork).
pub(crate) fn setprop(key: &str, val: &str) {
    if !android_ffi::prop_set(key, val) {
        log_write(Lv::Error, comp::COMMON_PROP, &format!("setprop failed key={} value={}", key, val));
    }
}
