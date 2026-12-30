//! `initialize` — boot phase, runs once. Deliberately outside the profile taxonomy.

use crate::common::log::comp;
use crate::cmd::settings::utils::*;
use std::fs;
use std::process::Command;

/// Try a direct rsbinder transaction to SurfaceFlinger (`1015` color matrix,
/// `1022` saturation), returning `true` on success so callers can fall back to
/// `service call` when binder isn't ready yet.
fn sf_binder_transact(code: u32, fill: impl FnOnce(&mut rsbinder::Parcel)) -> bool {
    if !rsbinder::ProcessState::is_initialized() {
        let init = if std::path::Path::new("/dev/binder").exists() {
            rsbinder::ProcessState::init("/dev/binder", rsbinder::DEFAULT_MAX_BINDER_THREADS)
        } else {
            rsbinder::ProcessState::init_default()
        };
        if init.is_err() {
            return false;
        }
    }
    let Some(binder) = rsbinder::hub::check_service("SurfaceFlinger") else {
        return false;
    };
    let Some(proxy) = binder.as_proxy() else {
        return false;
    };
    let Ok(mut data) = proxy.prepare_transact(true) else {
        return false;
    };
    fill(&mut data);
    matches!(proxy.submit_transact(code, &data, 0), Ok(Some(_)))
}

pub fn initialize() {
    // Initial kernel panics & sync
    for param in &["panic", "panic_on_warn", "panic_on_oops", "softlockup_panic"] {
        write_lock("0", &format!("/proc/sys/kernel/{}", param));
    }
    unsafe { libc::sync() };

    // Display / SurfaceFlinger config. `None` means the property carries a scheme
    // the daemon cannot resolve (e.g. a custom one) and must be left alone.
    if let Some([r, g, b, s]) = schemeconfig() {
        if [r, g, b, s] == SCHEME_DEFAULT {
            log_info(comp::SETTINGS_PROFILE, "schemeconfig neutral, leaving display untouched");
        } else {
            let r = r as f32 / 1000.0;
            let g = g as f32 / 1000.0;
            let b = b as f32 / 1000.0;
            let s = s as f32 / 1000.0;

            let matrix = [
                r, 0.0, 0.0, 0.0,
                0.0, g, 0.0, 0.0,
                0.0, 0.0, b, 0.0,
                0.0, 0.0, 0.0, 1.0,
            ];
            let done_matrix = sf_binder_transact(1015, |p| {
                let _ = p.write(&1i32);
                for v in matrix {
                    let _ = p.write(&v);
                }
            });
            if !done_matrix {
                let _ = Command::new("service").args([
                    "call", "SurfaceFlinger", "1015", "i32", "1",
                    "f", &r.to_string(), "f", "0", "f", "0", "f", "0",
                    "f", "0", "f", &g.to_string(), "f", "0", "f", "0",
                    "f", "0", "f", "0", "f", &b.to_string(), "f", "0",
                    "f", "0", "f", "0", "f", "0", "f", "1",
                ]).status();
            }

            let done_sat = sf_binder_transact(1022, |p| {
                let _ = p.write(&s);
            });
            if !done_sat {
                let _ = Command::new("service").args([
                    "call", "SurfaceFlinger", "1022", "f", &s.to_string(),
                ]).status();
            }

            log_info(comp::SETTINGS_PROFILE, &format!("color scheme applied rgb={r} {g} {b} sat={s}"));
        }
    }

    // Initialize CPU governor & renderer. The governor goes through the same
    // resolve/apply path as the balanced profile: `custom_default_cpu_gov` if the
    // user set one, otherwise the kernel baseline is adopted as-is (nothing is
    // saved yet at this point).
    apply_balanced_governor();
    init_renderer();

    // I/O Tweaks
    if let Ok(paths) = glob::glob("/sys/block/*") {
        for path in paths.flatten() {
            if let Some(p_str) = path.to_str() {
                write_lock("0", &format!("{}/queue/iostats", p_str));
                write_lock("0", &format!("{}/queue/add_random", p_str));
            }
        }
    }

    // Networking tweaks
    let tcp_avail = fs::read_to_string("/proc/sys/net/ipv4/tcp_available_congestion_control").unwrap_or_default();
    let algos = ["bbr3", "bbr2", "bbrplus", "bbr", "westwood", "cubic"];
    for algo in algos.iter() {
        if tcp_avail.contains(algo) {
            write_lock(algo, "/proc/sys/net/ipv4/tcp_congestion_control");
            break;
        }
    }

    write_lock("1", "/proc/sys/net/ipv4/tcp_low_latency");
    write_lock("1", "/proc/sys/net/ipv4/tcp_ecn");
    write_lock("3", "/proc/sys/net/ipv4/tcp_fastopen");
    write_lock("1", "/proc/sys/net/ipv4/tcp_sack");
    write_lock("0", "/proc/sys/net/ipv4/tcp_timestamps");

    // General Kernel & Scheduler Tweaks
    write_unlock("3", "/proc/sys/kernel/perf_cpu_time_max_percent");
    write_unlock("0", "/proc/sys/kernel/sched_schedstats");
    write_unlock("0", "/proc/sys/kernel/task_cpustats_enable");
    write_unlock("0", "/proc/sys/kernel/sched_autogroup_enabled");
    write_unlock("1", "/proc/sys/kernel/sched_child_runs_first");
    write_unlock("32", "/proc/sys/kernel/sched_nr_migrate");
    write_unlock("500000", "/proc/sys/kernel/sched_migration_cost_ns");
    write_unlock("1000000", "/proc/sys/kernel/sched_min_granularity_ns");
    write_unlock("1500000", "/proc/sys/kernel/sched_wakeup_granularity_ns");

    // VM Tweaks
    write_lock("0", "/proc/sys/vm/page-cluster");
    write_lock("15", "/proc/sys/vm/stat_interval");
    write_lock("0", "/proc/sys/vm/compaction_proactiveness");

    // Vendor Module Tweaks
    write_lock("0", "/sys/module/mmc_core/parameters/use_spi_crc");

    // Libraries Max Perf Reporting
    let libs = "libunity.so, libil2cpp.so, libmain.so, libUE4.so, libgodot_android.so, libgdx.so, libgdx-box2d.so, libminecraftpe.so, libLive2DCubismCore.so, libyuzu-android.so, libryujinx.so, libcitra-android.so, libhdr_pro_engine.so, libandroidx.graphics.path.so, libeffect.so";
    write_lock(libs, "/proc/sys/kernel/sched_lib_name");
    write_lock("255", "/proc/sys/kernel/sched_lib_mask_force");

    // Both used to be separate binaries on PATH. They are plain modules now,
    // so the daemon calls them in-process instead of re-exec'ing itself.
    crate::cmd::utility::trim();
    crate::cmd::prefs::apply();

    // Final Sync & Logs
    unsafe { libc::sync() };
    log_debug(comp::SETTINGS_PROFILE, "init phase complete");
    log_info(comp::SETTINGS_PROFILE, "initialization complete");
}
