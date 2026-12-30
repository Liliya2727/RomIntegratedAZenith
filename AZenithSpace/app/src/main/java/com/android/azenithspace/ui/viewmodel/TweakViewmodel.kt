package com.android.azenithspace.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.azenithspace.AZenithSpaceApp
import com.android.azenithspace.R
import com.android.azenithspace.ipc.RomAZenithClient
import com.android.azenithspace.ui.util.BackupManager
import com.android.azenithspace.ui.util.ConfigUtils
import com.android.azenithspace.ui.util.PropertyUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TweakViewModel : ViewModel() {
    data class ValidationResult(
        val isValid: Boolean,
        val message: String,
        val hasTweaks: Boolean,
        val hasApplist: Boolean,
        val socType: String?,
        val data: Map<String, String>?
    )

    var isUiLoaded by mutableStateOf(false)
        private set

    var disableTweakState by mutableStateOf<Boolean?>(null)
    var liteState by mutableStateOf<Boolean?>(null)
    var availableGovernors by mutableStateOf<List<String>?>(null)
    var defaultGovIndex by mutableStateOf<Int?>(null)
    var powersaveGovIndex by mutableStateOf<Int?>(null)
    var performanceGovIndex by mutableStateOf<Int?>(null)
    var freqOffsetIndex by mutableStateOf<Float?>(null)
    val offsetLabels = listOf("Disabled", "90%", "80%", "70%", "60%", "50%", "40%")

    var availableIOSchedulers by mutableStateOf<List<String>?>(null)
    var balancedIOIndex by mutableStateOf<Int?>(null)
    var performanceIOIndex by mutableStateOf<Int?>(null)
    var powersaveIOIndex by mutableStateOf<Int?>(null)

    var isMaliGpuAvailable by mutableStateOf<Boolean?>(null)
    var availableMaliGovernors by mutableStateOf<List<String>?>(null)
    var balancedMaliGovIndex by mutableStateOf<Int?>(null)
    var performanceMaliGovIndex by mutableStateOf<Int?>(null)
    var powersaveMaliGovIndex by mutableStateOf<Int?>(null)

    var preloadState by mutableStateOf<Boolean?>(null)
    var memKillerState by mutableStateOf<Boolean?>(null)
    var appPriorState by mutableStateOf<Boolean?>(null)
    var dndState by mutableStateOf<Boolean?>(null)
    var fstrimState by mutableStateOf<Boolean?>(null)

    var currentRenderer by mutableStateOf<String?>(null)
    var currentRefreshRate by mutableStateOf<Int?>(null)
    var thermalState by mutableStateOf<Boolean?>(null)

    var isRendererLoading by mutableStateOf(false)
        private set

    var isRefreshRateLoading by mutableStateOf(false)
        private set

    private val SAFE_NODE_TOKEN = Regex("[A-Za-z0-9._+-]+")

    private fun parseNodeTokens(raw: String): List<String> =
        raw.trim().split("\\s+".toRegex()).filter { it.isNotEmpty() && SAFE_NODE_TOKEN.matches(it) }

    private fun readSysfs(path: String): String? = runCatching {
        val f = File(path)
        if (f.isFile && f.canRead()) f.readText() else null
    }.getOrNull()

    private val configKeysToBackup = listOf(
        "cpu_limit",
        "freq_offset",
        "clear_bg",
        "app_priority",
        "dnd",
        "fstrim",
        "schedtunes",
        "sfl",
        "justintime",
        "fpsged",
        "mali_sched",
        "walttunes",
        "disable_trace",
        "kill_logd",
        "scheme_config",
        "use_fpsgo",
        "custom_default_cpu_gov",
        "custom_powersave_cpu_gov",
        "custom_performance_cpu_gov",
        "custom_default_io",
        "custom_performance_io",
        "custom_powersave_io",
        "custom_default_mali_gov",
        "custom_performance_mali_gov",
        "custom_powersave_mali_gov"
    )

    private val APPLIST_BACKUP_KEY = "__AZENITH_APPLIST_DATA__"

    suspend fun createConfigFileBackup(
        context: Context,
        uri: Uri,
        includeTweaks: Boolean,
        includeApplist: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val dataMap = mutableMapOf<String, String>()
        if (includeTweaks) {
            val cfg = ConfigUtils.load(forceRootReload = true)
            configKeysToBackup.forEach { key ->
                val value = ConfigUtils.getKeyString(cfg, key)
                if (value.isNotEmpty()) dataMap[key] = value
            }
        }
        if (includeApplist && AZenithSpaceApp.isInitialized()) {
            val file = File(AZenithSpaceApp.appContext.filesDir, "azenithApplist.json")
            if (file.isFile) {
                val content = runCatching { file.readText() }.getOrDefault("")
                if (content.isNotBlank()) dataMap[APPLIST_BACKUP_KEY] = content
            }
        }
        if (dataMap.isEmpty()) return@withContext false
        BackupManager.createBackup(context, uri, dataMap)
    }

    suspend fun validateAndRestoreFile(context: Context, uri: Uri): ValidationResult =
        withContext(Dispatchers.IO) {
            val rawMap = BackupManager.readBackup(context, uri)
                ?: return@withContext ValidationResult(
                    false,
                    context.getString(R.string.status_invalid_backup_file),
                    false,
                    false,
                    null,
                    null
                )
            val hasApplist = rawMap.containsKey(APPLIST_BACKUP_KEY)
            val hasTweaks = rawMap.keys.any { it != APPLIST_BACKUP_KEY }
            ValidationResult(true, "OK", hasTweaks, hasApplist, rawMap["soc_type"], rawMap)
        }

    suspend fun applyRestoreData(
        context: Context,
        data: Map<String, String>,
        restoreTweaks: Boolean,
        restoreApplist: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        if (restoreTweaks) {
            val updates = data.filterKeys { it != APPLIST_BACKUP_KEY }
            ConfigUtils.setMany(updates)
        }
        if (restoreApplist && AZenithSpaceApp.isInitialized()) {
            data[APPLIST_BACKUP_KEY]?.let { content ->
                runCatching {
                    File(AZenithSpaceApp.appContext.filesDir, "azenithApplist.json").writeText(content)
                }
            }
        }
        loadAllConfiguration(context)
        true
    }

    suspend fun refreshDisplayState(context: Context) = withContext(Dispatchers.IO) {
        val rawRenderer = PropertyUtils.get("debug.hwui.renderer")
        val azenithRenderer = ConfigUtils.load().renderer

        val renderer = when {
            rawRenderer.isEmpty() && (azenithRenderer.isEmpty() || azenithRenderer.equals("default", ignoreCase = true)) -> "Default"
            azenithRenderer.isEmpty() -> if (rawRenderer.equals("default", ignoreCase = true)) "Default" else rawRenderer
            rawRenderer.isEmpty() -> if (azenithRenderer.equals("default", ignoreCase = true)) "Default" else azenithRenderer
            else -> {
                val expectedHwui = when (azenithRenderer.lowercase()) {
                    "skiavk", "skiavkthreaded", "vulkan" -> "skiavk"
                    "skiagl", "skiaglthreaded", "gles", "opengl", "openglthreaded" -> "skiagl"
                    else -> azenithRenderer.lowercase()
                }
                val isSameValue = rawRenderer.equals(azenithRenderer, ignoreCase = true) ||
                    rawRenderer.equals(expectedHwui, ignoreCase = true)
                val isAzenithDefault = azenithRenderer.equals("default", ignoreCase = true)

                when {
                    isSameValue -> if (azenithRenderer.equals("default", ignoreCase = true)) "Default" else azenithRenderer
                    isAzenithDefault -> "Default ($rawRenderer)"
                    else -> "$azenithRenderer ($rawRenderer)"
                }
            }
        }

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val refreshRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.refreshRate?.toInt() ?: 60
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.refreshRate.toInt()
        }

        if (currentRenderer != renderer) currentRenderer = renderer
        if (currentRefreshRate != refreshRate) currentRefreshRate = refreshRate
    }

    fun loadAllConfiguration(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = ConfigUtils.load(forceRootReload = true)
            launch {
                disableTweakState = cfg.disableTweak
                liteState = cfg.cpuLimit

                val savedOffset = cfg.freqOffset.ifEmpty { "Disabled" }
                freqOffsetIndex = when (savedOffset) {
                    "90" -> 1f; "80" -> 2f; "70" -> 3f; "60" -> 4f; "50" -> 5f; "40" -> 6f; else -> 0f
                }

                preloadState = cfg.appPreload
                memKillerState = cfg.clearBg
                appPriorState = cfg.appPriority
                dndState = cfg.dnd
                fstrimState = cfg.fstrim
                thermalState = cfg.thermalcore

                refreshDisplayState(context)
            }

            val govJob = async { loadGovernorsInternal() }
            val ioJob = async { loadIOSchedulersInternal() }
            val maliJob = async { loadMaliGovernorsInternal() }

            govJob.await()
            ioJob.await()
            maliJob.await()

            withContext(Dispatchers.Main) {
                isUiLoaded = true
            }
        }
    }

    private fun loadGovernorsInternal() {
        val govs = readSysfs("/sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors")
            ?.let { parseNodeTokens(it) } ?: emptyList()
        if (govs.isNotEmpty()) {
            val cfg = ConfigUtils.load()
            val currentDefault = cfg.customDefaultCpuGov.ifEmpty { cfg.defaultCpuGov }
            val currentPowersave = cfg.customPowersaveCpuGov
            val currentPerformance = cfg.customPerformanceCpuGov

            availableGovernors = govs
            defaultGovIndex = govs.indexOf(currentDefault).coerceAtLeast(0)
            powersaveGovIndex = govs.indexOf(currentPowersave).coerceAtLeast(0)
            performanceGovIndex = govs.indexOf(currentPerformance).coerceAtLeast(0)
        } else {
            availableGovernors = emptyList()
        }
    }

    private fun loadIOSchedulersInternal() {
        val candidates = listOf("mmcblk0", "mmcblk1", "sda", "sdb", "sdc")
        var rawOut = ""
        for (block in candidates) {
            val content = readSysfs("/sys/block/$block/queue/scheduler")
            if (!content.isNullOrBlank()) {
                rawOut = content
                break
            }
        }
        if (rawOut.isNotEmpty()) {
            val schedulers = parseNodeTokens(rawOut.replace("[", "").replace("]", ""))
            val cfg = ConfigUtils.load()
            availableIOSchedulers = schedulers
            balancedIOIndex = schedulers.indexOf(cfg.customDefaultIo.ifEmpty { cfg.defaultIo }).coerceAtLeast(0)
            performanceIOIndex = schedulers.indexOf(cfg.customPerformanceIo).coerceAtLeast(0)
            powersaveIOIndex = schedulers.indexOf(cfg.customPowersaveIo).coerceAtLeast(0)
        } else {
            availableIOSchedulers = emptyList()
        }
    }

    private fun loadMaliGovernorsInternal() {
        val maliGovs = runCatching {
            File("/sys/class/devfreq").listFiles()
                ?.firstOrNull { it.name.endsWith(".mali") }
                ?.let { readSysfs("${it.absolutePath}/available_governors") }
        }.getOrNull()

        if (!maliGovs.isNullOrBlank()) {
            isMaliGpuAvailable = true
            val govs = parseNodeTokens(maliGovs)
                .filterNot { it.startsWith("apu", ignoreCase = true) }
            val cfg = ConfigUtils.load()
            availableMaliGovernors = govs
            balancedMaliGovIndex = govs.indexOf(cfg.customDefaultMaliGov.ifEmpty { cfg.defaultMaliGov }).coerceAtLeast(0)
            performanceMaliGovIndex = govs.indexOf(cfg.customPerformanceMaliGov).coerceAtLeast(0)
            powersaveMaliGovIndex = govs.indexOf(cfg.customPowersaveMaliGov).coerceAtLeast(0)
        } else {
            isMaliGpuAvailable = false
            availableMaliGovernors = emptyList()
        }
    }

    fun refreshDisableTweak() {
        viewModelScope.launch(Dispatchers.IO) {
            val latest = ConfigUtils.load(forceRootReload = true).disableTweak
            withContext(Dispatchers.Main) { disableTweakState = latest }
        }
    }

    fun updateDisableTweak(checked: Boolean) {
        disableTweakState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("disable_tweak", checked) }
    }

    fun updateLiteMode(checked: Boolean) {
        liteState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("cpu_limit", checked) }
    }

    fun updateDefaultGovernor(index: Int) {
        val gov = availableGovernors?.getOrNull(index) ?: return
        defaultGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_default_cpu_gov", gov) }
    }

    fun updatePowersaveGovernor(index: Int) {
        val gov = availableGovernors?.getOrNull(index) ?: return
        powersaveGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_powersave_cpu_gov", gov) }
    }

    fun updatePerformanceGovernor(index: Int) {
        val gov = availableGovernors?.getOrNull(index) ?: return
        performanceGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_performance_cpu_gov", gov) }
    }

    fun saveFreqOffset(value: Float) {
        freqOffsetIndex = value
        val label = when (value.toInt()) {
            1 -> "90"; 2 -> "80"; 3 -> "70"; 4 -> "60"; 5 -> "50"; 6 -> "40"; else -> "Disabled"
        }
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("freq_offset", label) }
    }

    fun updateBalancedIO(index: Int) {
        val io = availableIOSchedulers?.getOrNull(index) ?: return
        balancedIOIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_default_io", io) }
    }

    fun updatePerformanceIO(index: Int) {
        val io = availableIOSchedulers?.getOrNull(index) ?: return
        performanceIOIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_performance_io", io) }
    }

    fun updatePowersaveIO(index: Int) {
        val io = availableIOSchedulers?.getOrNull(index) ?: return
        powersaveIOIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_powersave_io", io) }
    }

    fun updateBalancedMaliGov(index: Int) {
        val gov = availableMaliGovernors?.getOrNull(index) ?: return
        balancedMaliGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_default_mali_gov", gov) }
    }

    fun updatePerformanceMaliGov(index: Int) {
        val gov = availableMaliGovernors?.getOrNull(index) ?: return
        performanceMaliGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_performance_mali_gov", gov) }
    }

    fun updatePowersaveMaliGov(index: Int) {
        val gov = availableMaliGovernors?.getOrNull(index) ?: return
        powersaveMaliGovIndex = index
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.set("custom_powersave_mali_gov", gov) }
    }

    fun updatePreloadMode(checked: Boolean) {
        preloadState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("app_preload", checked) }
    }

    fun updateMemoryKiller(checked: Boolean) {
        memKillerState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("clear_bg", checked) }
    }

    fun updateAppPriority(checked: Boolean) {
        appPriorState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("app_priority", checked) }
    }

    fun updateDndMode(checked: Boolean) {
        dndState = checked
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("dnd", checked)
            RomAZenithClient.setDnd(checked)
        }
    }

    fun updateFstrim(checked: Boolean) {
        fstrimState = checked
        viewModelScope.launch(Dispatchers.IO) { ConfigUtils.setBool("fstrim", checked) }
    }

    fun updateThermalCore(checked: Boolean) {
        thermalState = false
    }

    fun executeSetRenderer(reason: String, context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { isRendererLoading = true }
            ConfigUtils.set("renderer", reason)
            RomAZenithClient.setRenderer(reason)
            delay(250)
            refreshDisplayState(context)
            withContext(Dispatchers.Main) { isRendererLoading = false }
        }
    }

    fun executeSetRefreshRates(reason: String, context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { isRefreshRateLoading = true }
            val hz = reason.toIntOrNull() ?: 0
            RomAZenithClient.setRefreshRate(hz)
            delay(250)
            refreshDisplayState(context)
            withContext(Dispatchers.Main) { isRefreshRateLoading = false }
        }
    }
}
