/*
 * Copyright (C) 2026-2027 Zexshia
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.android.azenithspace.ui.gamespace.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.util.Log
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVerticalCircle
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.ThermostatAuto
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WebStories
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fox2code.androidansi.ktx.parseAsAnsiAnnotatedString
import com.android.azenithspace.ipc.RomAZenithClient
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.android.azenithspace.R
import androidx.compose.material3.HorizontalDivider
import com.android.azenithspace.ui.component.DialogSpec
import com.android.azenithspace.ui.component.GamepadInput
import com.android.azenithspace.ui.component.LocalGamepadFocusEnabled
import com.android.azenithspace.ui.component.RegisterGamepadActions
import com.android.azenithspace.ui.component.ZenithSlider
import com.android.azenithspace.ui.component.formatRendererLabel
import com.android.azenithspace.ui.component.gamepadFocusOutline
import com.android.azenithspace.ui.component.gamepadKeyWatch
import com.android.azenithspace.ui.gamespace.AdaptiveSettingsGrid
import com.android.azenithspace.ui.gamespace.GameSpaceDialog
import com.android.azenithspace.ui.gamespace.GameSpaceInputSource
import com.android.azenithspace.ui.gamespace.GameSpaceOverlayState
import com.android.azenithspace.ui.gamespace.SettingsActionCard
import com.android.azenithspace.ui.gamespace.SettingsSwitchCard
import com.android.azenithspace.ui.component.ZXDropDownMenu
import com.android.azenithspace.ui.component.rememberZXDropDownState
import com.android.azenithspace.ui.gamespace.springPressBounce
import com.android.azenithspace.ui.component.zxDropDownAnchor
import com.android.azenithspace.ui.subscreens.ColorPreset
import com.android.azenithspace.ui.subscreens.ColorSliderItem
import com.android.azenithspace.ui.util.AudioUtil
import com.android.azenithspace.ui.util.DebugUtils
import com.android.azenithspace.ui.util.ConfigUtils
import com.android.azenithspace.ui.util.RebootManager
import com.android.azenithspace.ui.util.getChipsetVendor
import com.android.azenithspace.ui.util.getSupportedRefreshRatesPicker
import com.android.azenithspace.ui.util.isMultiRefreshRateSupported
import com.android.azenithspace.ui.viewmodel.AutoModeBus
import com.android.azenithspace.ui.viewmodel.TweakViewModel

internal enum class TweaksSubTab {
    Main,
    BypassCharging,
    Governors,
    Preferenced,
    FpsGo,
    DisplayColor
}

private const val MAX_BYPASS_LOG_LINES = 1500

private val blockLargeCorner = 22.dp
private val blockSmallCorner = 4.dp

private val blockTopShape = RoundedCornerShape(
    topStart = blockLargeCorner,
    topEnd = blockLargeCorner,
    bottomStart = blockSmallCorner,
    bottomEnd = blockSmallCorner
)
private val blockMiddleShape = RoundedCornerShape(blockSmallCorner)
private val blockBottomShape = RoundedCornerShape(
    topStart = blockSmallCorner,
    topEnd = blockSmallCorner,
    bottomStart = blockLargeCorner,
    bottomEnd = blockLargeCorner
)
private val blockSingleShape = RoundedCornerShape(blockLargeCorner)

@Composable
internal fun ZXGameSpaceSettingsTweaks(
    profile: String = "",
    profileValue: String = "",
    refreshHz: Int = 0,
    onApplyProfile: (String) -> Unit = {},
    tweakViewModel: TweakViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    SettingsTweaksPane(
        profile = profile,
        profileValue = profileValue,
        refreshHz = refreshHz,
        onApplyProfile = onApplyProfile,
        tweakViewModel = tweakViewModel,
        modifier = modifier
    )
}

@Composable
internal fun SettingsTweaksPane(
    profile: String = "",
    profileValue: String = "",
    refreshHz: Int = 0,
    onApplyProfile: (String) -> Unit = {},
    tweakViewModel: TweakViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var currentSubTab by remember { mutableStateOf(TweaksSubTab.Main) }
    var previousSubTab by remember { mutableStateOf(TweaksSubTab.Main) }
    val subTabCardRequesters = remember { TweaksSubTab.entries.associateWith { FocusRequester() } }
    val subTabCardAttached = remember { mutableStateMapOf<TweaksSubTab, Boolean>() }
    val subTabPaneRequesters = remember { TweaksSubTab.entries.associateWith { FocusRequester() } }
    val subTabFirstRequesters = remember { TweaksSubTab.entries.associateWith { FocusRequester() } }
    val subTabFirstAttached = remember { mutableStateMapOf<TweaksSubTab, Boolean>() }
    val subTabOverlayToken = remember { Any() }

    DisposableEffect(currentSubTab) {
        if (currentSubTab != TweaksSubTab.Main) {
            GameSpaceOverlayState.acquire(subTabOverlayToken, "Tweaks:$currentSubTab")
        }
        onDispose {
            GameSpaceOverlayState.release(subTabOverlayToken)
        }
    }

    LaunchedEffect(currentSubTab) {
        val useGamepad = GameSpaceInputSource.isGamepadLast ||
            GamepadInput.dpadMode ||
            GamepadInput.controllerConnected
        if (currentSubTab != TweaksSubTab.Main) {
            if (useGamepad) {
                GamepadInput.onDpadKey()
                val targetSubTab = currentSubTab
                val firstRequester = subTabFirstRequesters.getValue(targetSubTab)
                val paneRequester = subTabPaneRequesters.getValue(targetSubTab)
                val attached = withTimeoutOrNull(600L) {
                    snapshotFlow { subTabFirstAttached[targetSubTab] == true }.first { it }
                } == true
                var seeded = false
                if (attached) {
                    seeded = runCatching { firstRequester.requestFocus() }.getOrDefault(false)
                    if (!seeded) {
                        withTimeoutOrNull(400L) {
                            while (!seeded) {
                                withFrameNanos { }
                                seeded = runCatching { firstRequester.requestFocus() }.getOrDefault(false) ||
                                    runCatching { paneRequester.requestFocus() }.getOrDefault(false)
                            }
                        }
                    }
                } else {
                    seeded = runCatching { paneRequester.requestFocus() }.getOrDefault(false)
                }
                Log.d("PAD", "gs tweaks subTab=$targetSubTab attached=$attached seeded=$seeded")
            }
        } else if (previousSubTab != TweaksSubTab.Main) {
            val fromSubTab = previousSubTab
            if (useGamepad) {
                GamepadInput.onDpadKey()
                val originRequester = subTabCardRequesters[fromSubTab]
                val attached = withTimeoutOrNull(600L) {
                    snapshotFlow { subTabCardAttached[fromSubTab] == true }.first { it }
                } == true
                var restored = false
                if (originRequester != null && attached) {
                    restored = runCatching { originRequester.requestFocus() }.getOrDefault(false)
                    if (!restored) {
                        withTimeoutOrNull(400L) {
                            while (!restored) {
                                withFrameNanos { }
                                restored = runCatching { originRequester.requestFocus() }.getOrDefault(false)
                            }
                        }
                    }
                }
                Log.d("PAD", "gs tweaks restoreOrigin from=$fromSubTab attached=$attached restored=$restored")
            }
        }
        previousSubTab = currentSubTab
    }

    LaunchedEffect(Unit) {
        if (!tweakViewModel.isUiLoaded) {
            tweakViewModel.loadAllConfiguration(context)
        }
    }

    BackHandler(enabled = currentSubTab != TweaksSubTab.Main) {
        AudioUtil.playCancel(context)
        currentSubTab = TweaksSubTab.Main
    }

    val mainScrollState = rememberScrollState()
    AnimatedContent(
        targetState = currentSubTab,
        transitionSpec = {
            if (targetState != TweaksSubTab.Main) {
                (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn())
                    .togetherWith(slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 3 } + fadeOut())
            } else {
                (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 3 } + fadeIn())
                    .togetherWith(slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut())
            }
        },
        modifier = modifier.fillMaxSize(),
        label = "TweaksSubTabTransition"
    ) { subTab ->
        DisposableEffect(subTab) {
            onDispose {
                subTabFirstAttached.remove(subTab)
                if (subTab == TweaksSubTab.Main) {
                    subTabCardAttached.clear()
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(subTabPaneRequesters.getValue(subTab))
                .focusProperties {
                    canFocus = false
                    if (subTab != currentSubTab) {
                        onEnter = { cancelFocusChange() }
                    } else if (subTab != TweaksSubTab.Main) {
                        onExit = {
                            if (currentSubTab == subTab) {
                                cancelFocusChange()
                            }
                        }
                    }
                }
                .focusGroup()
        ) {
            when (subTab) {
                TweaksSubTab.Main -> {
                    TweaksMainSubPane(
                        scrollState = mainScrollState,
                        profile = profile,
                        profileValue = profileValue,
                        refreshHz = refreshHz,
                        onApplyProfile = onApplyProfile,
                        tweakViewModel = tweakViewModel,
                        subTabCardRequesters = subTabCardRequesters,
                        onCardPositioned = { cardTab -> subTabCardAttached[cardTab] = true },
                        onNavigateToSubTab = { target ->
                            AudioUtil.playOk(context)
                            currentSubTab = target
                        }
                    )
                }
                TweaksSubTab.BypassCharging -> {
                    BypassChargingSubPane(
                        firstFocusRequester = subTabFirstRequesters.getValue(TweaksSubTab.BypassCharging),
                        onFirstPositioned = { subTabFirstAttached[TweaksSubTab.BypassCharging] = true },
                        onBackClick = {
                            AudioUtil.playCancel(context)
                            currentSubTab = TweaksSubTab.Main
                        }
                    )
                }
                TweaksSubTab.Governors -> {
                    GovernorsSubPane(
                        tweakViewModel = tweakViewModel,
                        firstFocusRequester = subTabFirstRequesters.getValue(TweaksSubTab.Governors),
                        onFirstPositioned = { subTabFirstAttached[TweaksSubTab.Governors] = true },
                        onBackClick = {
                            AudioUtil.playCancel(context)
                            currentSubTab = TweaksSubTab.Main
                        }
                    )
                }
                TweaksSubTab.Preferenced -> {
                    PreferencedTweaksSubPane(
                        firstFocusRequester = subTabFirstRequesters.getValue(TweaksSubTab.Preferenced),
                        onFirstPositioned = { subTabFirstAttached[TweaksSubTab.Preferenced] = true },
                        onBackClick = {
                            AudioUtil.playCancel(context)
                            currentSubTab = TweaksSubTab.Main
                        }
                    )
                }
                TweaksSubTab.FpsGo -> {
                    FpsGoSubPane(
                        firstFocusRequester = subTabFirstRequesters.getValue(TweaksSubTab.FpsGo),
                        onFirstPositioned = { subTabFirstAttached[TweaksSubTab.FpsGo] = true },
                        onBackClick = {
                            AudioUtil.playCancel(context)
                            currentSubTab = TweaksSubTab.Main
                        }
                    )
                }
                TweaksSubTab.DisplayColor -> {
                    DisplayColorSubPane(
                        firstFocusRequester = subTabFirstRequesters.getValue(TweaksSubTab.DisplayColor),
                        onFirstPositioned = { subTabFirstAttached[TweaksSubTab.DisplayColor] = true },
                        onBackClick = {
                            AudioUtil.playCancel(context)
                            currentSubTab = TweaksSubTab.Main
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TweaksMainSubPane(
    profile: String,
    profileValue: String,
    refreshHz: Int,
    onApplyProfile: (String) -> Unit,
    tweakViewModel: TweakViewModel,
    subTabCardRequesters: Map<TweaksSubTab, FocusRequester>,
    onCardPositioned: (TweaksSubTab) -> Unit,
    onNavigateToSubTab: (TweaksSubTab) -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    com.android.azenithspace.ui.component.RegisterGamepadActions(columnScrollState = scrollState)

    val refreshRateDropDown = rememberZXDropDownState()
    val rendererDropDown = rememberZXDropDownState()

    val supportedHz = remember(context) {
        getSupportedRefreshRatesPicker(context)
            .mapNotNull { it.trim().toIntOrNull() }
            .distinct()
            .sorted()
    }
    val displayManager = remember(context) {
        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    }
    val readActiveHz: () -> Int = {
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val raw = display?.mode?.refreshRate ?: display?.refreshRate ?: 0f
        if (raw > 0f) {
            val rounded = kotlin.math.round(raw).toInt()
            supportedHz.minByOrNull { kotlin.math.abs(it - rounded) } ?: rounded
        } else {
            tweakViewModel.currentRefreshRate ?: refreshHz
        }
    }
    var liveRefreshHz by remember(context) { mutableStateOf(readActiveHz()) }

    DisposableEffect(displayManager) {
        if (displayManager == null) return@DisposableEffect onDispose {}
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    val hz = readActiveHz()
                    liveRefreshHz = hz
                    if (tweakViewModel.currentRefreshRate != hz) {
                        tweakViewModel.currentRefreshRate = hz
                    }
                }
            }
        }
        displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { runCatching { displayManager.unregisterDisplayListener(listener) } }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val hz = readActiveHz()
            if (liveRefreshHz != hz) liveRefreshHz = hz
            if (tweakViewModel.currentRefreshRate != hz) {
                tweakViewModel.currentRefreshRate = hz
            }
            kotlinx.coroutines.delay(1500L)
        }
    }

    var isFullModeEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        isFullModeEnabled = withContext(Dispatchers.IO) {
            DebugUtils.isFullModeEnabled()
        }
    }

    val socVendor = remember { getChipsetVendor(context) }
    val isMediaTek = socVendor == "mediatek"

    val bypassEnabled by produceState(false) {
        value = withContext(Dispatchers.IO) {
            ConfigUtils.load().standbyChg
        }
    }

    var autoMode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            autoMode = if (ConfigUtils.load().autoMode) "1" else "0"
        }
    }
    LaunchedEffect(Unit) {
        RomAZenithClient.observeAutoMode().collect { mode ->
            autoMode = mode
        }
    }
    LaunchedEffect(Unit) {
        AutoModeBus.changes.collect { mode ->
            autoMode = mode
        }
    }
    val isManualMode = autoMode == "0"

    var pendingProfileValue by remember { mutableStateOf<String?>(null) }
    var isProfileApplying by remember { mutableStateOf(false) }

    LaunchedEffect(profileValue) {
        if (pendingProfileValue != null && profileValue == pendingProfileValue) {
            delay(180)
            isProfileApplying = false
            pendingProfileValue = null
        }
    }

    LaunchedEffect(isProfileApplying) {
        if (isProfileApplying) {
            delay(4000)
            isProfileApplying = false
            pendingProfileValue = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = stringResource(R.string.nav_tweaks),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface
                )
                Text(
                    text = stringResource(R.string.gamespace_tweaks_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.82f)
                )
            }

            // --- 1. Profile Section ---
            if (!isManualMode) {
                val autoCardShape = RoundedCornerShape(22.dp)
                Surface(
                    shape = autoCardShape,
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.primaryContainer,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.sidepanel_auto_mode),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = scheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = scheme.surfaceContainerHighest
                                ) {
                                    Text(
                                        text = when (profileValue) {
                                            "1" -> stringResource(R.string.Profile_Performance)
                                            "3" -> stringResource(R.string.Profile_ECO_mode)
                                            else -> stringResource(R.string.Profile_Balanced)
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = scheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.gamespace_auto_mode_manual_hint),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.82f)
                            )
                        }
                    }
                }
            } else {
                val profiles = listOf(
                    Triple("1", R.string.Profile_Performance, R.drawable.ic_performance),
                    Triple("2", R.string.Profile_Balanced, R.drawable.ic_balanced),
                    Triple("3", R.string.Profile_ECO_mode, R.drawable.ic_eco)
                )
                val currentTarget = pendingProfileValue ?: if (profileValue.isBlank()) "2" else profileValue

                var positions by remember { mutableStateOf(mapOf<String, Pair<Float, Float>>()) }
                val currentPillPos = positions[currentTarget] ?: (0f to 0f)

                val motionScheme = MaterialTheme.motionScheme
                val pillTransition = updateTransition(
                    targetState = currentPillPos,
                    label = "GameSpaceProfilePill"
                )
                val animatedPillX by pillTransition.animateFloat(
                    transitionSpec = { motionScheme.defaultSpatialSpec() },
                    label = "ProfilePillX"
                ) { it.first }
                val animatedPillWidth by pillTransition.animateFloat(
                    transitionSpec = { motionScheme.defaultSpatialSpec() },
                    label = "ProfilePillWidth"
                ) { it.second }

                val containerShape = RoundedCornerShape(22.dp)
                val pillItemShape = RoundedCornerShape(18.dp)

                Surface(
                    shape = containerShape,
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                        ) {
                            if (animatedPillWidth > 0f) {
                                Surface(
                                    shape = pillItemShape,
                                    color = scheme.primaryContainer,
                                    modifier = Modifier
                                        .offset { IntOffset(animatedPillX.roundToInt(), 0) }
                                        .width(with(density) { animatedPillWidth.toDp() })
                                        .fillMaxHeight()
                                ) {}
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                profiles.forEach { (value, labelRes, iconRes) ->
                                    val isTarget = currentTarget == value
                                    val isApplyingThis = isProfileApplying && pendingProfileValue == value

                                    val iconScale by animateFloatAsState(
                                        targetValue = if (isTarget) 1.08f else 1f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        ),
                                        label = "ProfileIconScale"
                                    )

                                    val selectProfile = {
                                        if (!isProfileApplying && currentTarget != value) {
                                            AudioUtil.playOk(context)
                                            pendingProfileValue = value
                                            isProfileApplying = true
                                            onApplyProfile(value)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .onGloballyPositioned { coordinates ->
                                                val parentX = coordinates.positionInParent().x
                                                val width = coordinates.size.width.toFloat()
                                                if (positions[value]?.first != parentX || positions[value]?.second != width) {
                                                    positions = positions + (value to (parentX to width))
                                                }
                                            }
                                            .gamepadFocusOutline(
                                                shape = pillItemShape,
                                                register = true,
                                                onActivate = selectProfile
                                            )
                                            .clip(pillItemShape)
                                            .springPressBounce(pressedScale = 0.95f)
                                            .focusProperties { canFocus = false }
                                            .clickable(onClick = selectProfile),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            if (isApplyingThis) {
                                                LoadingIndicator(
                                                    color = if (isTarget) scheme.onPrimaryContainer else scheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            } else {
                                                Icon(
                                                    painter = painterResource(iconRes),
                                                    contentDescription = null,
                                                    tint = if (isTarget) scheme.onPrimaryContainer else scheme.primary,
                                                    modifier = Modifier
                                                        .size(20.dp)
                                                        .graphicsLayer {
                                                            scaleX = iconScale
                                                            scaleY = iconScale
                                                        }
                                                )
                                            }
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (isTarget) scheme.onPrimaryContainer else scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(start = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = isProfileApplying,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Row(
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LoadingIndicator(
                                    color = scheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                val pendingProfileName = when (pendingProfileValue) {
                                    "1" -> stringResource(R.string.Profile_Performance)
                                    "3" -> stringResource(R.string.Profile_ECO_mode)
                                    else -> stringResource(R.string.Profile_Balanced)
                                }
                                Text(
                                    text = stringResource(R.string.gamespace_applying_profile, pendingProfileName),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // --- 2. Quick Optimizations ---
            TweaksSectionHeader(stringResource(R.string.section_performance))

            val cards = mutableListOf<@Composable () -> Unit>()
            cards.add {
                SettingsSwitchCard(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.perf_lite_mode),
                    summary = stringResource(R.string.perf_lite_mode_desc),
                    checked = tweakViewModel.liteState ?: false,
                    onCheckedChange = { tweakViewModel.updateLiteMode(it) }
                )
            }
            cards.add {
                SettingsSwitchCard(
                    icon = Icons.Rounded.RocketLaunch,
                    title = stringResource(R.string.game_preload),
                    summary = stringResource(R.string.game_preload_desc),
                    checked = tweakViewModel.preloadState ?: false,
                    onCheckedChange = { tweakViewModel.updatePreloadMode(it) }
                )
            }
            cards.add {
                SettingsSwitchCard(
                    icon = Icons.Rounded.DoNotDisturbOn,
                    title = stringResource(R.string.dnd_mode_gaming),
                    summary = stringResource(R.string.dnd_mode_gaming_desc),
                    checked = tweakViewModel.dndState ?: false,
                    onCheckedChange = { tweakViewModel.updateDndMode(it) }
                )
            }
            if (isFullModeEnabled) {
                cards.add {
                    SettingsSwitchCard(
                        icon = Icons.Rounded.ContentCut,
                        title = stringResource(R.string.trim_filesystem),
                        summary = stringResource(R.string.trim_filesystem_desc),
                        checked = tweakViewModel.fstrimState ?: false,
                        onCheckedChange = { tweakViewModel.updateFstrim(it) }
                    )
                }
                cards.add {
                    SettingsSwitchCard(
                        icon = Icons.Rounded.CleaningServices,
                        title = stringResource(R.string.memory_killer),
                        summary = stringResource(R.string.memory_killer_desc),
                        checked = tweakViewModel.memKillerState ?: false,
                        onCheckedChange = { tweakViewModel.updateMemoryKiller(it) }
                    )
                }
            }
            // ThermalCore is deferred to Phase 6 (optional) in ROM-integrated mode.
            if (isFullModeEnabled) {
                cards.add {
                    SettingsSwitchCard(
                        icon = Icons.Rounded.SwapVerticalCircle,
                        title = stringResource(R.string.app_priority_control),
                        summary = stringResource(R.string.app_priority_control_desc),
                        checked = tweakViewModel.appPriorState ?: false,
                        onCheckedChange = { tweakViewModel.updateAppPriority(it) }
                    )
                }
            }

            AdaptiveSettingsGrid(
                items = cards,
                minColumnWidth = 340.dp,
                spacing = 10.dp
            )

            SettingsActionCard(
                icon = Icons.Rounded.Tune,
                title = stringResource(R.string.gov_settings),
                summary = stringResource(R.string.gov_settingsdesc),
                onClick = { onNavigateToSubTab(TweaksSubTab.Governors) },
                focusRequester = subTabCardRequesters[TweaksSubTab.Governors],
                onPositioned = { onCardPositioned(TweaksSubTab.Governors) }
            )

            // --- 3. Display & Rendering Subsystems ---
            TweaksSectionHeader("Display & Rendering")

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(blockLargeCorner)),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val isMultiRefreshRate = remember(context) { isMultiRefreshRateSupported(context) }
                val currentRrVal = liveRefreshHz.takeIf { it > 0 } ?: tweakViewModel.currentRefreshRate ?: refreshHz
                val rrSummary = if (isMultiRefreshRate) {
                    stringResource(R.string.refreshrates_desc)
                } else {
                    if (currentRrVal > 0) "Only $currentRrVal Hz supported on this display"
                    else "Single refresh rate display"
                }
                SettingsActionCard(
                    icon = Icons.Rounded.WebStories,
                    title = stringResource(R.string.refreshrates),
                    summary = rrSummary,
                    trailingBadge = "$currentRrVal Hz",
                    isLoading = tweakViewModel.isRefreshRateLoading,
                    enabled = isMultiRefreshRate,
                    onClick = { if (isMultiRefreshRate) refreshRateDropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(refreshRateDropDown),
                    shape = blockTopShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.SettingsSuggest,
                    title = stringResource(R.string.renderengine),
                    summary = stringResource(R.string.gamespace_renderer_hwui_desc),
                    trailingBadge = formatRendererLabel(context, tweakViewModel.currentRenderer ?: "default"),
                    isLoading = tweakViewModel.isRendererLoading,
                    onClick = { rendererDropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(rendererDropDown),
                    shape = blockMiddleShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Palette,
                    title = stringResource(R.string.color_scheme),
                    summary = stringResource(R.string.gamespace_color_calibration_desc),
                    trailingBadge = "KCAL",
                    onClick = { onNavigateToSubTab(TweaksSubTab.DisplayColor) },
                    focusRequester = subTabCardRequesters[TweaksSubTab.DisplayColor],
                    onPositioned = { onCardPositioned(TweaksSubTab.DisplayColor) },
                    shape = blockBottomShape
                )
            }

            // --- 4. Advanced Hardware Subsystems ---
            TweaksSectionHeader(stringResource(R.string.section_addons))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(blockLargeCorner)),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // Bypass Charging is deferred to Phase 6 in ROM-integrated mode.

                SettingsActionCard(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.prefs),
                    summary = stringResource(R.string.prefsdesc),
                    onClick = { onNavigateToSubTab(TweaksSubTab.Preferenced) },
                    focusRequester = subTabCardRequesters[TweaksSubTab.Preferenced],
                    onPositioned = { onCardPositioned(TweaksSubTab.Preferenced) },
                    shape = if (isMediaTek) blockMiddleShape else blockBottomShape
                )

                if (isMediaTek) {
                    SettingsActionCard(
                        icon = Icons.Rounded.Speed,
                        title = stringResource(R.string.str_fpsgo_settings),
                        summary = stringResource(R.string.str_fpsgo_desc),
                        trailingBadge = "MediaTek",
                        onClick = { onNavigateToSubTab(TweaksSubTab.FpsGo) },
                        focusRequester = subTabCardRequesters[TweaksSubTab.FpsGo],
                        onPositioned = { onCardPositioned(TweaksSubTab.FpsGo) },
                        shape = blockBottomShape
                    )
                }
            }
        }

        val refreshRates = remember(context) { getSupportedRefreshRatesPicker(context) }
        val currentRateStr = (liveRefreshHz.takeIf { it > 0 } ?: tweakViewModel.currentRefreshRate ?: refreshHz).toString()
        ZXDropDownMenu(
            state = refreshRateDropDown,
            options = refreshRates,
            selectedOption = refreshRates.firstOrNull { it.equals(currentRateStr, ignoreCase = true) },
            onOptionSelected = { rate -> tweakViewModel.executeSetRefreshRates(rate, context) },
            optionLabel = { context.getString(R.string.refresh_rate_format, it) }
        )

        val rendererOptions = remember(context) {
            val supportsThreaded = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
            buildList {
                add(context.getString(R.string.Renderer_Default) to "default")
                add(context.getString(R.string.renderer_skia_vk) to "skiavk")
                if (supportsThreaded) {
                    add(context.getString(R.string.renderer_skia_vk_threaded) to "skiavkthreaded")
                }
                add(context.getString(R.string.renderer_skiagl) to "skiagl")
                if (supportsThreaded) {
                    add(context.getString(R.string.renderer_skiagl_threaded) to "skiaglthreaded")
                }
            }
        }
        val currentRenderer = tweakViewModel.currentRenderer ?: "default"
        ZXDropDownMenu(
            state = rendererDropDown,
            options = rendererOptions,
            selectedOption = rendererOptions.firstOrNull { it.second.equals(currentRenderer, ignoreCase = true) },
            onOptionSelected = { (_, reason) -> tweakViewModel.executeSetRenderer(reason, context) },
            optionLabel = { it.first }
        )
    }
}

// ---------------------------------------------------------------------------
// Subpane 1: Bypass Charging (deferred to Phase 6)
// ---------------------------------------------------------------------------
@Composable
private fun BypassChargingSubPane(
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TweaksSubTabHeader(
            title = stringResource(R.string.bcharging),
            subtitle = stringResource(R.string.bcharging_desc),
            onBackClick = onBackClick,
            backFocusRequester = firstFocusRequester,
            onBackPositioned = onFirstPositioned
        )
    }
}

// ---------------------------------------------------------------------------
// Subpane 2: Governors & Schedulers
// ---------------------------------------------------------------------------
@Composable
private fun GovernorsSubPane(
    tweakViewModel: TweakViewModel,
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    RegisterGamepadActions(columnScrollState = scrollState)

    val defaultGovDropDown = rememberZXDropDownState()
    val performanceGovDropDown = rememberZXDropDownState()
    val powersaveGovDropDown = rememberZXDropDownState()
    val balancedIODropDown = rememberZXDropDownState()
    val performanceIODropDown = rememberZXDropDownState()
    val powersaveIODropDown = rememberZXDropDownState()
    val balancedMaliDropDown = rememberZXDropDownState()
    val performanceMaliDropDown = rememberZXDropDownState()
    val powersaveMaliDropDown = rememberZXDropDownState()

    val govs = tweakViewModel.availableGovernors ?: emptyList()
    val ioScheds = tweakViewModel.availableIOSchedulers ?: emptyList()
    val maliGovs = tweakViewModel.availableMaliGovernors ?: emptyList()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TweaksSubTabHeader(
                title = stringResource(R.string.gov_settings),
                subtitle = stringResource(R.string.gamespace_governor_subtitle),
                onBackClick = onBackClick
            )

            // --- CPU Scaling Section ---
            TweaksSectionHeader(stringResource(R.string.default_cpu_gov))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(blockLargeCorner)),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FreqOffsetSliderCard(
                    initialIndex = tweakViewModel.freqOffsetIndex ?: 0f,
                    labels = tweakViewModel.offsetLabels,
                    onSaved = { tweakViewModel.saveFreqOffset(it) },
                    sliderFocusRequester = firstFocusRequester,
                    onSliderPositioned = onFirstPositioned,
                    shape = blockTopShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.default_cpu_gov),
                    summary = stringResource(R.string.default_cpu_gov_desc),
                    trailingBadge = tweakViewModel.defaultGovIndex?.let { govs.getOrNull(it) } ?: "Auto",
                    onClick = { if (govs.isNotEmpty()) defaultGovDropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(defaultGovDropDown),
                    shape = blockMiddleShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.performance_cpu_gov),
                    summary = stringResource(R.string.performance_cpu_gov_desc),
                    trailingBadge = tweakViewModel.performanceGovIndex?.let { govs.getOrNull(it) } ?: "Auto",
                    onClick = { if (govs.isNotEmpty()) performanceGovDropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(performanceGovDropDown),
                    shape = blockMiddleShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Speed,
                    title = stringResource(R.string.powersave_cpu_gov),
                    summary = stringResource(R.string.powersave_cpu_gov_desc),
                    trailingBadge = tweakViewModel.powersaveGovIndex?.let { govs.getOrNull(it) } ?: "Auto",
                    onClick = { if (govs.isNotEmpty()) powersaveGovDropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(powersaveGovDropDown),
                    shape = blockBottomShape
                )
            }

            // --- I/O Schedulers Section ---
            TweaksSectionHeader(stringResource(R.string.io_settings))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(blockLargeCorner)),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SettingsActionCard(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.balanced_io_scheduler),
                    summary = stringResource(R.string.gamespace_io_balanced_desc),
                    trailingBadge = tweakViewModel.balancedIOIndex?.let { ioScheds.getOrNull(it) } ?: "Auto",
                    onClick = { if (ioScheds.isNotEmpty()) balancedIODropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(balancedIODropDown),
                    shape = blockTopShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Bolt,
                    title = stringResource(R.string.performance_io_scheduler),
                    summary = stringResource(R.string.gamespace_io_performance_desc),
                    trailingBadge = tweakViewModel.performanceIOIndex?.let { ioScheds.getOrNull(it) } ?: "Auto",
                    onClick = { if (ioScheds.isNotEmpty()) performanceIODropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(performanceIODropDown),
                    shape = blockMiddleShape
                )

                SettingsActionCard(
                    icon = Icons.Rounded.Speed,
                    title = stringResource(R.string.powersave_io_scheduler),
                    summary = stringResource(R.string.gamespace_io_powersave_desc),
                    trailingBadge = tweakViewModel.powersaveIOIndex?.let { ioScheds.getOrNull(it) } ?: "Auto",
                    onClick = { if (ioScheds.isNotEmpty()) powersaveIODropDown.show() },
                    modifier = Modifier.zxDropDownAnchor(powersaveIODropDown),
                    shape = blockBottomShape
                )
            }

            // --- Mali GPU Governors (If Available) ---
            if (tweakViewModel.isMaliGpuAvailable == true && maliGovs.isNotEmpty()) {
                TweaksSectionHeader("Mali GPU Governors")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(blockLargeCorner)),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    SettingsActionCard(
                        icon = Icons.Rounded.DeveloperBoard,
                        title = stringResource(R.string.balanced_mali_gov),
                        summary = stringResource(R.string.gamespace_mali_balanced_desc),
                        trailingBadge = tweakViewModel.balancedMaliGovIndex?.let { maliGovs.getOrNull(it) } ?: "Auto",
                        onClick = { balancedMaliDropDown.show() },
                        modifier = Modifier.zxDropDownAnchor(balancedMaliDropDown),
                        shape = blockTopShape
                    )

                    SettingsActionCard(
                        icon = Icons.Rounded.Bolt,
                        title = stringResource(R.string.performance_mali_gov),
                        summary = stringResource(R.string.gamespace_mali_performance_desc),
                        trailingBadge = tweakViewModel.performanceMaliGovIndex?.let { maliGovs.getOrNull(it) } ?: "Auto",
                        onClick = { performanceMaliDropDown.show() },
                        modifier = Modifier.zxDropDownAnchor(performanceMaliDropDown),
                        shape = blockMiddleShape
                    )

                    SettingsActionCard(
                        icon = Icons.Rounded.Speed,
                        title = stringResource(R.string.powersave_mali_gov),
                        summary = stringResource(R.string.gamespace_mali_powersave_desc),
                        trailingBadge = tweakViewModel.powersaveMaliGovIndex?.let { maliGovs.getOrNull(it) } ?: "Auto",
                        onClick = { powersaveMaliDropDown.show() },
                        modifier = Modifier.zxDropDownAnchor(powersaveMaliDropDown),
                        shape = blockBottomShape
                    )
                }
            }
        }

        ZXDropDownMenu(
            state = defaultGovDropDown,
            options = govs,
            selectedOption = tweakViewModel.defaultGovIndex?.let { govs.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updateDefaultGovernor(govs.indexOf(it)) }
        )
        ZXDropDownMenu(
            state = performanceGovDropDown,
            options = govs,
            selectedOption = tweakViewModel.performanceGovIndex?.let { govs.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updatePerformanceGovernor(govs.indexOf(it)) }
        )
        ZXDropDownMenu(
            state = powersaveGovDropDown,
            options = govs,
            selectedOption = tweakViewModel.powersaveGovIndex?.let { govs.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updatePowersaveGovernor(govs.indexOf(it)) }
        )
        ZXDropDownMenu(
            state = balancedIODropDown,
            options = ioScheds,
            selectedOption = tweakViewModel.balancedIOIndex?.let { ioScheds.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updateBalancedIO(ioScheds.indexOf(it)) }
        )
        ZXDropDownMenu(
            state = performanceIODropDown,
            options = ioScheds,
            selectedOption = tweakViewModel.performanceIOIndex?.let { ioScheds.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updatePerformanceIO(ioScheds.indexOf(it)) }
        )
        ZXDropDownMenu(
            state = powersaveIODropDown,
            options = ioScheds,
            selectedOption = tweakViewModel.powersaveIOIndex?.let { ioScheds.getOrNull(it) },
            onOptionSelected = { tweakViewModel.updatePowersaveIO(ioScheds.indexOf(it)) }
        )
        if (tweakViewModel.isMaliGpuAvailable == true) {
            ZXDropDownMenu(
                state = balancedMaliDropDown,
                options = maliGovs,
                selectedOption = tweakViewModel.balancedMaliGovIndex?.let { maliGovs.getOrNull(it) },
                onOptionSelected = { tweakViewModel.updateBalancedMaliGov(maliGovs.indexOf(it)) }
            )
            ZXDropDownMenu(
                state = performanceMaliDropDown,
                options = maliGovs,
                selectedOption = tweakViewModel.performanceMaliGovIndex?.let { maliGovs.getOrNull(it) },
                onOptionSelected = { tweakViewModel.updatePerformanceMaliGov(maliGovs.indexOf(it)) }
            )
            ZXDropDownMenu(
                state = powersaveMaliDropDown,
                options = maliGovs,
                selectedOption = tweakViewModel.powersaveMaliGovIndex?.let { maliGovs.getOrNull(it) },
                onOptionSelected = { tweakViewModel.updatePowersaveMaliGov(maliGovs.indexOf(it)) }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Subpane 3: Preferenced Tweaks
// ---------------------------------------------------------------------------
@Composable
private fun PreferencedTweaksSubPane(
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    RegisterGamepadActions(columnScrollState = scrollState)

    val socVendor = remember { getChipsetVendor(context) }
    val isMediaTek = socVendor == "mediatek"
    val isSnapdragon = socVendor == "qualcomm"

    var isFullModeEnabled by remember { mutableStateOf(false) }
    var schedTunes by remember { mutableStateOf(false) }
    var waltTunes by remember { mutableStateOf(false) }
    var sflState by remember { mutableStateOf(false) }
    var jitState by remember { mutableStateOf(false) }
    var disableTrace by remember { mutableStateOf(false) }
    var disableLogd by remember { mutableStateOf(false) }
    var maliSched by remember { mutableStateOf(false) }

    val revertVersion by RebootManager.revertVersion.collectAsState()

    LaunchedEffect(revertVersion) {
        RebootManager.refreshModuleFlag()
        withContext(Dispatchers.IO) {
            isFullModeEnabled = DebugUtils.isFullModeEnabled()
            val cfg = ConfigUtils.load()
            schedTunes = cfg.schedtunes
            waltTunes = cfg.walttunes
            sflState = cfg.sfl
            jitState = cfg.justintime
            disableTrace = cfg.disableTrace
            disableLogd = cfg.killLogd
            maliSched = cfg.maliSched

            RebootManager.captureBaselineOnce("pref_schedtunes", schedTunes)
            RebootManager.captureBaselineOnce("pref_walttunes", waltTunes)
            RebootManager.captureBaselineOnce("pref_SFL", sflState)
            RebootManager.captureBaselineOnce("pref_justintime", jitState)
            RebootManager.captureBaselineOnce("pref_disabletrace", disableTrace)
            RebootManager.captureBaselineOnce("pref_logd", disableLogd)
            RebootManager.captureBaselineOnce("pref_malisched", maliSched)
        }
    }

    val cards = mutableListOf<@Composable (Shape) -> Unit>()

    cards.add { shape ->
        SettingsSwitchCard(
            icon = Icons.Rounded.Tune,
            title = stringResource(R.string.sched_tunes),
            summary = stringResource(R.string.sched_tunes_desc),
            checked = schedTunes,
            focusRequester = firstFocusRequester,
            onPositioned = onFirstPositioned,
            onCheckedChange = { isChecked ->
                schedTunes = isChecked
                ConfigUtils.setBool("schedtunes", isChecked)
                RebootManager.checkAgainstBaseline("pref_schedtunes", isChecked)
                if (isChecked && waltTunes) {
                    waltTunes = false
                    ConfigUtils.setBool("walttunes", false)
                    RebootManager.checkAgainstBaseline("pref_walttunes", false)
                }
            },
            shape = shape
        )
    }

    cards.add { shape ->
        SettingsSwitchCard(
            icon = Icons.Rounded.Timeline,
            title = stringResource(R.string.walt_tunes),
            summary = if (isSnapdragon) stringResource(R.string.walt_tunes_desc) else stringResource(R.string.str_unavailable_snapdragon),
            checked = waltTunes,
            enabled = isSnapdragon,
            onCheckedChange = { isChecked ->
                waltTunes = isChecked
                ConfigUtils.setBool("walttunes", isChecked)
                RebootManager.checkAgainstBaseline("pref_walttunes", isChecked)
                if (isChecked && schedTunes) {
                    schedTunes = false
                    ConfigUtils.setBool("schedtunes", false)
                    RebootManager.checkAgainstBaseline("pref_schedtunes", false)
                }
            },
            shape = shape
        )
    }

    cards.add { shape ->
        SettingsSwitchCard(
            icon = Icons.Rounded.Layers,
            title = stringResource(R.string.sfl_latency),
            summary = stringResource(R.string.sfl_latency_desc),
            checked = sflState,
            onCheckedChange = { isChecked ->
                sflState = isChecked
                ConfigUtils.setBool("sfl", isChecked)
                RebootManager.checkAgainstBaseline("pref_SFL", isChecked)
            },
            shape = shape
        )
    }

    if (isFullModeEnabled) {
        cards.add { shape ->
            SettingsSwitchCard(
                icon = Icons.Rounded.Bolt,
                title = stringResource(R.string.jit_compilation),
                summary = stringResource(R.string.jit_compilation_desc),
                checked = jitState,
                onCheckedChange = { isChecked ->
                    jitState = isChecked
                    ConfigUtils.setBool("justintime", isChecked)
                    RebootManager.checkAgainstBaseline("pref_justintime", isChecked)
                },
                shape = shape
            )
        }

        cards.add { shape ->
            SettingsSwitchCard(
                icon = Icons.Rounded.TrackChanges,
                title = stringResource(R.string.disable_trace),
                summary = stringResource(R.string.disable_trace_desc),
                checked = disableTrace,
                onCheckedChange = { isChecked ->
                    disableTrace = isChecked
                    ConfigUtils.setBool("disable_trace", isChecked)
                    RebootManager.checkAgainstBaseline("pref_disabletrace", isChecked)
                },
                shape = shape
            )
        }

        cards.add { shape ->
            SettingsSwitchCard(
                icon = Icons.AutoMirrored.Rounded.Notes,
                title = stringResource(R.string.disable_logging),
                summary = stringResource(R.string.disable_logging_desc),
                checked = disableLogd,
                onCheckedChange = { isChecked ->
                    disableLogd = isChecked
                    ConfigUtils.setBool("kill_logd", isChecked)
                    RebootManager.checkAgainstBaseline("pref_logd", isChecked)
                },
                shape = shape
            )
        }
    }

    cards.add { shape ->
        SettingsSwitchCard(
            icon = Icons.Rounded.DeveloperBoard,
            title = stringResource(R.string.gpu_mali),
            summary = if (isMediaTek) stringResource(R.string.gpu_mali_desc) else stringResource(R.string.str_unavailable_mediatek),
            checked = maliSched,
            enabled = isMediaTek,
            onCheckedChange = { isChecked ->
                maliSched = isChecked
                ConfigUtils.setBool("mali_sched", isChecked)
                RebootManager.checkAgainstBaseline("pref_malisched", isChecked)
            },
            shape = shape
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TweaksSubTabHeader(
            title = stringResource(R.string.prefs),
            subtitle = stringResource(R.string.gamespace_advanced_tweaks_subtitle),
            onBackClick = onBackClick
        )

        TweaksSectionHeader(stringResource(R.string.section_prefstweaks))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(blockLargeCorner)),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            cards.forEachIndexed { index, cardComposable ->
                val shape = when {
                    cards.size == 1 -> RoundedCornerShape(blockLargeCorner)
                    index == 0 -> blockTopShape
                    index == cards.size - 1 -> blockBottomShape
                    else -> blockMiddleShape
                }
                cardComposable(shape)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Subpane 4: MediaTek FPSGO & GED
// ---------------------------------------------------------------------------
@Composable
private fun FpsGoSubPane(
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit
) {
    val scrollState = rememberScrollState()
    RegisterGamepadActions(columnScrollState = scrollState)

    var fpsgoState by remember { mutableStateOf(false) }
    var fpsgedState by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val cfg = ConfigUtils.load()
            fpsgoState = cfg.useFpsgo
            fpsgedState = cfg.fpsged
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TweaksSubTabHeader(
            title = stringResource(R.string.str_fpsgo_settings),
            subtitle = stringResource(R.string.gamespace_fpsgo_driver_desc),
            onBackClick = onBackClick
        )

        TweaksSectionHeader("Engine & Governor")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(blockLargeCorner)),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SettingsSwitchCard(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.str_use_fpsgo_title),
                summary = stringResource(R.string.str_use_fpsgo_summary),
                checked = fpsgoState,
                focusRequester = firstFocusRequester,
                onPositioned = onFirstPositioned,
                onCheckedChange = { isChecked ->
                    fpsgoState = isChecked
                    ConfigUtils.setBool("use_fpsgo", isChecked)
                },
                shape = blockTopShape
            )

            SettingsSwitchCard(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.fpsgo_ged),
                summary = stringResource(R.string.fpsgo_ged_desc),
                checked = fpsgedState,
                onCheckedChange = { isChecked ->
                    fpsgedState = isChecked
                    ConfigUtils.setBool("fpsged", isChecked)
                },
                shape = blockBottomShape
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Subpane 5: Display Color Calibration
// ---------------------------------------------------------------------------
@Composable
private fun DisplayColorSubPane(
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()
    RegisterGamepadActions(columnScrollState = scrollState)

    var redVal by remember { mutableFloatStateOf(1000f) }
    var greenVal by remember { mutableFloatStateOf(1000f) }
    var blueVal by remember { mutableFloatStateOf(1000f) }
    var satVal by remember { mutableFloatStateOf(1000f) }
    var selectedPreset by remember { mutableStateOf<ColorPreset?>(ColorPreset.DEFAULT) }

    val matchingPreset = remember(redVal, greenVal, blueVal, satVal) {
        ColorPreset.entries.firstOrNull { preset ->
            preset != ColorPreset.CUSTOM &&
            preset.r == redVal && preset.g == greenVal && preset.b == blueVal && preset.s == satVal
        }
    }

    val isCustomMode = selectedPreset == ColorPreset.CUSTOM || matchingPreset == null

    // Each slider frame used to fork a root `service call SurfaceFlinger`.
    // Debounce so a drag results in one call once the value settles, instead
    // of one shell process per recomposition.
    val applyScope = rememberCoroutineScope()
    var rgbJob by remember { mutableStateOf<Job?>(null) }
    var satJob by remember { mutableStateOf<Job?>(null) }

    val applyRGB = { r: Float, g: Float, b: Float ->
        rgbJob?.cancel()
        rgbJob = applyScope.launch(Dispatchers.IO) {
            delay(80)
            ConfigUtils.set("scheme_config", "${r.toInt()} ${g.toInt()} ${b.toInt()} ${satVal.toInt()}")
        }
    }

    val applySat = { s: Float ->
        satJob?.cancel()
        satJob = applyScope.launch(Dispatchers.IO) {
            delay(80)
            ConfigUtils.set("scheme_config", "${redVal.toInt()} ${greenVal.toInt()} ${blueVal.toInt()} ${s.toInt()}")
        }
    }

    val saveToProp = {
        val config = "${redVal.toInt()} ${greenVal.toInt()} ${blueVal.toInt()} ${satVal.toInt()}"
        ConfigUtils.set("scheme_config", config)
    }

    LaunchedEffect(Unit) {
        val raw = withContext(Dispatchers.IO) {
            ConfigUtils.load().schemeConfig
        }
        if (raw.isNotEmpty()) {
            val parts = raw.split(" ").mapNotNull { it.toFloatOrNull() }
            if (parts.size >= 4) {
                redVal = parts[0]
                greenVal = parts[1]
                blueVal = parts[2]
                satVal = parts[3]
            }
        }
        selectedPreset = ColorPreset.entries.firstOrNull { preset ->
            preset != ColorPreset.CUSTOM &&
            preset.r == redVal && preset.g == greenVal && preset.b == blueVal && preset.s == satVal
        } ?: ColorPreset.CUSTOM
    }

    val onPresetSelected: (ColorPreset) -> Unit = { preset ->
        if (preset == ColorPreset.CUSTOM) {
            selectedPreset = ColorPreset.CUSTOM
        } else {
            redVal = preset.r
            greenVal = preset.g
            blueVal = preset.b
            satVal = preset.s
            applyRGB(redVal, greenVal, blueVal)
            applySat(satVal)
            saveToProp()
            selectedPreset = preset
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TweaksSubTabHeader(
            title = stringResource(R.string.color_scheme),
            subtitle = stringResource(R.string.str_adjust_and_calibrate_your_scre),
            onBackClick = onBackClick
        )

        TweaksSectionHeader(stringResource(R.string.presets))

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ColorPreset.entries.forEachIndexed { index, preset ->
                    val isSelected = (selectedPreset ?: matchingPreset) == preset
                    val presetShape = RoundedCornerShape(14.dp)
                    Surface(
                        shape = presetShape,
                        color = if (isSelected) scheme.primaryContainer else Color.Transparent,
                        contentColor = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (index == 0) {
                                    Modifier
                                        .onGloballyPositioned { onFirstPositioned() }
                                        .focusRequester(firstFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .gamepadFocusOutline(
                                shape = presetShape,
                                register = true,
                                onActivate = { onPresetSelected(preset) }
                            )
                            .clip(presetShape)
                            .focusProperties { canFocus = false }
                            .clickable { onPresetSelected(preset) }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 12.dp)
                        ) {
                            Text(
                                text = stringResource(preset.labelRes),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    }
                }
            }
        }

        TweaksSectionHeader(stringResource(R.string.color_scheme))

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                ColorSliderItem(
                    label = stringResource(R.string.color_red),
                    summary = stringResource(R.string.color_red_desc),
                    value = redVal,
                    accentColor = Color(0xFFEF5350),
                    enabled = isCustomMode,
                    onValueChange = {
                        redVal = it
                        selectedPreset = ColorPreset.CUSTOM
                        applyRGB(redVal, greenVal, blueVal)
                    },
                    onFinish = { saveToProp() }
                )
                HorizontalDivider(
                    color = scheme.outlineVariant.copy(alpha = 0.35f),
                    thickness = 1.dp
                )
                ColorSliderItem(
                    label = stringResource(R.string.color_green),
                    summary = stringResource(R.string.color_green_desc),
                    value = greenVal,
                    accentColor = Color(0xFF66BB6A),
                    enabled = isCustomMode,
                    onValueChange = {
                        greenVal = it
                        selectedPreset = ColorPreset.CUSTOM
                        applyRGB(redVal, greenVal, blueVal)
                    },
                    onFinish = { saveToProp() }
                )
                HorizontalDivider(
                    color = scheme.outlineVariant.copy(alpha = 0.35f),
                    thickness = 1.dp
                )
                ColorSliderItem(
                    label = stringResource(R.string.color_blue),
                    summary = stringResource(R.string.color_blue_desc),
                    value = blueVal,
                    accentColor = Color(0xFF42A5F5),
                    enabled = isCustomMode,
                    onValueChange = {
                        blueVal = it
                        selectedPreset = ColorPreset.CUSTOM
                        applyRGB(redVal, greenVal, blueVal)
                    },
                    onFinish = { saveToProp() }
                )
            }
        }

        TweaksSectionHeader(stringResource(R.string.color_saturation))

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth()
        ) {
            ColorSliderItem(
                label = stringResource(R.string.color_saturation),
                summary = stringResource(R.string.color_saturation_desc),
                value = satVal,
                accentColor = scheme.primary,
                enabled = isCustomMode,
                onValueChange = {
                    satVal = it
                    selectedPreset = ColorPreset.CUSTOM
                    applySat(satVal)
                },
                onFinish = { saveToProp() }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Shared Components & Dialogs
// ---------------------------------------------------------------------------
@Composable
private fun TweaksSectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        ),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun TweaksSubTabHeader(
    title: String,
    subtitle: String,
    onBackClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val backShape = CircleShape

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = backShape,
            color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
            contentColor = scheme.onSurface,
            modifier = Modifier
                .size(42.dp)
                .clip(backShape)
                .focusProperties { canFocus = false }
                .clickable(onClick = onBackClick)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FreqOffsetSliderCard(
    initialIndex: Float,
    labels: List<String>,
    onSaved: (Float) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    sliderFocusRequester: FocusRequester? = null,
    onSliderPositioned: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    var sliderValue by remember(initialIndex) { mutableFloatStateOf(initialIndex) }
    val currentIndex = sliderValue.roundToInt().coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    val displayLabel = if (labels.isNotEmpty()) labels[currentIndex] else "Disabled"

    Surface(
        shape = shape,
        color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
        contentColor = scheme.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.secondaryContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = scheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.freq_offset),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.gamespace_freq_offset_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.82f)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (currentIndex == 0) scheme.surfaceContainerHighest else scheme.primaryContainer
                ) {
                    Text(
                        text = if (currentIndex == 0) stringResource(R.string.disabled) else displayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (currentIndex == 0) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            ZenithSlider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onSaved(sliderValue) },
                valueRange = 0f..(labels.size - 1).coerceAtLeast(1).toFloat(),
                steps = (labels.size - 2).coerceAtLeast(0),
                modifier = Modifier
                    .then(if (onSliderPositioned != null) Modifier.onGloballyPositioned { onSliderPositioned() } else Modifier)
                    .then(if (sliderFocusRequester != null) Modifier.focusRequester(sliderFocusRequester) else Modifier)
            )
        }
    }
}
