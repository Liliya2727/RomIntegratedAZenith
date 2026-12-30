package com.android.azenithspace.ui.util

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Tracks settings that recommend a reboot in ROM-integrated mode without root shell calls.
 */
object RebootManager {
    data class TrackedSetting(
        val key: String,
        val label: String
    )

    private val lock = Any()
    private val baselines = mutableMapOf<String, Boolean>()
    private val pendingKeys = mutableSetOf<String>()
    private var appContext: Context? = null

    val rebootRequired = mutableStateOf(false)
    val changedLabels = mutableStateOf<List<String>>(emptyList())

    private val _pendingReboot = MutableStateFlow(false)
    val pendingReboot: StateFlow<Boolean> = _pendingReboot.asStateFlow()

    private val _dirtyKeys = MutableStateFlow<Set<String>>(emptySet())
    val dirtyKeys: StateFlow<Set<String>> = _dirtyKeys.asStateFlow()

    private val _revertVersion = MutableStateFlow(0)
    val revertVersion: StateFlow<Int> = _revertVersion.asStateFlow()

    private val TRACKED_SETTINGS = mapOf(
        "schedtunes" to TrackedSetting("schedtunes", "Sched Tunes"),
        "walttunes" to TrackedSetting("walttunes", "WALT Tunes"),
        "disable_trace" to TrackedSetting("disable_trace", "Disable Trace"),
        "kill_logd" to TrackedSetting("kill_logd", "Kill Logd"),
        "mali_sched" to TrackedSetting("mali_sched", "Mali Scheduler"),
        "sfl" to TrackedSetting("sfl", "SurfaceFlinger Latency")
    )

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun labelFor(key: String): String = TRACKED_SETTINGS[key]?.label ?: key

    fun captureBaselineOnce(key: String, value: Boolean) = synchronized(lock) {
        baselines.putIfAbsent(key, value)
    }

    fun checkAgainstBaseline(key: String, value: Boolean) = synchronized(lock) {
        val base = baselines[key] ?: value.also { baselines[key] = it }
        if (base != value) pendingKeys.add(key) else pendingKeys.remove(key)
        recomputeLocked()
    }

    fun wouldRequireReboot(key: String, value: Boolean): Boolean = synchronized(lock) {
        val base = baselines[key] ?: return false
        base != value
    }

    private fun recomputeLocked() {
        val dirty = pendingKeys.toSet()
        rebootRequired.value = dirty.isNotEmpty()
        changedLabels.value = dirty.map { labelFor(it) }
        _pendingReboot.value = dirty.isNotEmpty()
        _dirtyKeys.value = dirty
    }

    suspend fun refreshModuleFlag() = withContext(Dispatchers.IO) {
        synchronized(lock) { recomputeLocked() }
    }

    suspend fun cancelAllChanges() = withContext(Dispatchers.IO) {
        val toRestore = synchronized(lock) {
            pendingKeys.mapNotNull { k -> baselines[k]?.let { k to it } }
        }
        toRestore.forEach { (k, v) -> ConfigUtils.setBool(k, v) }
        synchronized(lock) {
            pendingKeys.clear()
            recomputeLocked()
            _revertVersion.value = _revertVersion.value + 1
        }
    }

    fun rebootNow() {
        val ctx = appContext ?: return
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.reboot(null)
        }
    }

    fun resetAll() = synchronized(lock) {
        baselines.clear()
        pendingKeys.clear()
        recomputeLocked()
    }
}
