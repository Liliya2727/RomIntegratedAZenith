//! Chipset-specific tweaks.
//!
//! The chipset is selected at compile time through `[DEVICE] SOC` in
//! `Config.toml` (or the `AZENITH_SOC` environment variable), emitted by
//! `build.rs` as `--cfg soc="<name>"`. Only the selected chipset's module is
//! compiled into the binary — no code or strings from other SoCs exist in the
//! build artifact at all.
//!
//! Each chipset has three variants sharing the *same step order* — only the
//! written values differ, not which node gets touched first.

#[cfg(soc = "exynos")]
pub mod exynos;
#[cfg(soc = "mediatek")]
pub mod mediatek;
#[cfg(soc = "snapdragon")]
pub mod snapdragon;
#[cfg(soc = "tensor")]
pub mod tensor;
#[cfg(soc = "unisoc")]
pub mod unisoc;

/// Profile variant applied to the chipset.
#[derive(Clone, Copy, Debug)]
pub enum ChipsetProfile {
    Balanced,
    Performance,
    Powersave,
}

/// Dispatch chipset tweaks for the SoC this binary was compiled for.
#[cfg(soc = "mediatek")]
pub fn apply_chipset(profile: ChipsetProfile) {
    match profile {
        ChipsetProfile::Balanced => mediatek::mediatek_balance(),
        ChipsetProfile::Performance => mediatek::mediatek_performance(),
        ChipsetProfile::Powersave => mediatek::mediatek_powersave(),
    }
}

#[cfg(soc = "snapdragon")]
pub fn apply_chipset(profile: ChipsetProfile) {
    match profile {
        ChipsetProfile::Balanced => snapdragon::snapdragon_balance(),
        ChipsetProfile::Performance => snapdragon::snapdragon_performance(),
        ChipsetProfile::Powersave => snapdragon::snapdragon_powersave(),
    }
}

#[cfg(soc = "exynos")]
pub fn apply_chipset(profile: ChipsetProfile) {
    match profile {
        ChipsetProfile::Balanced => exynos::exynos_balance(),
        ChipsetProfile::Performance => exynos::exynos_performance(),
        ChipsetProfile::Powersave => exynos::exynos_powersave(),
    }
}

#[cfg(soc = "unisoc")]
pub fn apply_chipset(profile: ChipsetProfile) {
    match profile {
        ChipsetProfile::Balanced => unisoc::unisoc_balance(),
        ChipsetProfile::Performance => unisoc::unisoc_performance(),
        ChipsetProfile::Powersave => unisoc::unisoc_powersave(),
    }
}

#[cfg(soc = "tensor")]
pub fn apply_chipset(profile: ChipsetProfile) {
    match profile {
        ChipsetProfile::Balanced => tensor::tensor_balance(),
        ChipsetProfile::Performance => tensor::tensor_performance(),
        ChipsetProfile::Powersave => tensor::tensor_powersave(),
    }
}

#[cfg(soc = "none")]
pub fn apply_chipset(_profile: ChipsetProfile) {}
