package com.android.azenithspace.ipc

import android.annotation.SuppressLint
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.lsposed.hiddenapibypass.HiddenApiBypass
import vendor.azenith.IAZenithService

data class DeviceState(
    val profile: String = "none",
    val activeApp: String = "NULL",
    val screen: String = "unknown",
    val batterySaver: String = "unknown",
    val zenMode: String = "unknown",
    val batteryLevel: Int = -1,
    val charging: String = "unknown",
)

data class RefreshRateMode(
    val id: Int,
    val hz: Int,
)

/**
 * Pure Binder AIDL v4 client for `vendor.azenith.IAZenithService/default`.
 * Replaces the Magisk app's `AZenithIpcClient` + `RootUtils` + `ConfigUtils`
 * without requiring root (`su`) or `/data/adb` paths.
 */
object RomAZenithClient {
    private const val TAG = "RomAZenithClient"
    private const val SERVICE_NAME = "vendor.azenith.IAZenithService/default"

    @Volatile
    private var hiddenApiUnlocked = false

    private val lock = Any()
    private var service: IAZenithService? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _apiVersion = MutableStateFlow(0)
    val apiVersion: StateFlow<Int> = _apiVersion.asStateFlow()

    private val _profileMode = MutableStateFlow(0)
    val profileMode: StateFlow<Int> = _profileMode.asStateFlow()

    private val _autoMode = MutableStateFlow(true)
    val autoMode: StateFlow<Boolean> = _autoMode.asStateFlow()

    private val _disabled = MutableStateFlow(false)
    val disabled: StateFlow<Boolean> = _disabled.asStateFlow()

    private val _deviceState = MutableStateFlow(DeviceState())
    val deviceState: StateFlow<DeviceState> = _deviceState.asStateFlow()

    private val _games = MutableStateFlow<List<String>>(emptyList())
    val games: StateFlow<List<String>> = _games.asStateFlow()

    private val _rrModes = MutableStateFlow<List<RefreshRateMode>>(emptyList())
    val rrModes: StateFlow<List<RefreshRateMode>> = _rrModes.asStateFlow()

    private val deathRecipient = IBinder.DeathRecipient {
        synchronized(lock) { service = null }
        _connected.value = false
        Log.w(TAG, "vendor.azenith-service binder died")
    }

    private fun ensureHiddenApi() {
        if (hiddenApiUnlocked) return
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/os/ServiceManager;")
            hiddenApiUnlocked = true
        }
    }

    @SuppressLint("PrivateApi")
    private fun lookupBinder(): IBinder? {
        ensureHiddenApi()
        return runCatching {
            val sm = Class.forName("android.os.ServiceManager")
            val checkService = sm.getDeclaredMethod("checkService", String::class.java)
            checkService.invoke(null, SERVICE_NAME) as? IBinder
        }.onFailure {
            Log.w(TAG, "ServiceManager.checkService failed: ${it.message}")
        }.getOrNull()
    }

    private fun getService(): IAZenithService? {
        synchronized(lock) {
            val existing = service
            if (existing != null && existing.asBinder().isBinderAlive) return existing
            val binder = lookupBinder() ?: run {
                service = null
                _connected.value = false
                return null
            }
            runCatching { binder.linkToDeath(deathRecipient, 0) }
            val iface = IAZenithService.Stub.asInterface(binder)
            service = iface
            _connected.value = iface != null
            return iface
        }
    }

    private inline fun <T> withService(default: T, block: (IAZenithService) -> T): T {
        val svc = getService() ?: return default
        return try {
            block(svc)
        } catch (t: Throwable) {
            Log.w(TAG, "binder call failed: ${t.message}")
            synchronized(lock) { service = null }
            _connected.value = false
            default
        }
    }

    suspend fun refreshAll() = withContext(Dispatchers.IO) {
        val svc = getService() ?: return@withContext
        runCatching {
            val ver = svc.apiVersion
            _apiVersion.value = ver
            _disabled.value = svc.isDisabled
            _deviceState.value = parseDeviceState(svc.state)
            _games.value = svc.games
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (ver >= 4) {
                _profileMode.value = svc.profile
                _autoMode.value = svc.isAutoMode
                _rrModes.value = parseRefreshRateModes(svc.refreshRateModes)
            }
        }.onFailure {
            Log.w(TAG, "refreshAll failed: ${it.message}")
            synchronized(lock) { service = null }
            _connected.value = false
        }
    }

    suspend fun setProfile(mode: Int): Boolean = withContext(Dispatchers.IO) {
        val ok = withService(false) { it.setProfile(mode) }
        if (ok) {
            _profileMode.value = mode
            _autoMode.value = false
        }
        ok
    }

    suspend fun setAutoMode(auto: Boolean): Boolean = withContext(Dispatchers.IO) {
        val ok = withService(false) { it.setAutoMode(auto) }
        if (ok) {
            _autoMode.value = auto
            refreshAll()
        }
        ok
    }

    suspend fun setDisabled(disabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val ok = withService(false) { it.setDisabled(disabled) }
        if (ok) _disabled.value = disabled
        ok
    }

    suspend fun setConfig(key: String, value: String): Boolean = withContext(Dispatchers.IO) {
        withService(false) { it.setConfig(key, value) }
    }

    suspend fun getConfig(key: String): String = withContext(Dispatchers.IO) {
        withService("") { it.getConfig(key) }
    }

    suspend fun addGame(pkg: String): Boolean = withContext(Dispatchers.IO) {
        val ok = withService(false) { it.addGame(pkg) }
        if (ok) refreshAll()
        ok
    }

    suspend fun removeGame(pkg: String): Boolean = withContext(Dispatchers.IO) {
        val ok = withService(false) { it.removeGame(pkg) }
        if (ok) refreshAll()
        ok
    }

    suspend fun setRefreshRate(fps: Int): Boolean = withContext(Dispatchers.IO) {
        withService(false) { it.setRefreshRate(fps) }
    }

    suspend fun setRenderer(renderer: String): Boolean = withContext(Dispatchers.IO) {
        withService(false) { it.setRenderer(renderer) }
    }

    suspend fun setDnd(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        withService(false) { it.setDnd(enabled) }
    }

    suspend fun clearBackgroundApps(): Boolean = withContext(Dispatchers.IO) {
        withService(false) { it.clearBackgroundApps() }
    }

    fun parseDeviceState(toml: String): DeviceState {
        var profile = "none"
        var activeApp = "NULL"
        var screen = "unknown"
        var batterySaver = "unknown"
        var zenMode = "unknown"
        var batteryLevel = -1
        var charging = "unknown"

        for (raw in toml.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val k = line.substring(0, eq).trim()
            val v = line.substring(eq + 1).trim().trim('"')
            when (k) {
                "profile" -> profile = v
                "active_app" -> activeApp = v
                "screen" -> screen = v
                "battery_saver" -> batterySaver = v
                "zen_mode" -> zenMode = v
                "battery_level" -> batteryLevel = v.toIntOrNull() ?: -1
                "charging" -> charging = v
            }
        }
        return DeviceState(profile, activeApp, screen, batterySaver, zenMode, batteryLevel, charging)
    }

    fun parseRefreshRateModes(json: String): List<RefreshRateMode> {
        val out = mutableListOf<RefreshRateMode>()
        for (chunk in json.split('{').drop(1)) {
            val id = parseJsonInt(chunk, "\"id\":") ?: continue
            val hz = parseJsonInt(chunk, "\"hz\":") ?: continue
            out.add(RefreshRateMode(id, hz))
        }
        return out.sortedBy { it.hz }
    }

    private fun parseJsonInt(chunk: String, key: String): Int? {
        val idx = chunk.indexOf(key)
        if (idx < 0) return null
        val rest = chunk.substring(idx + key.length).trimStart()
        val digits = rest.takeWhile { it.isDigit() || it == '-' }
        return digits.toIntOrNull()
    }
}
