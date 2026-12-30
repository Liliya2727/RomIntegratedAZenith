//! Profile **eco** (power saving).
//!
//! Follows the taxonomy order defined in [`super::common`]:
//! guard → resolve governor → apply governor → freq → log freq →
//! common tweaks → chipset → log.

use crate::common::log::comp;
use super::common::{
    apply_common_tweaks, apply_cpu_freq, apply_touchpanel, CommonTweaks, CpuFreqMode,
};
use crate::cmd::settings::chipsets::{apply_chipset, ChipsetProfile};
use crate::cmd::settings::utils::*;


const TWEAKS: CommonTweaks = CommonTweaks {
    vfs_cache_pressure: "120",
    drop_caches: None,
    power_efficient: "Y",
    stune_boost: "0",
    stune_boost_enabled: "0",
    stune_prefer_idle: "0",
    uclamp_top_min: "0",
    uclamp_top_latency_sensitive: "0",
    uclamp_fg_min: "0",
    uclamp_bg_max: "50",
    lock_sched_groups: true,
    restrict_bg_cpuset: true,
    battery_saver: "1",
    battery_saver_bool: "Y",
    split_lock_mitigate: "1",
    sched_features: &["NO_NEXT_BUDDY", "NO_TTWU_QUEUE"],
    block_io: None,
};

pub fn eco_mode() {
    // 2. Governor, I/O scheduler & Mali GPU governor
    apply_powersave_governor();
    apply_powersave_io();
    apply_powersave_mali_gov();

    // 4. CPU frequency (max capped to mid-freq inside setfreq/setfreqppm)
    apply_cpu_freq(CpuFreqMode::Normal);

    // 5. Log frequency mode
    log_info(comp::SETTINGS_CPU, &format!("set freq mode=low"));

    // 6. Shared tweaks
    apply_common_tweaks(&TWEAKS);

    // 6.5 Touch panel: restore stock latency limits
    apply_touchpanel(false);

    // 7. Clear background apps: performance profile only

    // 8. Chipset-specific tweaks
    apply_chipset(ChipsetProfile::Powersave);

    // 9. Done
    log_info(comp::SETTINGS_PROFILE, &format!("eco profile applied"));
}
