package com.android.azenithspace.ui.util

import android.content.Context
import android.content.SharedPreferences
import com.android.azenithspace.AZenithSpaceApp
import com.android.azenithspace.ipc.RomAZenithClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AZenithConfig(
    val version: Int = 1,

    @SerialName("soc_type") val socType: Int? = null,
    @SerialName("debug_mode") val debugMode: Boolean = false,
    @SerialName("disable_tweak") val disableTweak: Boolean = false,

    @SerialName("auto_mode") val autoMode: Boolean = true,
    @SerialName("drop_foreground") val dropForeground: Boolean = false,
    @SerialName("profile_notifications") val profileNotifications: Boolean = true,
    @SerialName("show_toast") val showToast: Boolean = false,
    @SerialName("force_sidepanel") val forceSidepanel: Boolean = false,

    @SerialName("cpu_limit") val cpuLimit: Boolean = false,
    @SerialName("freq_offset") val freqOffset: String = "Disabled",

    @SerialName("default_cpu_gov") val defaultCpuGov: String = "",
    @SerialName("custom_default_cpu_gov") val customDefaultCpuGov: String = "",
    @SerialName("custom_powersave_cpu_gov") val customPowersaveCpuGov: String = "",
    @SerialName("custom_performance_cpu_gov") val customPerformanceCpuGov: String = "",

    @SerialName("default_io") val defaultIo: String = "",
    @SerialName("custom_default_io") val customDefaultIo: String = "",
    @SerialName("custom_powersave_io") val customPowersaveIo: String = "",
    @SerialName("custom_performance_io") val customPerformanceIo: String = "",

    @SerialName("default_mali_gov") val defaultMaliGov: String = "",
    @SerialName("custom_default_mali_gov") val customDefaultMaliGov: String = "",
    @SerialName("custom_powersave_mali_gov") val customPowersaveMaliGov: String = "",
    @SerialName("custom_performance_mali_gov") val customPerformanceMaliGov: String = "",

    val renderer: String = "default",
    @SerialName("scheme_config") val schemeConfig: String = "1000 1000 1000 1000",
    val sfl: Boolean = false,
    @SerialName("mali_sched") val maliSched: Boolean = false,

    @SerialName("app_preload") val appPreload: Boolean = false,
    @SerialName("preload_budget") val preloadBudget: String = "500M",
    @SerialName("clear_bg") val clearBg: Boolean = false,
    @SerialName("app_priority") val appPriority: Boolean = true,
    val dnd: Boolean = false,
    val fstrim: Boolean = false,
    val thermalcore: Boolean = false,

    val schedtunes: Boolean = false,
    val walttunes: Boolean = false,
    val justintime: Boolean = false,
    @SerialName("disable_trace") val disableTrace: Boolean = false,
    @SerialName("kill_logd") val killLogd: Boolean = false,
    @SerialName("disable_thermal") val disableThermal: Boolean = false,
    @SerialName("use_fpsgo") val useFpsgo: Boolean = false,
    val fpsged: Boolean = false,

    @SerialName("standby_chg") val standbyChg: Boolean = false,
    @SerialName("standby_path") val standbyPath: String = "NEED_SETUP"
)

/**
 * ROM-integrated configuration bridge.
 *
 * Daemon settings live on `persist.sys.azenithIntg.*` / `persist.sys.azenithConfIntg.*`
 * (read via `PropertyUtils.get`, written via `RomAZenithClient.setConfig` over Binder AIDL).
 * Space-only UI preferences (such as `force_sidepanel`) live in local SharedPreferences.
 */
object ConfigUtils {
    private const val LOCAL_PREFS = "azenith_space_local_config"

    @Volatile
    private var cachedConfig: AZenithConfig? = null

    private fun localPrefs(): SharedPreferences? =
        if (AZenithSpaceApp.isInitialized()) {
            AZenithSpaceApp.appContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
        } else {
            null
        }

    private fun propForKey(canonicalKey: String): String? = when (canonicalKey) {
        "debug_mode" -> "persist.sys.azenithIntg.debugmode"
        "disable_tweak" -> "persist.sys.azenithIntg.disabletweak"
        "cpu_limit" -> "persist.sys.azenithConfIntg.litemode"
        "freq_offset" -> "persist.sys.azenithConfIntg.freqoffset"
        "default_cpu_gov" -> "persist.sys.azenithIntg.default_cpu_gov"
        "custom_default_cpu_gov" -> "persist.sys.azenithIntg.custom_default_cpu_gov"
        "custom_powersave_cpu_gov" -> "persist.sys.azenithIntg.custom_powersave_cpu_gov"
        "custom_performance_cpu_gov" -> "persist.sys.azenithIntg.custom_performance_cpu_gov"
        "default_io" -> "persist.sys.azenithIntg.default_balanced_IO"
        "custom_default_io" -> "persist.sys.azenithIntg.custom_default_balanced_IO"
        "custom_powersave_io" -> "persist.sys.azenithIntg.custom_powersave_IO"
        "custom_performance_io" -> "persist.sys.azenithIntg.custom_performance_IO"
        "default_mali_gov" -> "persist.sys.azenithIntg.default_maligpu_gov"
        "custom_default_mali_gov" -> "persist.sys.azenithIntg.custom_default_maligpu_gov"
        "custom_powersave_mali_gov" -> "persist.sys.azenithIntg.custom_powersave_maligpu_gov"
        "custom_performance_mali_gov" -> "persist.sys.azenithIntg.custom_performance_maligpu_gov"
        "renderer" -> "persist.sys.azenithConfIntg.renderer"
        "scheme_config" -> "persist.sys.azenithConfIntg.schemeconfig"
        "sfl" -> "persist.sys.azenithConfIntg.SFL"
        "mali_sched" -> "persist.sys.azenithConfIntg.malisched"
        "clear_bg" -> "persist.sys.azenithConfIntg.clearbg"
        "dnd" -> "persist.sys.azenithConfIntg.dnd"
        "fstrim" -> "persist.sys.azenithConfIntg.fstrim"
        "schedtunes" -> "persist.sys.azenithConfIntg.schedtunes"
        "walttunes" -> "persist.sys.azenithConfIntg.walttunes"
        "justintime" -> "persist.sys.azenithConfIntg.justintime"
        "disable_trace" -> "persist.sys.azenithConfIntg.disabletrace"
        "kill_logd" -> "persist.sys.azenithConfIntg.logd"
        "use_fpsgo" -> "persist.sys.azenithConfIntg.usefpsgo"
        "fpsged" -> "persist.sys.azenithConfIntg.fpsged"
        "app_priority" -> "persist.sys.azenithConfIntg.iosched"
        "app_preload" -> "persist.sys.azenithConfIntg.APreload"
        "show_toast" -> "persist.sys.azenithConfIntg.showtoast"
        "profile_notifications" -> "persist.sys.azenithIntg.profilenotifications"
        "drop_foreground" -> "persist.sys.azenithIntg.dropforeground"
        else -> null
    }

    private fun readPropBool(key: String, default: Boolean = false): Boolean {
        val prop = propForKey(key)
        val raw = if (prop != null) PropertyUtils.get(prop) else localPrefs()?.getString(key, null).orEmpty()
        if (raw.isBlank()) return default
        return parseFlexibleBool(raw)
    }

    private fun readPropString(key: String, default: String = ""): String {
        val prop = propForKey(key)
        val raw = if (prop != null) PropertyUtils.get(prop) else localPrefs()?.getString(key, null).orEmpty()
        return raw.ifBlank { default }
    }

    fun load(forceRootReload: Boolean = false): AZenithConfig {
        if (!forceRootReload) {
            cachedConfig?.let { return it }
        }
        val autoMode = RomAZenithClient.isAutoMode()
        val loaded = AZenithConfig(
            debugMode = readPropBool("debug_mode", false),
            disableTweak = readPropBool("disable_tweak", false),
            autoMode = autoMode,
            dropForeground = readPropBool("drop_foreground", false),
            profileNotifications = readPropBool("profile_notifications", true),
            showToast = readPropBool("show_toast", false),
            forceSidepanel = localPrefs()?.getBoolean("force_sidepanel", false) ?: false,
            cpuLimit = readPropBool("cpu_limit", false),
            freqOffset = readPropString("freq_offset", "Disabled"),
            defaultCpuGov = readPropString("default_cpu_gov"),
            customDefaultCpuGov = readPropString("custom_default_cpu_gov"),
            customPowersaveCpuGov = readPropString("custom_powersave_cpu_gov"),
            customPerformanceCpuGov = readPropString("custom_performance_cpu_gov"),
            defaultIo = readPropString("default_io"),
            customDefaultIo = readPropString("custom_default_io"),
            customPowersaveIo = readPropString("custom_powersave_io"),
            customPerformanceIo = readPropString("custom_performance_io"),
            defaultMaliGov = readPropString("default_mali_gov"),
            customDefaultMaliGov = readPropString("custom_default_mali_gov"),
            customPowersaveMaliGov = readPropString("custom_powersave_mali_gov"),
            customPerformanceMaliGov = readPropString("custom_performance_mali_gov"),
            renderer = readPropString("renderer", "default"),
            schemeConfig = readPropString("scheme_config", "1000 1000 1000 1000"),
            sfl = readPropBool("sfl", false),
            maliSched = readPropBool("mali_sched", false),
            appPreload = readPropBool("app_preload", false),
            preloadBudget = localPrefs()?.getString("preload_budget", "500M") ?: "500M",
            clearBg = readPropBool("clear_bg", false),
            appPriority = readPropBool("app_priority", true),
            dnd = readPropBool("dnd", false),
            fstrim = readPropBool("fstrim", false),
            thermalcore = false,
            schedtunes = readPropBool("schedtunes", false),
            walttunes = readPropBool("walttunes", false),
            justintime = readPropBool("justintime", false),
            disableTrace = readPropBool("disable_trace", false),
            killLogd = readPropBool("kill_logd", false),
            disableThermal = false,
            useFpsgo = readPropBool("use_fpsgo", false),
            fpsged = readPropBool("fpsged", false),
            standbyChg = false,
            standbyPath = "UNSUPPORTED"
        )
        cachedConfig = loaded
        return loaded
    }

    fun set(key: String, value: String) {
        val canonical = mapLegacyOrNewKey(key) ?: key
        val current = load()
        cachedConfig = applyKeyToConfig(current, canonical, value)

        if (canonical == "auto_mode") {
            RomAZenithClient.setAutoMode(parseFlexibleBool(value))
            return
        }
        if (canonical == "force_sidepanel") {
            localPrefs()?.edit()?.putBoolean("force_sidepanel", parseFlexibleBool(value))?.apply()
            return
        }

        val prop = propForKey(canonical)
        if (prop != null) {
            val daemonVal = when (canonical) {
                "debug_mode", "disable_tweak", "cpu_limit", "sfl", "mali_sched",
                "clear_bg", "dnd", "fstrim", "schedtunes", "walttunes", "justintime",
                "disable_trace", "kill_logd", "use_fpsgo", "fpsged",
                "app_priority", "app_preload", "show_toast",
                "profile_notifications", "drop_foreground" ->
                    if (parseFlexibleBool(value)) "1" else "0"
                else -> value
            }
            RomAZenithClient.setConfig(prop, daemonVal)
        } else {
            localPrefs()?.edit()?.putString(canonical, value)?.apply()
        }
    }

    fun setBool(key: String, value: Boolean) {
        set(key, if (value) "true" else "false")
    }

    fun setInt(key: String, value: Int) {
        set(key, value.toString())
    }

    fun setMany(updates: Map<String, String>) {
        for ((k, v) in updates) {
            set(k, v)
        }
    }

    fun parseFlexibleBool(raw: String): Boolean {
        return when (raw.trim().lowercase()) {
            "1", "true", "yes", "on" -> true
            else -> false
        }
    }

    fun mapLegacyOrNewKey(key: String): String? {
        return when (key) {
            "soc_type", "persist.sys.azenith.soctype", "persist.sys.azenithdebug.soctype" -> "soc_type"
            "debug_mode", "persist.sys.azenith.debugmode", "persist.sys.azenithIntg.debugmode" -> "debug_mode"
            "disable_tweak", "persist.sys.azenith.disabletweak", "persist.sys.azenithIntg.disabletweak" -> "disable_tweak"
            "auto_mode", "persist.sys.azenithconf.AIenabled" -> "auto_mode"
            "drop_foreground", "persist.sys.azenith.dropforeground", "persist.sys.azenithIntg.dropforeground" -> "drop_foreground"
            "profile_notifications", "persist.sys.azenith.profilenotifications", "persist.sys.azenithIntg.profilenotifications" -> "profile_notifications"
            "show_toast", "persist.sys.azenithconf.showtoast", "persist.sys.azenithConfIntg.showtoast" -> "show_toast"
            "force_sidepanel", "persist.sys.azenith.force_sidepanel" -> "force_sidepanel"
            "cpu_limit", "persist.sys.azenithconf.cpulimit", "persist.sys.azenithConfIntg.litemode" -> "cpu_limit"
            "freq_offset", "persist.sys.azenithconf.freqoffset", "persist.sys.azenithConfIntg.freqoffset" -> "freq_offset"
            "default_cpu_gov", "persist.sys.azenith.default_cpu_gov", "persist.sys.azenithIntg.default_cpu_gov" -> "default_cpu_gov"
            "custom_default_cpu_gov", "persist.sys.azenith.custom_default_cpu_gov", "persist.sys.azenithIntg.custom_default_cpu_gov" -> "custom_default_cpu_gov"
            "custom_powersave_cpu_gov", "persist.sys.azenith.custom_powersave_cpu_gov", "persist.sys.azenithIntg.custom_powersave_cpu_gov" -> "custom_powersave_cpu_gov"
            "custom_performance_cpu_gov", "persist.sys.azenith.custom_performance_cpu_gov", "persist.sys.azenithIntg.custom_performance_cpu_gov" -> "custom_performance_cpu_gov"
            "default_io", "persist.sys.azenith.default_balanced_IO", "persist.sys.azenithIntg.default_balanced_IO" -> "default_io"
            "custom_default_io", "persist.sys.azenith.custom_default_balanced_IO", "persist.sys.azenithIntg.custom_default_balanced_IO" -> "custom_default_io"
            "custom_powersave_io", "persist.sys.azenith.custom_powersave_IO", "persist.sys.azenithIntg.custom_powersave_IO" -> "custom_powersave_io"
            "custom_performance_io", "persist.sys.azenith.custom_performance_IO", "persist.sys.azenithIntg.custom_performance_IO" -> "custom_performance_io"
            "default_mali_gov", "persist.sys.azenith.default_maligpu_gov", "persist.sys.azenithIntg.default_maligpu_gov" -> "default_mali_gov"
            "custom_default_mali_gov", "persist.sys.azenith.custom_default_maligpu_gov", "persist.sys.azenithIntg.custom_default_maligpu_gov" -> "custom_default_mali_gov"
            "custom_powersave_mali_gov", "persist.sys.azenith.custom_powersave_maligpu_gov", "persist.sys.azenithIntg.custom_powersave_maligpu_gov" -> "custom_powersave_mali_gov"
            "custom_performance_mali_gov", "persist.sys.azenith.custom_performance_maligpu_gov", "persist.sys.azenithIntg.custom_performance_maligpu_gov" -> "custom_performance_mali_gov"
            "renderer", "persist.sys.azenithconf.renderer", "persist.sys.azenithConfIntg.renderer" -> "renderer"
            "scheme_config", "persist.sys.azenithconf.schemeconfig", "persist.sys.azenithConfIntg.schemeconfig" -> "scheme_config"
            "sfl", "persist.sys.azenithconf.SFL", "persist.sys.azenithConfIntg.SFL" -> "sfl"
            "mali_sched", "persist.sys.azenithconf.malisched", "persist.sys.azenithConfIntg.malisched" -> "mali_sched"
            "app_preload", "persist.sys.azenithconf.APreload", "persist.sys.azenithConfIntg.APreload" -> "app_preload"
            "preload_budget", "persist.sys.azenithconf.preloadbudget" -> "preload_budget"
            "clear_bg", "persist.sys.azenithconf.clearbg", "persist.sys.azenithConfIntg.clearbg" -> "clear_bg"
            "app_priority", "persist.sys.azenithconf.iosched", "persist.sys.azenithConfIntg.iosched" -> "app_priority"
            "dnd", "persist.sys.azenithconf.dnd", "persist.sys.azenithConfIntg.dnd" -> "dnd"
            "fstrim", "persist.sys.azenithconf.fstrim", "persist.sys.azenithConfIntg.fstrim" -> "fstrim"
            "thermalcore", "persist.sys.azenithconf.thermalcore" -> "thermalcore"
            "schedtunes", "persist.sys.azenithconf.schedtunes", "persist.sys.azenithConfIntg.schedtunes" -> "schedtunes"
            "walttunes", "persist.sys.azenithconf.walttunes", "persist.sys.azenithConfIntg.walttunes" -> "walttunes"
            "justintime", "persist.sys.azenithconf.justintime", "persist.sys.azenithConfIntg.justintime" -> "justintime"
            "disable_trace", "persist.sys.azenithconf.disabletrace", "persist.sys.azenithConfIntg.disabletrace" -> "disable_trace"
            "kill_logd", "persist.sys.azenithconf.logd", "persist.sys.azenithConfIntg.logd" -> "kill_logd"
            "disable_thermal", "persist.sys.azenithconf.DThermal" -> "disable_thermal"
            "use_fpsgo", "persist.sys.azenithconf.usefpsgo", "persist.sys.azenithConfIntg.usefpsgo" -> "use_fpsgo"
            "fpsged", "persist.sys.azenithconf.fpsged", "persist.sys.azenithConfIntg.fpsged" -> "fpsged"
            "standby_chg", "bypass_chg", "persist.sys.azenithconf.bypasschg" -> "standby_chg"
            "standby_path", "bypass_path", "persist.sys.azenithconf.bypasspath" -> "standby_path"
            else -> null
        }
    }

    fun getKeyString(cfg: AZenithConfig, key: String): String {
        return when (mapLegacyOrNewKey(key) ?: key) {
            "soc_type" -> cfg.socType?.toString().orEmpty()
            "debug_mode" -> cfg.debugMode.toString()
            "disable_tweak" -> cfg.disableTweak.toString()
            "auto_mode" -> cfg.autoMode.toString()
            "drop_foreground" -> cfg.dropForeground.toString()
            "profile_notifications" -> cfg.profileNotifications.toString()
            "show_toast" -> cfg.showToast.toString()
            "force_sidepanel" -> cfg.forceSidepanel.toString()
            "cpu_limit" -> cfg.cpuLimit.toString()
            "freq_offset" -> cfg.freqOffset
            "default_cpu_gov" -> cfg.defaultCpuGov
            "custom_default_cpu_gov" -> cfg.customDefaultCpuGov
            "custom_powersave_cpu_gov" -> cfg.customPowersaveCpuGov
            "custom_performance_cpu_gov" -> cfg.customPerformanceCpuGov
            "default_io" -> cfg.defaultIo
            "custom_default_io" -> cfg.customDefaultIo
            "custom_powersave_io" -> cfg.customPowersaveIo
            "custom_performance_io" -> cfg.customPerformanceIo
            "default_mali_gov" -> cfg.defaultMaliGov
            "custom_default_mali_gov" -> cfg.customDefaultMaliGov
            "custom_powersave_mali_gov" -> cfg.customPowersaveMaliGov
            "custom_performance_mali_gov" -> cfg.customPerformanceMaliGov
            "renderer" -> cfg.renderer
            "scheme_config" -> cfg.schemeConfig
            "sfl" -> cfg.sfl.toString()
            "mali_sched" -> cfg.maliSched.toString()
            "app_preload" -> cfg.appPreload.toString()
            "preload_budget" -> cfg.preloadBudget
            "clear_bg" -> cfg.clearBg.toString()
            "app_priority" -> cfg.appPriority.toString()
            "dnd" -> cfg.dnd.toString()
            "fstrim" -> cfg.fstrim.toString()
            "thermalcore" -> cfg.thermalcore.toString()
            "schedtunes" -> cfg.schedtunes.toString()
            "walttunes" -> cfg.walttunes.toString()
            "justintime" -> cfg.justintime.toString()
            "disable_trace" -> cfg.disableTrace.toString()
            "kill_logd" -> cfg.killLogd.toString()
            "disable_thermal" -> cfg.disableThermal.toString()
            "use_fpsgo" -> cfg.useFpsgo.toString()
            "fpsged" -> cfg.fpsged.toString()
            "standby_chg" -> cfg.standbyChg.toString()
            "standby_path" -> cfg.standbyPath
            else -> ""
        }
    }

    private fun applyKeyToConfig(cfg: AZenithConfig, key: String, valStr: String): AZenithConfig {
        val k = mapLegacyOrNewKey(key) ?: key
        return when (k) {
            "soc_type" -> cfg.copy(socType = valStr.trim().toIntOrNull())
            "debug_mode" -> cfg.copy(debugMode = parseFlexibleBool(valStr))
            "disable_tweak" -> cfg.copy(disableTweak = parseFlexibleBool(valStr))
            "auto_mode" -> cfg.copy(autoMode = parseFlexibleBool(valStr))
            "drop_foreground" -> cfg.copy(dropForeground = parseFlexibleBool(valStr))
            "profile_notifications" -> cfg.copy(profileNotifications = parseFlexibleBool(valStr))
            "show_toast" -> cfg.copy(showToast = parseFlexibleBool(valStr))
            "force_sidepanel" -> cfg.copy(forceSidepanel = parseFlexibleBool(valStr))
            "cpu_limit" -> cfg.copy(cpuLimit = parseFlexibleBool(valStr))
            "freq_offset" -> cfg.copy(freqOffset = valStr)
            "default_cpu_gov" -> cfg.copy(defaultCpuGov = valStr)
            "custom_default_cpu_gov" -> cfg.copy(customDefaultCpuGov = valStr)
            "custom_powersave_cpu_gov" -> cfg.copy(customPowersaveCpuGov = valStr)
            "custom_performance_cpu_gov" -> cfg.copy(customPerformanceCpuGov = valStr)
            "default_io" -> cfg.copy(defaultIo = valStr)
            "custom_default_io" -> cfg.copy(customDefaultIo = valStr)
            "custom_powersave_io" -> cfg.copy(customPowersaveIo = valStr)
            "custom_performance_io" -> cfg.copy(customPerformanceIo = valStr)
            "default_mali_gov" -> cfg.copy(defaultMaliGov = valStr)
            "custom_default_mali_gov" -> cfg.copy(customDefaultMaliGov = valStr)
            "custom_powersave_mali_gov" -> cfg.copy(customPowersaveMaliGov = valStr)
            "custom_performance_mali_gov" -> cfg.copy(customPerformanceMaliGov = valStr)
            "renderer" -> cfg.copy(renderer = valStr)
            "scheme_config" -> cfg.copy(schemeConfig = valStr)
            "sfl" -> cfg.copy(sfl = parseFlexibleBool(valStr))
            "mali_sched" -> cfg.copy(maliSched = parseFlexibleBool(valStr))
            "app_preload" -> cfg.copy(appPreload = parseFlexibleBool(valStr))
            "preload_budget" -> cfg.copy(preloadBudget = valStr)
            "clear_bg" -> cfg.copy(clearBg = parseFlexibleBool(valStr))
            "app_priority" -> cfg.copy(appPriority = parseFlexibleBool(valStr))
            "dnd" -> cfg.copy(dnd = parseFlexibleBool(valStr))
            "fstrim" -> cfg.copy(fstrim = parseFlexibleBool(valStr))
            "thermalcore" -> cfg.copy(thermalcore = parseFlexibleBool(valStr))
            "schedtunes" -> cfg.copy(schedtunes = parseFlexibleBool(valStr))
            "walttunes" -> cfg.copy(walttunes = parseFlexibleBool(valStr))
            "justintime" -> cfg.copy(justintime = parseFlexibleBool(valStr))
            "disable_trace" -> cfg.copy(disableTrace = parseFlexibleBool(valStr))
            "kill_logd" -> cfg.copy(killLogd = parseFlexibleBool(valStr))
            "disable_thermal" -> cfg.copy(disableThermal = parseFlexibleBool(valStr))
            "use_fpsgo" -> cfg.copy(useFpsgo = parseFlexibleBool(valStr))
            "fpsged" -> cfg.copy(fpsged = parseFlexibleBool(valStr))
            "standby_chg" -> cfg.copy(standbyChg = parseFlexibleBool(valStr))
            "standby_path" -> cfg.copy(standbyPath = valStr)
            else -> cfg
        }
    }
}
