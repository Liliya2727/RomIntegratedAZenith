package com.android.azenithspace.ui.viewmodel

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Parcelable
import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.azenithspace.R
import com.android.azenithspace.ipc.RomAZenithClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import java.text.Collator
import java.util.Locale

class ApplistViewmodel : ViewModel() {

    companion object {
        private const val MIN_REFRESH_VISIBLE_MS = 1000L
        private val appsLock = Any()
        var apps by mutableStateOf<List<AppInfo>>(emptyList())

        @JvmStatic
        fun getAppIconDrawable(context: Context, packageName: String): Drawable? {
            val appList = synchronized(appsLock) { apps }
            val appDetail = appList.find { it.packageName == packageName }
            return appDetail?.packageInfo?.applicationInfo?.loadIcon(context.packageManager)
        }
    }

    @Parcelize
    data class AppInfo(
        val label: String,
        val packageInfo: PackageInfo,
        val isRecommended: Boolean = false,
        var isEnabledInConfig: Boolean = false
    ) : Parcelable {
        val packageName: String get() = packageInfo.packageName
        val isSystem: Boolean get() = (packageInfo.applicationInfo?.flags?.and(ApplicationInfo.FLAG_SYSTEM) != 0)
        val uid: Int get() = packageInfo.applicationInfo?.uid ?: 0

        @IgnoredOnParcel
        internal val searchLabel: String = label.lowercase(Locale.getDefault())
        @IgnoredOnParcel
        internal val searchPackage: String = packageName.lowercase(Locale.getDefault())
    }

    var isRefreshing by mutableStateOf(false)

    enum class SystemFilter { SHOW_ALL, ONLY_SYSTEM, HIDE_SYSTEM }

    var systemFilter by mutableStateOf(SystemFilter.HIDE_SYSTEM)
    var filterGames by mutableStateOf(false)
    var filterEnabled by mutableStateOf(false)
    var filterDisabled by mutableStateOf(false)

    val activeFilterCount: Int
        get() = (if (filterGames) 1 else 0) +
            (if (filterEnabled) 1 else 0) +
            (if (filterDisabled) 1 else 0) +
            (if (systemFilter != SystemFilter.HIDE_SYSTEM) 1 else 0)

    fun resetFilters() {
        filterGames = false
        filterEnabled = false
        filterDisabled = false
        systemFilter = SystemFilter.HIDE_SYSTEM
    }

    var searchTextFieldValue by mutableStateOf(TextFieldValue(""))
        private set

    private val searchQueryString: String get() = searchTextFieldValue.text
    val searchQuery: String get() = searchTextFieldValue.text

    fun updateSearch(newValue: TextFieldValue) {
        searchTextFieldValue = newValue
    }

    fun clearSearch() {
        searchTextFieldValue = TextFieldValue("")
    }

    private fun matchesFilters(
        app: AppInfo,
        query: String,
        games: Boolean,
        enabled: Boolean,
        disabled: Boolean,
        system: SystemFilter,
    ): Boolean {
        if (!(app.searchLabel.contains(query) || app.searchPackage.contains(query))) return false
        if (games && !app.isRecommended) return false
        val serviceOk = (!enabled && !disabled) ||
            (enabled && app.isEnabledInConfig) ||
            (disabled && !app.isEnabledInConfig)
        if (!serviceOk) return false
        return when (system) {
            SystemFilter.SHOW_ALL -> true
            SystemFilter.ONLY_SYSTEM -> app.isSystem
            SystemFilter.HIDE_SYSTEM -> !app.isSystem
        }
    }

    val filteredApps by derivedStateOf {
        val query = searchQueryString.lowercase(Locale.getDefault())
        synchronized(appsLock) {
            apps.filter {
                matchesFilters(it, query, filterGames, filterEnabled, filterDisabled, systemFilter)
            }.sortedWith(appComparator)
        }
    }

    fun countIf(
        games: Boolean = filterGames,
        enabled: Boolean = filterEnabled,
        disabled: Boolean = filterDisabled,
        system: SystemFilter = systemFilter,
    ): Int {
        val query = searchQueryString.lowercase(Locale.getDefault())
        return synchronized(appsLock) {
            apps.count { matchesFilters(it, query, games, enabled, disabled, system) }
        }
    }

    private val appComparator: Comparator<AppInfo> = run {
        val collator = Collator.getInstance(Locale.getDefault())
        compareByDescending<AppInfo> { it.isEnabledInConfig }
            .thenByDescending { it.isRecommended }
            .then(compareBy(collator) { it.label })
    }

    fun loadApps(context: Context, forceRefresh: Boolean = false) {
        if (!forceRefresh && apps.isNotEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            isRefreshing = true
            val refreshStarted = SystemClock.elapsedRealtime()
            val pm = context.packageManager

            val enabledList = getEnabledPackages()
            val installed = pm.getInstalledPackages(PackageManager.GET_META_DATA)

            val loadedApps = installed.map { pkg ->
                val appInfo = pkg.applicationInfo

                @Suppress("DEPRECATION")
                val isGame = appInfo != null && (
                    appInfo.category == ApplicationInfo.CATEGORY_GAME ||
                        (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                    )

                AppInfo(
                    label = appInfo?.loadLabel(pm)?.toString() ?: context.getString(R.string.status_unknown),
                    packageInfo = pkg,
                    isRecommended = isGame,
                    isEnabledInConfig = enabledList.contains(pkg.packageName)
                )
            }

            withContext(Dispatchers.Main) {
                synchronized(appsLock) {
                    apps = loadedApps
                }
                val elapsed = SystemClock.elapsedRealtime() - refreshStarted
                val remaining = MIN_REFRESH_VISIBLE_MS - elapsed
                if (remaining > 0) delay(remaining)
                isRefreshing = false
            }
        }
    }

    fun refreshAppConfigStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val enabledList = getEnabledPackages()
            synchronized(appsLock) {
                apps = apps.map { it.copy(isEnabledInConfig = enabledList.contains(it.packageName)) }
            }
        }
    }

    private fun getEnabledPackages(): Set<String> {
        return RomAZenithClient.getGameList().toSet()
    }
}
