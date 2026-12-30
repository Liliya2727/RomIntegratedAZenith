//! The service binary itself: the binder daemon that keeps the active profile
//! in sync with the foreground app.
//!
//! Module layout follows `encore/jni/` in AZenith:
//!
//! | Module | Was |
//! |---|---|
//! | `rbinder` | unified pure-Rust rsbinder transport (single fd & threadpool) |
//! | `dex` | native VDEX/DEX/CDEX/v041 transaction-code parser |
//! | `codes` | transaction-code cache & resolver |
//! | `observer` | `IProcessObserver` via rsbinder |
//! | `focused` | `getFocusedRootTaskInfo` focus recovery poll |
//! | `applist` | `GameRegistry` / `InotifyWatcher` — `gamelist.txt` |
//! | `apps` | installed-package scan for the first-boot `gamelist.txt` |
//! | `status` | screen, saver, zen, battery & direct binder refresh rate |
//! | `state` | `state.toml`, the state store |
//! | `profiler` | `profile/*.c` — profile switching |
//!
//! The profiler engine and the other companion tools live in [`crate::cmd`] as
//! modules of this same binary; the daemon calls them directly instead of
//! spawning helper processes. Shared plumbing lives in [`crate::common`].

pub(crate) mod applist;
pub(crate) mod api;
pub(crate) mod apps;
pub(crate) mod codes;
pub(crate) mod dex;
pub(crate) mod focused;
pub(crate) mod observer;
pub(crate) mod perapp;
pub(crate) mod procs;
pub(crate) mod profiler;
pub(crate) mod rbinder;
pub(crate) mod screenrec;
pub(crate) mod state;
pub(crate) mod status;
pub(crate) mod tools;
pub(crate) mod touchrec;
