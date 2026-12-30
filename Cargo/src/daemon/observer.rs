// ---------------- AMS observer (IProcessObserver) + uid -> package (pure rsbinder) ----------------
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{Arc, LazyLock, Mutex, OnceLock};
use std::thread;
use std::time::Duration;

use crate::common::log::{comp, debug, error, info, warn};
use crate::daemon::codes::codes;
use crate::daemon::rbinder;
use crate::daemon::state;

const FIRST_CALL: u32 = 1; // onProcessStarted fallback
const MAX_UID_CACHE: usize = 512;

pub(crate) enum Event {
    Foreground { pid: i32, uid: i32 },
    Started { pid: i32, uid: i32, pkg: String },
    Died { pid: i32 },
}

static TX: OnceLock<Sender<Event>> = OnceLock::new();

fn send(ev: Event) {
    if let Some(tx) = TX.get() {
        let _ = tx.send(ev);
    }
}

pub(crate) fn start() {
    let (tx, rx) = mpsc::channel::<Event>();
    if TX.set(tx).is_err() {
        return;
    }
    thread::spawn(move || {
        while let Ok(ev) = rx.recv() {
            match ev {
                Event::Foreground { pid, uid } => {
                    if !state::is_app(uid) {
                        continue;
                    }
                    let pkg = state::pkg_of_pid(pid)
                        .or_else(|| crate::daemon::procs::pkg_of(pid))
                        .or_else(|| pkg_of_uid(uid));
                    match pkg {
                        Some(pkg) => state::set_focused(&pkg, pid, uid, "foreground"),
                        None => debug!(comp::OBSERVER, "foreground: pid={pid} uid={uid}: package name not found"),
                    }
                }
                Event::Started { pid, uid, pkg } => {
                    if !state::is_app(uid) {
                        continue;
                    }
                    let pkg = if pkg.is_empty() {
                        match pkg_of_uid(uid) {
                            Some(p) => p,
                            None => continue,
                        }
                    } else {
                        pkg
                    };
                    debug!(comp::OBSERVER, "process started: pid={pid} uid={uid} pkg={pkg}");
                    state::add_proc(pid, &pkg, uid);
                }
                Event::Died { pid } => {
                    debug!(comp::OBSERVER, "onProcessDied: pid={pid}");
                    state::remove_proc(pid, "process died");
                }
            }
        }
        info!(comp::OBSERVER, "event worker stopped");
    });
}

// ---------------- uid -> package via IPackageManager.getNameForUid ----------------
static UID_CACHE: LazyLock<Mutex<HashMap<i32, String>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));

fn pkg_of_uid(uid: i32) -> Option<String> {
    if let Some(p) = UID_CACHE.lock().unwrap_or_else(|e| e.into_inner()).get(&uid) {
        return Some(p.clone());
    }
    let pm = rbinder::service("package")?;
    let mut reply = rbinder::transact("package", &pm, codes().pm_name, |p| {
        let _ = p.write_i32(uid);
    })?;
    let name: String = reply.read().ok()?;
    if name.is_empty() {
        return None;
    }
    let mut cache = UID_CACHE.lock().unwrap_or_else(|e| e.into_inner());
    if cache.len() >= MAX_UID_CACHE {
        cache.clear();
    }
    cache.insert(uid, name.clone());
    Some(name)
}

// ---------------- callbacks from AMS (oneway, must be fast) ----------------
struct ProcessObserverStub;

impl rsbinder::Remotable for ProcessObserverStub {
    fn descriptor() -> &'static str {
        "android.app.IProcessObserver"
    }

    fn on_transact(
        &self,
        code: rsbinder::TransactionCode,
        reader: &mut rsbinder::Parcel,
        _reply: &mut rsbinder::Parcel,
    ) -> rsbinder::Result<()> {
        let c = codes();
        if code == c.fg_act {
            let pid = reader.read_i32().unwrap_or(-1);
            let uid = reader.read_i32().unwrap_or(-1);
            let fg = reader.read_bool().unwrap_or(false);
            if fg {
                send(Event::Foreground { pid, uid });
            }
            return Ok(());
        }
        if code == c.proc_started || code == FIRST_CALL {
            // Android 14+ IProcessObserver.onProcessStarted:
            //   (int pid, int processUid, int packageUid, String packageName, String processName)
            let pid = reader.read_i32().unwrap_or(-1);
            let process_uid = reader.read_i32().unwrap_or(-1);
            let package_uid = reader.read_i32().unwrap_or(-1);
            let _pkg_name: String = reader.read().unwrap_or_default();
            let proc_name: String = reader.read().unwrap_or_default();
            let pkg = crate::daemon::procs::base_pkg(&proc_name).unwrap_or_default();
            let uid = if process_uid > 0 { process_uid } else { package_uid };
            if !pkg.is_empty() || state::is_app(uid) {
                send(Event::Started { pid, uid, pkg });
            }
            return Ok(());
        }
        if code == c.died {
            let pid = reader.read_i32().unwrap_or(-1);
            let _uid = reader.read_i32().unwrap_or(-1);
            send(Event::Died { pid });
            return Ok(());
        }
        if code == c.fg_svc {
            return Ok(());
        }
        warn!(comp::OBSERVER, "unknown transaction from observer: code={code}");
        Err(rsbinder::StatusCode::UnknownTransaction)
    }

    fn on_dump(&self, _writer: &mut dyn std::io::Write, _args: &[String]) -> rsbinder::Result<()> {
        Ok(())
    }
}

static REGISTERED_OBSERVER: Mutex<Option<rsbinder::SIBinder>> = Mutex::new(None);
static RECONNECTING: AtomicBool = AtomicBool::new(false);
static AM_DEATH_RECIPIENT: OnceLock<Arc<AmDeathRecipient>> = OnceLock::new();

pub(crate) fn register(am: &rsbinder::SIBinder) -> bool {
    let binder = rsbinder::Binder::new(ProcessObserverStub);
    let sibinder = rsbinder::Interface::as_binder(&binder);
    let ok = rbinder::transact("activity", am, codes().reg, |p| {
        let _ = p.write(&sibinder);
    })
    .is_some();
    if ok {
        if let Ok(mut slot) = REGISTERED_OBSERVER.lock() {
            *slot = Some(sibinder);
        }
    }
    ok
}

struct AmDeathRecipient;

impl rsbinder::DeathRecipient for AmDeathRecipient {
    fn binder_died(&self, _who: &rsbinder::WIBinder) {
        if RECONNECTING.swap(true, Ordering::SeqCst) {
            return;
        }
        error!(comp::OBSERVER, "ActivityManager died (system_server restart), scheduling reconnect");
        thread::spawn(|| {
            let mut reconnected = false;
            for _ in 0..60 {
                thread::sleep(Duration::from_secs(1));
                if let Some(am_binder) = rbinder::service_try("activity", 1) {
                    if let Some(recipient) = AM_DEATH_RECIPIENT.get() {
                        match am_binder.link_to_death_arc(recipient) {
                            Ok(()) => debug!(comp::OBSERVER, "linkToDeath re-registered on ActivityManager"),
                            Err(e) => warn!(comp::OBSERVER, "linkToDeath re-register failed: {e}"),
                        }
                    }
                    if register(&am_binder) {
                        info!(comp::OBSERVER, "reconnected to ActivityManager after system_server restart");
                    } else {
                        warn!(comp::OBSERVER, "reconnected to ActivityManager, but registerProcessObserver failed");
                    }
                    reconnected = true;
                    break;
                }
            }
            if !reconnected {
                error!(comp::OBSERVER, "ActivityManager did not return within 60s, exiting for init restart");
                std::process::exit(1);
            }
            RECONNECTING.store(false, Ordering::SeqCst);
        });
    }
}

pub(crate) fn link_am_death(am: &rsbinder::SIBinder) {
    let recipient = Arc::new(AmDeathRecipient);
    if AM_DEATH_RECIPIENT.set(recipient.clone()).is_err() {
        return;
    }
    match am.link_to_death_arc(&recipient) {
        Ok(()) => debug!(comp::OBSERVER, "linkToDeath registered on ActivityManager"),
        Err(e) => warn!(comp::OBSERVER, "linkToDeath failed: {e}"),
    }
}
