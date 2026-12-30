package com.android.azenithspace.ui.util

object DebugUtils {
    fun isFullModeEnabled(): Boolean = ConfigUtils.load().debugMode
}
