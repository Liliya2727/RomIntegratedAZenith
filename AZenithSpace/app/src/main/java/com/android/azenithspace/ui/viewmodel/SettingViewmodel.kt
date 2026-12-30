package com.android.azenithspace.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android.azenithspace.ipc.RomAZenithClient
import com.android.azenithspace.ui.util.ConfigUtils
import com.android.azenithspace.ui.util.SoundEffectsState
import com.android.azenithspace.ui.util.TapHapticState
import com.android.azenithspace.ui.util.fireConfirmHaptic
import com.android.azenithspace.ui.util.isSoundEffectsEnabled
import com.android.azenithspace.ui.util.isTapHapticEnabled
import com.android.azenithspace.ui.util.setSoundEffectsEnabled
import com.android.azenithspace.ui.util.setTapHapticEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SettingsUiState(
    val disableTweak: Boolean = false,
    val stateToast: Boolean = false,
    val tapHaptic: Boolean = true,
    val autoMode: Boolean = false,
    val debugMode: Boolean = false,
    val profileTimeout: Boolean = false,
    val profileNotifications: Boolean = false,
    val soundEffects: Boolean = true,
    val isLoaded: Boolean = false
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        loadProps()
        observeAutoModeBus()
    }

    private fun observeAutoModeBus() {
        viewModelScope.launch {
            AutoModeBus.changes.collect { state ->
                val disableAuto = state != "1"
                _uiState.value = _uiState.value.copy(autoMode = disableAuto)
            }
        }
    }

    private fun loadProps() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = ConfigUtils.load(forceRootReload = true)
            val tapHaptic = isTapHapticEnabled(getApplication())
            val soundEffects = isSoundEffectsEnabled(getApplication())

            TapHapticState.enabled.value = tapHaptic
            SoundEffectsState.enabled.value = soundEffects
            _uiState.value = SettingsUiState(
                disableTweak = cfg.disableTweak,
                stateToast = cfg.showToast,
                tapHaptic = tapHaptic,
                autoMode = !cfg.autoMode,
                debugMode = cfg.debugMode,
                profileTimeout = cfg.dropForeground,
                profileNotifications = cfg.profileNotifications,
                soundEffects = soundEffects,
                isLoaded = true
            )
        }
    }

    fun setSoundEffects(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(soundEffects = enabled)
        setSoundEffectsEnabled(getApplication(), enabled)
    }

    fun setTapHaptic(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(tapHaptic = enabled)
        setTapHapticEnabled(getApplication(), enabled)
    }

    fun onTapHapticToggle(enabled: Boolean) {
        if (enabled) fireConfirmHaptic(getApplication())
        else TapHapticState.suppressTap = true
        setTapHaptic(enabled)
    }

    fun setProfileNotifications(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(profileNotifications = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("profile_notifications", enabled)
        }
    }

    fun setShowToast(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(stateToast = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("show_toast", enabled)
        }
    }

    fun setAutoMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoMode = enabled)
        val state = if (enabled) "0" else "1"
        AutoModeBus.notify(state)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("auto_mode", !enabled)
            RomAZenithClient.setAutoMode(!enabled)
        }
    }

    fun setDebugMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(debugMode = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("debug_mode", enabled)
        }
    }

    fun setDisableTweak(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(disableTweak = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("disable_tweak", enabled)
        }
    }

    fun setProfileTimeout(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(profileTimeout = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ConfigUtils.setBool("drop_foreground", enabled)
        }
    }
}
