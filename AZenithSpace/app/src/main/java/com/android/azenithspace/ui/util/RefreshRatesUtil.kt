package com.android.azenithspace.ui.util

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.android.azenithspace.ipc.RomAZenithClient
import org.json.JSONArray
import kotlin.math.roundToInt

private fun parseRrModesJson(raw: String): List<Int> {
    if (raw.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw.trim())
        val rates = mutableListOf<Int>()
        for (i in 0 until arr.length()) {
            val hz = arr.optJSONObject(i)?.optInt("hz", -1) ?: -1
            if (hz > 0) rates.add(hz)
        }
        rates.distinct().sorted()
    } catch (_: Exception) {
        emptyList()
    }
}

private fun getActiveDisplayRefreshRate(context: Context): Int {
    return try {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return 0
        display.mode?.refreshRate?.roundToInt()?.takeIf { it > 0 }
            ?: display.refreshRate.roundToInt().takeIf { it > 0 }
            ?: 0
    } catch (_: Exception) {
        0
    }
}

fun getSystemRefreshRates(context: Context): List<Int> {
    val fromDaemon = parseRrModesJson(RomAZenithClient.getRefreshRateModes())
    if (fromDaemon.isNotEmpty()) return fromDaemon

    return try {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()

        val supported = display.supportedModes
            .map { it.refreshRate.roundToInt() }
            .filter { it > 0 }
            .distinct()
            .sorted()
        if (supported.isNotEmpty()) return supported

        val active = getActiveDisplayRefreshRate(context)
        if (active > 0) listOf(active) else emptyList()
    } catch (_: Exception) {
        val active = getActiveDisplayRefreshRate(context)
        if (active > 0) listOf(active) else emptyList()
    }
}

fun isMultiRefreshRateSupported(context: Context): Boolean {
    return getSystemRefreshRates(context).size > 1
}

fun getSupportedRefreshRates(context: Context): List<String> {
    val systemRR = getSystemRefreshRates(context)
    val finalModes = mutableListOf("default")
    systemRR.forEach { finalModes.add(it.toString()) }
    if (finalModes.size == 1) {
        val active = getActiveDisplayRefreshRate(context)
        if (active > 0) finalModes.add(active.toString())
    }
    return finalModes
}

fun getSupportedRefreshRatesPicker(context: Context): List<String> {
    val systemRR = getSystemRefreshRates(context).sortedDescending()
    val finalModes = systemRR.map { it.toString() }.toMutableList()
    if (finalModes.isEmpty()) {
        val active = getActiveDisplayRefreshRate(context)
        if (active > 0) finalModes.add(active.toString())
    }
    return finalModes
}
