package com.android.azenithspace.ui.util

import com.android.azenithspace.ipc.RomAZenithClient

/**
 * Non-root system property accessor.
 * Reads via hidden `android.os.SystemProperties.get` (exempted by HiddenApiBypass),
 * and writes `persist.sys.azenith*` keys through `RomAZenithClient.setConfig`.
 */
object PropertyUtils {
    private val getMethod by lazy {
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            clazz.getMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }

    fun get(key: String, default: String = ""): String {
        val fromProp = runCatching {
            getMethod?.invoke(null, key, default) as? String
        }.getOrNull()
        if (!fromProp.isNullOrEmpty()) return fromProp
        if (key.startsWith("persist.sys.azenith")) {
            val fromDaemon = RomAZenithClient.getConfig(key)
            if (fromDaemon.isNotEmpty()) return fromDaemon
        }
        return default
    }

    fun set(key: String, value: String): Boolean {
        return RomAZenithClient.setConfig(key, value)
    }
}
