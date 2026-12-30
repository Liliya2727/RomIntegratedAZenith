package com.android.azenithspace.ui.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import com.android.azenithspace.ipc.RomAZenithClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

suspend fun dumpDiagnosticLogs(context: Context, saveToDownloads: Boolean): File? = withContext(Dispatchers.IO) {
    runCatching {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val targetDir = if (saveToDownloads) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            File(context.cacheDir, "logs")
        }
        targetDir.mkdirs()
        val outFile = File(targetDir, "azenithspace_diag_$ts.txt")
        val sb = StringBuilder()
        sb.appendLine("=== AZenith Space Diagnostic Dump ===")
        sb.appendLine("Timestamp: $ts")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("Daemon available: ${RomAZenithClient.isAvailable()}")
        sb.appendLine("Daemon state: ${RomAZenithClient.getState()}")
        sb.appendLine("Profile: ${RomAZenithClient.getProfile()} | AutoMode: ${RomAZenithClient.isAutoMode()}")
        sb.appendLine("Refresh rate modes: ${RomAZenithClient.getRefreshRateModes()}")
        sb.appendLine("Game list: ${RomAZenithClient.getGameList().joinToString(", ")}")
        sb.appendLine("Config: ${ConfigUtils.load(forceRootReload = true)}")
        outFile.writeText(sb.toString())
        outFile
    }.getOrNull()
}

fun getShareLogIntent(context: Context, file: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
