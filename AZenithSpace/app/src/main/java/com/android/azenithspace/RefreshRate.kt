package com.android.azenithspace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.android.azenithspace.ipc.RomAZenithClient

class RefreshRateReceiver : BroadcastReceiver() {
    companion object {
        fun applyRefreshRateDirect(hz: Int): Boolean {
            return if (hz >= 0) RomAZenithClient.setRefreshRate(hz) else false
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val hz = intent.getIntExtra("refresh_rate", 0)
        if (hz >= 0) {
            RomAZenithClient.setRefreshRate(hz)
        }
    }
}
