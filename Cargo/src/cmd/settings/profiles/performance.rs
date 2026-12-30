//! Profile **performance** (gaming).
//!
//! Follows the taxonomy order defined in [`super::common`]:
//! guard → resolve governor → apply governor → freq → log freq →
//! common tweaks → clear bg apps → chipset → log.

use crate::common::log::comp;
use super::common::{
    apply_common_tweaks, apply_cpu_freq, apply_touchpanel, clear_background_apps_if_enabled,
    BlockIoTweaks, CommonTweaks, CpuFreqMode,
};
use crate::cmd::settings::chipsets::{apply_chipset, ChipsetProfile};
use crate::cmd::settings::utils::*;


const BLOCK_IO: BlockIoTweaks = BlockIoTweaks {
    read_ahead_kb: "32",
    nr_requests: "32",
};

const TWEAKS: CommonTweaks = CommonTweaks {
    vfs_cache_pressure: "80",
    drop_caches: Some("3"),
    power_efficient: "N",
    stune_boost: "1",
    stune_boost_enabled: "1",
    stune_prefer_idle: "1",
    uclamp_top_min: "20",
    uclamp_top_latency_sensitive: "1",
    uclamp_fg_min: "0",
    uclamp_bg_max: "50",
    lock_sched_groups: true,
    restrict_bg_cpuset: true,
    battery_saver: "0",
    battery_saver_bool: "N",
    split_lock_mitigate: "0",
    sched_features: &["NEXT_BUDDY", "NO_TTWU_QUEUE"],
    block_io: Some(BLOCK_IO),
};

pub fn performance_profile() {
    let lite_mode = get_litemode();

    // 2. Governor, I/O scheduler & Mali GPU governor
    apply_performance_governor(lite_mode);
    apply_performance_io();
    apply_performance_mali_gov();

    // 4. CPU frequency
    apply_cpu_freq(CpuFreqMode::MaxAvailable);

    // 5. Log frequency mode
    if !lite_mode {
        log_info(comp::SETTINGS_CPU, &format!("set freq mode=max_available"));
    } else {
        log_info(comp::SETTINGS_CPU, &format!("set freq mode=normal"));
    }

    // 6. Shared tweaks
    apply_common_tweaks(&TWEAKS);

    // 6.5 Touch panel latency
    apply_touchpanel(true);

    // 7. Clear background apps
    clear_background_apps_if_enabled();

    // 8. Chipset-specific tweaks (skipped in Lite Mode)
    if !lite_mode {
        apply_chipset(ChipsetProfile::Performance);
    }

    // 9. Done
    log_info(comp::SETTINGS_PROFILE, &format!("performance profile applied"));
}
