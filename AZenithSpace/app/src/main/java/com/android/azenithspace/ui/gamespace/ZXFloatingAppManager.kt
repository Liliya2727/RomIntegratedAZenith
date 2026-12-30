package com.android.azenithspace.ui.gamespace

import android.content.Context
import android.content.Intent
import android.view.WindowManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope

/**
 * Lightweight non-root replacement for virtual-display floating apps in ROM-integrated mode.
 * Launches the target app via standard Android launch intent.
 */
class ZXFloatingAppManager(
    private val context: Context,
    private val windowManager: WindowManager,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModelStoreOwner: ViewModelStoreOwner,
    private val savedStateRegistryOwner: SavedStateRegistryOwner,
    private val scope: CoroutineScope,
    private val checkRootGranted: () -> Boolean = { false },
    private val resolveAppIcon: (String) -> ImageBitmap? = { null }
) {
    data class Session(val packageName: String)

    val sessions: List<Session> = emptyList()
    var isHostForegroundPackage: ((String) -> Boolean)? = null
    private var overlaysHidden = false

    fun prebindRootServiceIfPossible() {}

    fun openFloatingApp(packageName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        runCatching { context.startActivity(intent) }
    }

    fun isPackageHosted(packageName: String): Boolean = false

    fun isOverlaysHidden(): Boolean = overlaysHidden

    fun setOverlaysHidden(hidden: Boolean) {
        overlaysHidden = hidden
    }

    fun onConfigurationChanged() {}

    fun destroyAllSessions() {}
}
