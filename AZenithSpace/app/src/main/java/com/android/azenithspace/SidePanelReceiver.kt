package com.android.azenithspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import com.android.azenithspace.ipc.RomAZenithClient
import com.android.azenithspace.ui.sidepanel.ZXSidePanelService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles:
 * 1. `ACTION_PACKAGE_ADDED`: auto-adds newly installed games to the daemon gamelist.
 * 2. `com.android.azenithspace.ACTION_SHOW_SIDEPANEL`: shows/respawns the Sidepanel overlay.
 */
class SidePanelReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SHOW_SIDEPANEL = "com.android.azenithspace.ACTION_SHOW_SIDEPANEL"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> {
                if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                val pkg = intent.data?.schemeSpecificPart?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == context.packageName) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
                        @Suppress("DEPRECATION")
                        val isGame = info != null && (
                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.category == ApplicationInfo.CATEGORY_GAME) ||
                                (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                            )
                        if (isGame) {
                            RomAZenithClient.addGame(pkg)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_SHOW_SIDEPANEL -> {
                val pkg = intent.getStringExtra("sidepanel_package")
                    ?: intent.getStringExtra("sidepanel_pkg")
                if (!pkg.isNullOrBlank()) {
                    ZXSidePanelService.show(context, pkg)
                } else {
                    ZXSidePanelService.show(context)
                }
            }
        }
    }
}
