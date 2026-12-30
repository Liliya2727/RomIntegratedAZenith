package com.android.azenithspace.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.azenithspace.AZenithSpaceApp
import com.android.azenithspace.ipc.RomAZenithClient
import com.android.azenithspace.ui.util.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AppSettingsViewModel : ViewModel() {
    private val jsonHandler = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    var fullConfig by mutableStateOf<Map<String, AppConfig>>(emptyMap())
        private set

    private fun storeFile(): File? =
        if (AZenithSpaceApp.isInitialized()) {
            File(AZenithSpaceApp.appContext.filesDir, "azenithApplist.json")
        } else null

    fun loadConfig() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val localMap = storeFile()?.takeIf { it.isFile }?.let { f ->
                    runCatching {
                        val content = f.readText()
                        if (content.isNotBlank()) jsonHandler.decodeFromString<Map<String, AppConfig>>(content)
                        else emptyMap()
                    }.getOrDefault(emptyMap())
                } ?: emptyMap()

                val daemonGames = RomAZenithClient.getGameList().toSet()
                val merged = LinkedHashMap<String, AppConfig>()
                for (pkg in daemonGames) {
                    val base = localMap[pkg] ?: AppConfig()
                    val kv = RomAZenithClient.getAppConfig(pkg)
                    merged[pkg] = if (kv.isEmpty()) base else base.copy(
                        perf_lite_mode = kv["perf_lite_mode"] ?: base.perf_lite_mode,
                        dnd_on_gaming = kv["dnd_on_gaming"] ?: base.dnd_on_gaming,
                        refresh_rate = kv["refresh_rate"] ?: base.refresh_rate,
                        renderer = kv["renderer"] ?: base.renderer,
                        bypass_charging = kv["bypass_charging"] ?: base.bypass_charging,
                    )
                }
                if (daemonGames.isEmpty() && localMap.isNotEmpty()) {
                    merged.putAll(localMap)
                }
                withContext(Dispatchers.Main) { fullConfig = merged }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun saveLocalAndRefresh(newMap: Map<String, AppConfig>) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val jsonString = jsonHandler.encodeToString(newMap)
                storeFile()?.let { file ->
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, "azenithApplist.json.tmp")
                    tmp.writeText(jsonString)
                    if (!tmp.renameTo(file)) {
                        file.writeText(jsonString)
                        tmp.delete()
                    }
                }
                withContext(Dispatchers.Main) { fullConfig = newMap }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun toggleMasterSwitch(packageName: String, isEnabled: Boolean) {
        val newMap = fullConfig.toMutableMap()
        if (isEnabled) {
            if (!newMap.containsKey(packageName)) {
                newMap[packageName] = AppConfig()
            }
        } else {
            newMap.remove(packageName)
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (isEnabled) RomAZenithClient.addGame(packageName)
            else RomAZenithClient.removeGame(packageName)
        }
        saveLocalAndRefresh(newMap)
    }

    fun updateSetting(packageName: String, key: String, value: String) {
        val currentAppConfig = fullConfig[packageName] ?: AppConfig()
        val updated = when (key) {
            "perf_lite_mode" -> currentAppConfig.copy(perf_lite_mode = value)
            "dnd_on_gaming" -> currentAppConfig.copy(dnd_on_gaming = value)
            "app_priority" -> currentAppConfig.copy(app_priority = value)
            "game_preload" -> currentAppConfig.copy(game_preload = value)
            "refresh_rate" -> currentAppConfig.copy(refresh_rate = value)
            "renderer" -> currentAppConfig.copy(renderer = value)
            "resolution_downscale" -> currentAppConfig.copy(
                resolution_downscale = value,
                resolution_fps = if (value == "default") "60" else currentAppConfig.resolution_fps
            )
            "resolution_fps" -> currentAppConfig.copy(resolution_fps = value)
            "bypass_charging" -> currentAppConfig.copy(bypass_charging = value)
            else -> currentAppConfig
        }
        val newMap = fullConfig.toMutableMap()
        newMap[packageName] = updated
        viewModelScope.launch(Dispatchers.IO) {
            RomAZenithClient.setAppConfig(packageName, key, value)
        }
        saveLocalAndRefresh(newMap)
    }

    fun resetOverrides(packageName: String) {
        val newMap = fullConfig.toMutableMap()
        if (newMap.containsKey(packageName)) {
            newMap[packageName] = AppConfig()
            viewModelScope.launch(Dispatchers.IO) {
                RomAZenithClient.setAppConfig(packageName, "reset", "default")
            }
            saveLocalAndRefresh(newMap)
        }
    }
}
