# AZenith Properties List

> **Renamed:** the old `persist.azenith.*` / `persist.azenithconf.*` properties are now
> `persist.sys.azenithIntg.*` and `persist.sys.azenithConfIntg.*`. If you are updating from an
> older build, migrate your `/vendor/build.prop` values and your property contexts, or nothing
> will be read.
>
> Don't forget the [sepolicy](sepolicyguide.md): both prefixes have to be covered, and since
> `persist.sys.` is owned by the platform (`system_prop`), the old vendor property-context
> trick no longer applies.
>
> These properties is optional to add, you can add some of it and fill it with your desired values or just leave it default "except for persist.sys.azenithIntg.state"

---

## Master switch & general

| Property | Values | Description |
| --- | --- | --- |
| `persist.sys.azenithIntg.state` | `1` = enabled, `0` = disabled | Master switch. Set it in `/vendor/build.prop` so `init.azenith.rc` starts the daemon on boot. The daemon also writes `0` to it while restarting the service. |
| `persist.sys.azenithIntg.disabletweak` | `1` = disabled, `0` = enabled | Runtime tweak kill-switch (also controlled via `IAZenithService.setDisabled`). When `1`, profiles are still decided and recorded in `current_profile`, but sysfs/governor writes are skipped. |
| `persist.sys.azenithIntg.debugmode` | `true` / `false` | Verbose (DEBUG) logging to logcat, tag `AZenith`. Restart the service after changing it. |


---

## CPU governor

| Property | Applies to |
| --- | --- |
| `persist.sys.azenithIntg.custom_default_cpu_gov` | balanced — explicit override, wins over the saved governor |
| `persist.sys.azenithIntg.custom_powersave_cpu_gov` | eco — explicit override for the powersave governor |
| `persist.sys.azenithIntg.custom_performance_cpu_gov` | performance — explicit override for the performance governor |

Resolution per profile:

- **startup (`initialize`)** — reads `cpu0/cpufreq/scaling_governor`. If it is neither `performance` nor `powersave`, it is saved as the boot baseline (`API/saved_governor`). If the kernel booted on `performance`/`powersave`, the daemon picks the first non-performance fallback from `scaling_available_governors` (`scx`, `schedhorizon`, `walt`, `sched_pixel`, `sugov_ext`, `uag`, `schedplus`, `energy_step`, `ondemand`, `schedutil`, `interactive`, `conservative`, `powersave`) and saves it as the baseline.
- **performance / eco** — re-reads `cpu0` first: if the current governor is neither `performance` nor `powersave`, the saved baseline is updated (preserving manual changes made in balanced mode); if it is already `performance`/`powersave` (e.g. `performance <-> eco`), the existing baseline is kept. Then applies `custom_performance_cpu_gov` / `custom_powersave_cpu_gov` if set, otherwise `performance` (or baseline in Lite Mode) / `powersave`.
- **balanced** — if `custom_default_cpu_gov` is set it is applied; otherwise the saved baseline is restored (falling back via `scaling_available_governors` if missing), leaving `scaling_governor` unlocked (`0644`).

The saved governor is stored in `API/saved_governor` tagged with the kernel boot ID, so a value left over from a previous boot is ignored while a service restart within the same boot keeps the saved baseline.

There is no auto-detected `default_cpu_gov` property any more — the governor the daemon finds is kept
in its own state, not written to a property. Any `persist.azenith.default_cpu_gov` left over from an
older build is ignored and can be removed.

The I/O scheduler and the Mali GPU governor used to be handled the same way. Both are gone: the
daemon no longer writes to `/sys/block/*/queue/scheduler` or to any `devfreq/*.mali/governor`, so
the block scheduler keeps whatever the kernel selected and the GPU keeps its own governor. The old
`*_IO` and `*_maligpu_gov` properties are dead, and `utilityconf setsIO` / `setsMaliGov` are no
longer accepted commands.

---

## Toggles

`1` = ON, `0` = OFF. An empty value is treated as `0`.

| Property | Description |
| --- | --- |
| `persist.sys.azenithConfIntg.litemode` | Lite mode (CPU limiting path). |
| `persist.sys.azenithConfIntg.clearbg` | Clear background apps in the performance profile. |
| `persist.sys.azenithConfIntg.freqoffset` | Frequency ceiling in percent, `10`–`100`. `100` or `Disabled` = no limit. |
| `persist.sys.azenithConfIntg.fstrim` | Whether the module requests the periodic `fstrim` run. |
| `persist.sys.azenithConfIntg.logd` | Stop the logger services (`logd` and friends) while gaming. |
| `persist.sys.azenithConfIntg.walttunes` | WALT load-tracking tuning. |
| `persist.sys.azenithConfIntg.SFL` | SurfaceFlinger tuning. |
| `persist.sys.azenithConfIntg.malisched` | Mali scheduler tweaks. |
| `persist.sys.azenithConfIntg.fpsged` | FPSGO / GED tuning (MediaTek). |
| `persist.sys.azenithConfIntg.schedtunes` | Scheduler tuning bundle. |
| `persist.sys.azenithConfIntg.justintime` | JIT tweaks. |
| `persist.sys.azenithConfIntg.disabletrace` | Disable kernel tracing nodes. |
| `persist.sys.azenithConfIntg.usefpsgo` | `0` turns FPSGO off in the performance profile (MediaTek). |
| `persist.sys.azenithConfIntg.renderer` | HWUI/renderer backend, see below. |
| `persist.sys.azenithConfIntg.schemeconfig` | Display colour preset, see below. |

### `persist.sys.azenithConfIntg.renderer`

`default` or empty resets everything (`debug.hwui.renderer`, `debug.renderengine.backend`, `debug.hwui.render_thread`, `debug.skia.threaded_mode`, `ro.hwui.use_vulkan`).

| Value | `debug.hwui.renderer` | `debug.renderengine.backend` (Android 12+ / 10–11) | `ro.hwui.use_vulkan` |
| --- | --- | --- | --- |
| `skiavk` *(alias: `vulkan`)* | `skiavk` | `skiavk` / `vulkan` | `true` |
| `skiavkthreaded` | `skiavk` | `skiavkthreaded` / `vulkan` | `true` |
| `skiagl` *(aliases: `gles`, `opengl`, `openglthreaded`)* | `skiagl` | `skiagl` / `gles` | `false` |
| `skiaglthreaded` | `skiagl` | `skiaglthreaded` / `gles` | `false` |

Any other value falls back to a substring check (`vk`/`vulkan` → `skiavk`, `gl`/`gles` → `skiagl`).

### `persist.sys.azenithConfIntg.schemeconfig`

Display colour scheme, read once during `initialize`. It accepts a preset **name** only:

| Value | Effect |
| --- | --- |
| *(unset or empty)* | Neutral — nothing is applied. |
| `default`, `vivid`, `warm`, `cool`, `amoled` | Expanded to the preset's `R G B S` and applied. Matched case-insensitively. |
| Anything else | **Nothing is applied.** Raw slider numbers, `custom` and typos all fall here. |


| Preset | R | G | B | S |
| --- | --- | --- | --- | --- |
| `default` | 1000 | 1000 | 1000 | 1000 |
| `vivid` | 1000 | 1000 | 1000 | 1250 |
| `warm` | 1050 | 1000 | 950 | 1100 |
| `cool` | 950 | 950 | 1050 | 1000 |
| `amoled` | 1020 | 1020 | 1020 | 1150 |

The list mirrors `ColorPreset` in the AZenith app; a preset added there also has to be added to the
daemon (`Cargo/src/cmd/settings/utils/scheme.rs`) or it resolves to nothing.

---

## Info properties (not set by the Rust daemon)

For the current profile the Rust daemon writes a file, under `BASE_DIR`
(`API/current_profile` by default — see [`Config.toml`](Config.toml)).

---

## First-boot game list

There is no property for this; it is a file and a marker, both inside `GAMELIST_DIR`
(`gamelist/` by default — see [`Config.toml`](Config.toml)).

| Path | Written by | Meaning |
| --- | --- | --- |
| `gamelist/gamelistloaded` | the daemon | The installed games have been scanned; no further first-boot scan will run. |
| `gamelist/gamelist.txt` | the daemon (first boot), or you | One package name per line. |

On boot `main()` checks for the marker. If it is missing, the daemon queries
`dumpsys package packages` for installed applications categorised as games
(`category=0` / `appCategory=0` / `IS_GAME`), writes **only those packages** to
`gamelist.txt`, and only then writes the marker — so a scan that failed is
retried on the next boot instead of being lost.

The marker is versioned (`games-v1 <count>`). After upgrading from a build that
stored every installed package, the old marker is detected once and the existing
list is intersected with the installed games, so entries that were manually added
and are still games survive. With a current marker the daemon only reads
`gamelist.txt`; the list is not touched again until you edit it or delete the
marker.

Delete `gamelist/gamelistloaded` and reboot to rebuild the list from scratch (this
throws away whatever you had in `gamelist.txt`). To add or remove single games,
edit `gamelist.txt` directly — the daemon watches it and reloads on change.

`zx.azenith` (and anything under it) is never added by the scan; the daemon and
its app are filtered out by name. Once the versioned marker exists, the list you
write by hand is never filtered.

---
