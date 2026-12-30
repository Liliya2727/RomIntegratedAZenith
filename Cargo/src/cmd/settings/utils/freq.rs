//! CPU frequency reads/writes (plain sysfs and the MediaTek PPM path).

use crate::cmd::settings::utils::{common_chmod as chmod, write_lock, write_unlock};
use crate::cmd::settings::utils::{get_curprofile, get_limiter, get_litemode, log_debug};
use crate::common::log::comp;
use std::fs;
use std::path::Path;

pub(crate) fn read_freqs(path: &str) -> Vec<u64> {
    let mut freqs: Vec<u64> = fs::read_to_string(path)
        .unwrap_or_default()
        .split_whitespace()
        .filter_map(|s: &str| s.parse().ok())
        .collect();
    freqs.sort_unstable();
    freqs
}

#[cfg(not(soc = "none"))]
pub(crate) fn which_maxfreq(path: &str) -> Option<u64> {
    read_freqs(path).into_iter().max()
}

#[cfg(not(soc = "none"))]
pub(crate) fn which_minfreq(path: &str) -> Option<u64> {
    read_freqs(path).into_iter().min()
}

pub(crate) fn which_midfreq(path: &str) -> Option<u64> {
    let freqs = read_freqs(path);
    if freqs.is_empty() {
        return None;
    }
    // Equivalent to the awk middle-value logic
    Some(freqs[freqs.len() / 2])
}

/// Find the frequency in `file` that is closest to `target`.
pub(crate) fn setfreqs(file: &str, target: u64) -> u64 {
    let freqs = read_freqs(file);
    if freqs.is_empty() {
        return target;
    }
    *freqs
        .iter()
        .min_by_key(|&&f| (f as i64 - target as i64).abs())
        .unwrap_or(&target)
}

/// Maximum GPU frequency parsed from the MediaTek OPP dump.
#[cfg(soc = "mediatek")]
pub(crate) fn get_mtk_gpu_max_freq() -> Option<u64> {
    let content = fs::read_to_string("/proc/gpufreq/gpufreq_opp_dump").unwrap_or_default();
    content.lines()
        .filter(|line: &&str| line.contains("freq = "))
        .filter_map(|line: &str| line.split("freq = ").nth(1)?.split_whitespace().next()?.parse::<u64>().ok())
        .max()
}

/// Re-apply the balanced frequency at runtime
pub(crate) fn applyfreqbalance() {
    if Path::new("/proc/ppm").exists() {
        setfreqppm();
    } else {
        setfreq();
    }
}

/// Re-apply the performance frequency at runtime.
pub(crate) fn applyfreqgame() {
    if Path::new("/proc/ppm").exists() {
        setgamefreqppm();
    } else {
        setgamefreq();
    }
}

pub(crate) fn setfreqppm() {
    if !Path::new("/proc/ppm").exists() {
        return;
    }

    let limiter = get_limiter();
    let curprofile = get_curprofile();
    let lock_max = limiter < 100 || curprofile == "3";
    let mut cluster = 0;

    if let Ok(paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*") {
        for path in paths.flatten() {
            let p_str = path.to_str().unwrap();
            let policy_name = path.file_name().unwrap_or_default().to_string_lossy();

            let cpu_maxfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_max_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);
            let cpu_minfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_min_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);

            let new_max_target = cpu_maxfreq * limiter / 100;
            let avail_file = format!("{}/scaling_available_frequencies", p_str);
            let mut new_maxfreq = setfreqs(&avail_file, new_max_target);

            if curprofile == "3" {
                if let Some(mid) = which_midfreq(&avail_file) {
                    new_maxfreq = new_maxfreq.min(mid);
                }
            }

            let max_cmd = format!("{} {}", cluster, new_maxfreq);
            let min_cmd = format!("{} {}", cluster, cpu_minfreq);
            if lock_max {
                write_lock(&max_cmd, "/proc/ppm/policy/hard_userlimit_max_cpu_freq");
                write_lock(&max_cmd, "/proc/ppm/policy/userlimit_max_cpu_freq");
                write_lock(&new_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            } else {
                write_unlock(&max_cmd, "/proc/ppm/policy/hard_userlimit_max_cpu_freq");
                write_unlock(&max_cmd, "/proc/ppm/policy/userlimit_max_cpu_freq");
                write_unlock(&new_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            }
            write_unlock(&min_cmd, "/proc/ppm/policy/hard_userlimit_min_cpu_freq");
            write_unlock(&min_cmd, "/proc/ppm/policy/userlimit_min_cpu_freq");
            write_unlock(&cpu_minfreq.to_string(), &format!("{}/scaling_min_freq", p_str));

            log_debug(comp::SETTINGS_CPU, &format!("set policy={} maxfreq={} minfreq={}", policy_name, new_maxfreq, cpu_minfreq));
            cluster += 1;
        }
    }
}

pub(crate) fn setfreq() {
    let limiter = get_limiter();
    let curprofile = get_curprofile();
    let lock_max = limiter < 100 || curprofile == "3";

    if let Ok(paths) = glob::glob("/sys/devices/system/cpu/*/cpufreq") {
        for path in paths.flatten() {
            let p_str = path.to_str().unwrap();

            let policy_name = path.parent()
                .and_then(|p: &Path| p.file_name())
                .unwrap_or_default()
                .to_string_lossy();

            let cpu_maxfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_max_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);
            let cpu_minfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_min_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);

            let new_max_target = cpu_maxfreq * limiter / 100;
            let avail_file = format!("{}/scaling_available_frequencies", p_str);
            let mut new_maxfreq = setfreqs(&avail_file, new_max_target);

            if curprofile == "3" {
                if let Some(mid) = which_midfreq(&avail_file) {
                    new_maxfreq = new_maxfreq.min(mid);
                }
            }

            if lock_max {
                write_lock(&new_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            } else {
                write_unlock(&new_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            }
            write_unlock(&cpu_minfreq.to_string(), &format!("{}/scaling_min_freq", p_str));

            log_debug(comp::SETTINGS_CPU, &format!("set policy={} maxfreq={} minfreq={}", policy_name, new_maxfreq, cpu_minfreq));
        }
    }

    if let Ok(sc_paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*/scaling_min_freq") {
        for sp in sc_paths.flatten() {
            chmod(sp.to_str().unwrap(), 0o644);
        }
    }
    if let Ok(sc_paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*/scaling_max_freq") {
        let mode = if lock_max { 0o444 } else { 0o644 };
        for sp in sc_paths.flatten() {
            chmod(sp.to_str().unwrap(), mode);
        }
    }
}

pub(crate) fn setgamefreqppm() {
    if !Path::new("/proc/ppm").exists() {
        return;
    }

    let litemode = get_litemode();
    let mut cluster = 0;

    if let Ok(paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*") {
        for path in paths.flatten() {
            let p_str = path.to_str().unwrap();
            let policy_name = path.file_name().unwrap_or_default().to_string_lossy();

            let cpu_maxfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_max_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);
            let avail_file = format!("{}/scaling_available_frequencies", p_str);

            // Encore: lite mode => max stays at max, min goes to mid freq
            let cpu_minfreq = if litemode {
                which_midfreq(&avail_file).unwrap_or(cpu_maxfreq)
            } else {
                cpu_maxfreq
            };

            let max_cmd = format!("{} {}", cluster, cpu_maxfreq);
            let min_cmd = format!("{} {}", cluster, cpu_minfreq);

            write_lock(&max_cmd, "/proc/ppm/policy/hard_userlimit_max_cpu_freq");
            write_lock(&min_cmd, "/proc/ppm/policy/hard_userlimit_min_cpu_freq");
            write_lock(&max_cmd, "/proc/ppm/policy/userlimit_max_cpu_freq");
            write_lock(&min_cmd, "/proc/ppm/policy/userlimit_min_cpu_freq");
            write_lock(&cpu_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            write_lock(&cpu_minfreq.to_string(), &format!("{}/scaling_min_freq", p_str));

            log_debug(comp::SETTINGS_CPU, &format!("set policy={} maxfreq={} minfreq={}", policy_name, cpu_maxfreq, cpu_minfreq));
            cluster += 1;
        }
    }
}

pub(crate) fn setgamefreq() {
    let litemode = get_litemode();

    if let Ok(paths) = glob::glob("/sys/devices/system/cpu/*/cpufreq") {
        for path in paths.flatten() {
            let p_str = path.to_str().unwrap();
            let policy_name = path.parent()
                .and_then(|p: &Path| p.file_name())
                .unwrap_or_default()
                .to_string_lossy();

            let cpu_maxfreq: u64 = fs::read_to_string(format!("{}/cpuinfo_max_freq", p_str))
                .unwrap_or_default().trim().parse().unwrap_or(0);
            let avail_file = format!("{}/scaling_available_frequencies", p_str);

            let cpu_minfreq = if litemode {
                which_midfreq(&avail_file).unwrap_or(cpu_maxfreq)
            } else {
                cpu_maxfreq
            };

            write_lock(&cpu_maxfreq.to_string(), &format!("{}/scaling_max_freq", p_str));
            write_lock(&cpu_minfreq.to_string(), &format!("{}/scaling_min_freq", p_str));

            log_debug(comp::SETTINGS_CPU, &format!("set policy={} maxfreq={} minfreq={}", policy_name, cpu_maxfreq, cpu_minfreq));
        }
    }

    if let Ok(sc_paths) = glob::glob("/sys/devices/system/cpu/cpufreq/policy*/scaling_*_freq") {
        for sp in sc_paths.flatten() {
            chmod(sp.to_str().unwrap(), 0o444);
        }
    }
}