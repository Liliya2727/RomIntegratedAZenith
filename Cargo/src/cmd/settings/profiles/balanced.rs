//! Profile **balanced** (daily use).
//!
//! Follows the taxonomy order defined in [`super::common`]:
//! guard → resolve governor → apply governor → freq → log freq →
//! common tweaks → chipset → log.

use crate::common::log::comp;
use super::common::{
    apply_common_tweaks, apply_cpu_freq, apply_touchpanel, BlockIoTweaks, CommonTweaks,
    CpuFreqMode,
};
use crate::cmd::settings::chipsets::{apply_chipset, ChipsetProfile};
use crate::cmd::settings::utils::*;


const BLOCK_IO: BlockIoTweaks = BlockIoTweaks {
    read_ahead_kb: "128",
    nr_requests: "64",
};

const TWEAKS: CommonTweaks = CommonTweaks {
    vfs_cache_pressure: "100",
    drop_caches: None,
    power_efficient: "Y",
    stune_boost: "0",
    stune_boost_enabled: "0",
    stune_prefer_idle: "0",
    uclamp_top_min: "0",
    uclamp_top_latency_sensitive: "0",
    uclamp_fg_min: "0",
    uclamp_bg_max: "max",
    lock_sched_groups: false,
    restrict_bg_cpuset: false,
    battery_saver: "0",
    battery_saver_bool: "N",
    split_lock_mitigate: "1",
    sched_features: &["NEXT_BUDDY", "TTWU_QUEUE"],
    block_io: Some(BLOCK_IO),
};

pub fn balanced_profile() {
    // 2. Governor, I/O scheduler & Mali GPU governor: back to baseline / custom
    apply_balanced_governor();
    apply_balanced_io();
    apply_balanced_mali_gov();

    // 4. CPU frequency
    apply_cpu_freq(CpuFreqMode::Normal);

    // 5. Log frequency mode
    if getprop("persist.sys.azenithConfIntg.freqoffset") == "Disabled" {
        log_info(comp::SETTINGS_CPU, &format!("set freq mode=normal"));
    } else {
        log_info(comp::SETTINGS_CPU, &format!("set freq mode=normal_selected"));
    }

    // 6. Shared tweaks
    apply_common_tweaks(&TWEAKS);

    // 6.5 Touch panel: restore stock latency limits
    apply_touchpanel(false);

    // 7. Clear background apps: performance profile only

    // 8. Chipset-specific tweaks
    apply_chipset(ChipsetProfile::Balanced);

    // 9. Done
    log_info(comp::SETTINGS_PROFILE, &format!("balanced profile applied"));
}
