package com.android.azenithspace

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.android.azenithspace.ipc.RomAZenithClient
import com.android.azenithspace.ui.gamespace.ZXGameSpaceActivity
import com.android.azenithspace.ui.sidepanel.ZXSidePanelService
import com.android.azenithspace.ui.util.ConfigUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Handles:
 * 1. `ACTION_PACKAGE_ADDED`: auto-adds newly installed games to the daemon gamelist.
 * 2. `com.android.azenithspace.ACTION_SHOW_SIDEPANEL`: shows/respawns the Sidepanel overlay.
 * 3. `com.android.azenithspace.ACTION_PROFILE_CHANGED`: posts ongoing profile notification,
 *    shows auto-switch toast when enabled, and shows/stops Sidepanel on game enter/exit.
 * 4. `com.android.azenithspace.ACTION_RESHOW_PROFILE`: restores the ongoing profile notification
 *    if swiped away while `profile_notifications` is enabled.
 */
class SidePanelReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SHOW_SIDEPANEL = "com.android.azenithspace.ACTION_SHOW_SIDEPANEL"
        const val ACTION_PROFILE_CHANGED = "com.android.azenithspace.ACTION_PROFILE_CHANGED"
        const val ACTION_RESHOW_PROFILE = "com.android.azenithspace.ACTION_RESHOW_PROFILE"

        private const val CH_PROFILE = "az_profile"
        private const val PROFILE_NOTIFICATION_ID = 1001

        fun cancelProfileNotification(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.cancel(PROFILE_NOTIFICATION_ID)
        }

        fun postProfileNotification(
            context: Context,
            title: String,
            message: String,
            chrono: Boolean
        ) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CH_PROFILE,
                    context.getString(R.string.notif_ch_profiles),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }

            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val clickIntent = Intent(context, ZXGameSpaceActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val clickPI = PendingIntent.getActivity(context, 0, clickIntent, piFlags)

            val reshowIntent = Intent(context, SidePanelReceiver::class.java).apply {
                action = ACTION_RESHOW_PROFILE
                putExtra("notifytitle", title)
                putExtra("notifytext", message)
                putExtra("chrono_bool", chrono)
            }
            val deletePI = PendingIntent.getBroadcast(
                context,
                PROFILE_NOTIFICATION_ID,
                reshowIntent,
                piFlags
            )

            val notification = NotificationCompat.Builder(context, CH_PROFILE)
                .setSmallIcon(R.drawable.avatar_transparent)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setUsesChronometer(chrono)
                .setShowWhen(false)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(clickPI)
                .setDeleteIntent(deletePI)
                .setColor(ContextCompat.getColor(context, android.R.color.holo_blue_dark))
                .build()

            runCatching { manager.notify(PROFILE_NOTIFICATION_ID, notification) }
        }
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

            ACTION_PROFILE_CHANGED -> {
                val mode = intent.getIntExtra("mode", 0)
                val profileName = intent.getStringExtra("profile")?.trim().orEmpty()
                val isAuto = intent.getBooleanExtra("auto", true)
                val pkg = intent.getStringExtra("pkg")?.trim().orEmpty()
                    .takeIf { it.isNotEmpty() && it != "NULL" }

                val appLabel = pkg?.let { p ->
                    runCatching {
                        val info = context.packageManager.getApplicationInfo(p, 0)
                        context.packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
                    }.getOrNull() ?: p
                }

                val resolvedMode = when {
                    mode in 1..3 -> mode
                    profileName.equals("performance", ignoreCase = true) -> 1
                    profileName.equals("balanced", ignoreCase = true) -> 2
                    profileName.equals("eco", ignoreCase = true) -> 3
                    else -> 0
                }
                if (resolvedMode == 0) return

                val title = when (resolvedMode) {
                    1 -> "Performance Profile"
                    2 -> "Balanced Profile"
                    3 -> "ECO Mode"
                    else -> "AZenith"
                }
                val message = when (resolvedMode) {
                    1 -> when {
                        !appLabel.isNullOrBlank() -> "Running at $appLabel"
                        !isAuto -> "Manual Mode"
                        else -> "Performance active"
                    }
                    2 -> if (!isAuto) "Manual Mode" else "Normal usage"
                    3 -> if (!isAuto) "Manual Mode" else "Battery saver active"
                    else -> ""
                }

                // Sidepanel auto-show / auto-stop on game enter/exit
                if (resolvedMode == 1 && !pkg.isNullOrBlank()) {
                    ZXSidePanelService.show(context, pkg, appLabel)
                } else if (resolvedMode != 1) {
                    ZXSidePanelService.stop(context)
                }

                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val cfg = ConfigUtils.load(forceRootReload = true)
                        if (cfg.profileNotifications) {
                            postProfileNotification(
                                context = context,
                                title = title,
                                message = message,
                                chrono = resolvedMode == 1
                            )
                        } else {
                            cancelProfileNotification(context)
                        }

                        // Toast ONLY on automatic profile switch when show_toast is enabled
                        if (isAuto && cfg.showToast) {
                            val toastText = if (resolvedMode == 1 && !appLabel.isNullOrBlank()) {
                                "AZenith: $title ($appLabel)"
                            } else {
                                "AZenith: $title"
                            }
                            Handler(Looper.getMainLooper()).post {
                                Toast.makeText(context.applicationContext, toastText, Toast.LENGTH_SHORT).show()
                            }
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            ACTION_RESHOW_PROFILE -> {
                val title = intent.getStringExtra("notifytitle") ?: return
                val message = intent.getStringExtra("notifytext") ?: ""
                val chrono = intent.getBooleanExtra("chrono_bool", false)
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        delay(3000)
                        if (ConfigUtils.load(forceRootReload = true).profileNotifications) {
                            postProfileNotification(context, title, message, chrono)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
