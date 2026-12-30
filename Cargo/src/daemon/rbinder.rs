// ---------------- unified rsbinder transport ----------------
//
// Single pure-Rust binder transport for the whole daemon (replacing the
// previous dual libbinder_ndk + rsbinder setup). One binder fd, one
// threadpool, zero `dlsym` FFI.

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};
use std::thread;
use std::time::Duration;

use rsbinder::{hub, Parcel, ProcessState, SIBinder, TransactionCode};

use crate::common::log::{comp, debug, error, info, warn};

static INIT_DONE: OnceLock<bool> = OnceLock::new();
static SERVICES: Mutex<Option<HashMap<String, SIBinder>>> = Mutex::new(None);

/// Initialize the binder process state and start the thread pool once.
/// Always prefers `/dev/binder` (matching AOSP libbinder).
pub(crate) fn init() -> bool {
    *INIT_DONE.get_or_init(|| {
        if ProcessState::is_initialized() {
            return true;
        }
        let res = if std::path::Path::new("/dev/binder").exists() {
            ProcessState::init("/dev/binder", rsbinder::DEFAULT_MAX_BINDER_THREADS)
        } else {
            ProcessState::init_default()
        };
        match res {
            Ok(_) => {
                ProcessState::start_thread_pool();
                info!(comp::DAEMON, "rsbinder transport initialized");
                true
            }
            Err(e) => {
                error!(comp::DAEMON, "rsbinder init failed: {e}");
                false
            }
        }
    })
}

pub(crate) fn join_thread_pool() {
    let _ = ProcessState::join_thread_pool();
}

fn cache() -> &'static Mutex<Option<HashMap<String, SIBinder>>> {
    &SERVICES
}

/// Look up a framework service by name, retrying `tries` times (100ms apart).
pub(crate) fn service_try(name: &str, tries: u32) -> Option<SIBinder> {
    if !init() {
        return None;
    }
    {
        let guard = cache().lock().unwrap_or_else(|e| e.into_inner());
        if let Some(map) = guard.as_ref() {
            if let Some(binder) = map.get(name) {
                return Some(binder.clone());
            }
        }
    }
    for attempt in 1..=tries.max(1) {
        if let Some(binder) = hub::check_service(name) {
            let mut guard = cache().lock().unwrap_or_else(|e| e.into_inner());
            guard
                .get_or_insert_with(HashMap::new)
                .insert(name.to_string(), binder.clone());
            if attempt > 1 {
                info!(comp::DAEMON, "service {name} acquired (attempt {attempt})");
            }
            return Some(binder);
        }
        if attempt == 1 && tries > 1 {
            debug!(comp::DAEMON, "service {name} not available yet, waiting...");
        }
        if attempt < tries {
            thread::sleep(Duration::from_millis(100));
        }
    }
    debug!(comp::DAEMON, "service {name} unavailable after {} ms", tries * 100);
    None
}

pub(crate) fn service(name: &str) -> Option<SIBinder> {
    service_try(name, 50)
}

fn evict(name: &str) {
    if let Ok(mut guard) = cache().lock() {
        if let Some(map) = guard.as_mut() {
            map.remove(name);
        }
    }
}

/// Two-way transaction with the interface token written. Strips the reply
/// exception header (`0 == EX_NONE`) and returns `None` on error/exception.
pub(crate) fn transact(
    service_name: &str,
    binder: &SIBinder,
    code: TransactionCode,
    fill: impl FnOnce(&mut Parcel),
) -> Option<Parcel> {
    let proxy = binder.as_proxy()?;
    let mut data = proxy.prepare_transact(true).ok()?;
    fill(&mut data);
    match proxy.submit_transact(code, &data, 0) {
        Ok(Some(mut reply)) => match reply.read_i32() {
            Ok(0) => Some(reply),
            Ok(ex) => {
                debug!(comp::DAEMON, "transact {service_name} code={code} exception={ex}");
                None
            }
            Err(_) => Some(reply),
        },
        Ok(None) => None,
        Err(e) => {
            debug!(comp::DAEMON, "transact {service_name} code={code} failed: {e}");
            evict(service_name);
            None
        }
    }
}

/// Reassemble a reply parcel's remaining payload word by word (10 MiB cap).
pub(crate) fn parcel_words(reply: &mut Parcel) -> Option<Vec<u8>> {
    const MAX_BYTES: usize = 10 * 1024 * 1024;
    let mut out = Vec::new();
    loop {
        match reply.read_i32() {
            Ok(v) => {
                if out.len() + 4 > MAX_BYTES {
                    return None;
                }
                out.extend_from_slice(&v.to_le_bytes());
            }
            Err(_) => break,
        }
    }
    (!out.is_empty()).then_some(out)
}

pub(crate) fn call_i32(service_name: &str, binder: &SIBinder, code: TransactionCode) -> Option<i32> {
    let mut reply = transact(service_name, binder, code, |_| {})?;
    reply.read_i32().ok()
}

/// Dump a service by name (the `dumpsys <service> [args]` equivalent) without
/// forking a shell/process.
pub(crate) fn dump_service(name: &str, args: &[&str]) -> Option<String> {
    let binder = service_try(name, 10)?;
    let proxy = binder.as_proxy()?;

    let tmp_path = format!("{}/.azenith_dump_{}.txt", crate::common::paths::API_DIR, std::process::id());
    let file = match std::fs::File::create(&tmp_path) {
        Ok(f) => f,
        Err(e) => {
            warn!(comp::DAEMON, "dump_service {name}: create temp file failed: {e}");
            return None;
        }
    };
    let arg_strings: Vec<String> = args.iter().map(|a| a.to_string()).collect();
    if let Err(e) = proxy.dump(file, &arg_strings) {
        debug!(comp::DAEMON, "dump_service {name} failed: {e}");
        evict(name);
        let _ = std::fs::remove_file(&tmp_path);
        return None;
    }
    let text = std::fs::read_to_string(&tmp_path).ok();
    let _ = std::fs::remove_file(&tmp_path);
    text
}
