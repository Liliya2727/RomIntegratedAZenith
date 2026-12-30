package com.android.azenithspace.ui.util

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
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
        rebootRequired.value = pendingKeys.isNotEmpty()
        changedLabels.value = pendingKeys.map { labelFor(it) }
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
