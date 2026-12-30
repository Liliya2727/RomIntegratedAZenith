package com.android.azenithspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.android.azenithspace.ipc.RomAZenithClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RefreshRateReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AZenithSpace"

        fun applyRefreshRateDirect(hz: Int, context: Context? = null): Boolean {
            if (hz < 0) return false
            if (RomAZenithClient.setRefreshRate(hz)) {
                Log.d(TAG, "Refresh rate applied via AIDL -> ${hz}Hz")
                return true
            }
            // Fallback for standalone testing without vendor.azenith-service running
            val ctx = context ?: if (AZenithSpaceApp.isInitialized()) AZenithSpaceApp.appContext else null
            if (ctx != null && hz > 0 && Settings.System.canWrite(ctx)) {
                val ok = runCatching {
                    Settings.System.putFloat(ctx.contentResolver, "peak_refresh_rate", hz.toFloat())
                    Settings.System.putFloat(ctx.contentResolver, "min_refresh_rate", hz.toFloat())
                    true
                }.getOrDefault(false)
                if (ok) {
                    Log.d(TAG, "Refresh rate applied via Settings.System fallback -> ${hz}Hz")
                    return true
                }
            }
            return false
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val fps = intent.getIntExtra("fps", intent.getIntExtra("refresh_rate", -1))
        if (fps < 0) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                applyRefreshRateDirect(fps, context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
