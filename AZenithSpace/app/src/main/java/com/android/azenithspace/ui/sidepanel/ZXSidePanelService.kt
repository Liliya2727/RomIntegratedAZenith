package com.android.azenithspace.ui.sidepanel

import android.content.Context
import com.android.azenithspace.ui.util.ConfigUtils

/**
 * Phase-3 stub for ZXSidePanelService.
 * Phase 4 replaces this with the full floating overlay Service + widgets.
 */
object ZXSidePanelService {
    @Volatile
    var isServiceActive: Boolean = false

    fun isForceSidepanelEnabled(): Boolean = ConfigUtils.load().forceSidepanel

    fun registerAppOpenedFromAzenith(packageName: String) {
        // Implemented in Phase 4
    }

    fun show(context: Context, packageName: String? = null, label: String? = null) {
        // Implemented in Phase 4
    }

    fun hide(context: Context) {
        isServiceActive = false
    }
}
