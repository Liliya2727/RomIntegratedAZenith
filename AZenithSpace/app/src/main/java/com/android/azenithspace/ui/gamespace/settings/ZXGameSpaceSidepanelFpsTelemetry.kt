/*
 * Copyright (C) 2026-2027 Zexshia
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.android.azenithspace.ui.gamespace.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import com.android.azenithspace.R
import com.android.azenithspace.ui.component.DialogSpec
import com.android.azenithspace.ui.component.ExpressiveList
import com.android.azenithspace.ui.component.RegisterGamepadActions
import com.android.azenithspace.ui.component.gamepadFocusOutline
import com.android.azenithspace.ui.gamespace.GameSpaceDialog
import com.android.azenithspace.ui.gamespace.SettingsActionCard
import com.android.azenithspace.ui.subscreens.SidepanelPackageIcon
import com.android.azenithspace.ui.util.FpsTelemetryRepo
import com.android.azenithspace.ui.util.TelemetryCsvDetail
import com.android.azenithspace.ui.util.TelemetryCsvSample
import com.android.azenithspace.ui.util.TelemetryPackageGroup
import com.android.azenithspace.ui.util.TelemetryRating
import com.android.azenithspace.ui.util.TelemetrySessionSummary

private enum class TelemetrySortBy { NAME, DURATION }
private enum class TelemetrySortOrder { ASCENDING, DESCENDING }

private enum class TelemetryChartTab(
    val label: String,
    val icon: ImageVector
) {
    FPS("FPS", Icons.Rounded.Speed),
    FRAMETIME("Frametime", Icons.Rounded.Timer),
    THERMAL("Thermal", Icons.Rounded.Thermostat),
    LOAD("Load", Icons.Rounded.Memory),
    POWER("Power", Icons.Rounded.Bolt)
}

private data class TelemetryChartSeries(
    val name: String,
    val values: List<Float?>,
    val color: Color,
    val dashed: Boolean = false
)

private data class TelemetryMetricTile(
    val label: String,
    val value: String,
    val unit: String? = null,
    val valueColor: Color? = null
)

@Composable
internal fun FpsTelemetrySubPane(
    firstFocusRequester: FocusRequester,
    onFirstPositioned: () -> Unit,
    onBackClick: () -> Unit,
    onSessionCountChanged: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var sessions by remember { mutableStateOf<List<TelemetrySessionSummary>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var sortBy by remember { mutableStateOf(TelemetrySortBy.NAME) }
    var sortOrder by remember { mutableStateOf(TelemetrySortOrder.DESCENDING) }
    var selectedFileBase by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            isLoading = true
            val loaded = FpsTelemetryRepo.loadAllSessions(context)
            sessions = loaded
            onSessionCountChanged(loaded.size)
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        reload()
    }

    val groupedPackages = remember(sessions, sortBy, sortOrder) {
        val groups = sessions
            .groupBy { it.pkg }
            .map { (pkg, list) ->
                val sortedSessions = when (sortBy) {
                    TelemetrySortBy.NAME -> list.sortedByDescending { it.startEpochSec }
                    TelemetrySortBy.DURATION -> {
                        if (sortOrder == TelemetrySortOrder.ASCENDING) {
                            list.sortedBy { it.durationSec }
                        } else {
                            list.sortedByDescending { it.durationSec }
                        }
                    }
                }
                TelemetryPackageGroup(
                    pkg = pkg,
                    appLabel = list.firstOrNull()?.appLabel ?: pkg,
                    sessions = sortedSessions
                )
            }

        when (sortBy) {
            TelemetrySortBy.NAME -> {
                if (sortOrder == TelemetrySortOrder.ASCENDING) {
                    groups.sortedBy { it.appLabel.lowercase(Locale.US) }
                } else {
                    groups.sortedByDescending { it.appLabel.lowercase(Locale.US) }
                }
            }
            TelemetrySortBy.DURATION -> {
                if (sortOrder == TelemetrySortOrder.ASCENDING) {
                    groups.sortedWith(
                        compareBy<TelemetryPackageGroup> { it.totalDurationSec }
                            .thenBy { it.appLabel.lowercase(Locale.US) }
                    )
                } else {
                    groups.sortedWith(
                        compareByDescending<TelemetryPackageGroup> { it.totalDurationSec }
                            .thenBy { it.appLabel.lowercase(Locale.US) }
                    )
                }
            }
        }
    }

    AnimatedContent(
        targetState = selectedFileBase,
        transitionSpec = {
            val forward = targetState != null
            if (forward) {
                (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn())
                    .togetherWith(slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 3 } + fadeOut())
            } else {
                (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 3 } + fadeIn())
                    .togetherWith(slideOutHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut())
            }
        },
        modifier = Modifier.fillMaxSize(),
        label = "FpsTelemetryListDetailTransition"
    ) { activeBase ->
        if (activeBase != null) {
            GameSpaceSidepanelFpsTelemetryDetail(
                fileBase = activeBase,
                onBackClick = { selectedFileBase = null },
                onDeleted = {
                    selectedFileBase = null
                    reload()
                }
            )
        } else {
            RegisterGamepadActions(
                columnScrollState = scrollState,
                onBack = { onBackClick(); true }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val subtitle = when {
                    isLoading -> stringResource(R.string.fps_telemetry_subtitle)
                    sessions.isEmpty() -> stringResource(R.string.fps_telemetry_subtitle)
                    sessions.size == 1 -> stringResource(R.string.fps_telemetry_session_single)
                    else -> stringResource(R.string.fps_telemetry_sessions_count, sessions.size)
                }

                SidepanelSubTabHeader(
                    title = stringResource(R.string.fps_telemetry_title),
                    subtitle = subtitle,
                    onBackClick = onBackClick
                )

                // Sort + Refresh controls bar
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryFilterPill(
                            label = stringResource(R.string.fps_telemetry_sort_name),
                            selected = sortBy == TelemetrySortBy.NAME,
                            onClick = { sortBy = TelemetrySortBy.NAME },
                            modifier = Modifier
                                .onGloballyPositioned { onFirstPositioned() }
                                .focusRequester(firstFocusRequester)
                        )
                        TelemetryFilterPill(
                            label = stringResource(R.string.fps_telemetry_sort_duration),
                            selected = sortBy == TelemetrySortBy.DURATION,
                            onClick = { sortBy = TelemetrySortBy.DURATION }
                        )
                        TelemetryFilterPill(
                            label = stringResource(
                                if (sortOrder == TelemetrySortOrder.ASCENDING) {
                                    R.string.fps_telemetry_sort_asc
                                } else {
                                    R.string.fps_telemetry_sort_desc
                                }
                            ),
                            selected = false,
                            icon = if (sortOrder == TelemetrySortOrder.ASCENDING) {
                                Icons.Rounded.ArrowUpward
                            } else {
                                Icons.Rounded.ArrowDownward
                            },
                            onClick = {
                                sortOrder = if (sortOrder == TelemetrySortOrder.ASCENDING) {
                                    TelemetrySortOrder.DESCENDING
                                } else {
                                    TelemetrySortOrder.ASCENDING
                                }
                            }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            shape = CircleShape,
                            color = scheme.surfaceContainerHighest,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .gamepadFocusOutline(CircleShape)
                                .clickable { reload() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                when {
                    isLoading -> {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp
                                )
                            }
                        }
                    }

                    groupedPackages.isEmpty() -> {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QueryStats,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp)
                                )
                                Text(
                                    text = stringResource(R.string.fps_telemetry_empty_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = scheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.fps_telemetry_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    else -> {
                        groupedPackages.forEach { group ->
                            val groupCountLabel = if (group.sessions.size == 1) {
                                stringResource(R.string.fps_telemetry_session_single)
                            } else {
                                stringResource(R.string.fps_telemetry_sessions_count, group.sessions.size)
                            }
                            ExpressiveList(
                                title = "${group.appLabel} • $groupCountLabel",
                                containerColor = scheme.surfaceContainerHigh,
                                content = group.sessions.map { session ->
                                    {
                                        TelemetrySessionRow(
                                            session = session,
                                            onClick = { selectedFileBase = session.fileBase }
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val scheme = MaterialTheme.colorScheme
    val shape = CircleShape
    Surface(
        shape = shape,
        color = if (selected) scheme.primary else scheme.surfaceContainerHighest,
        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = modifier
            .clip(shape)
            .gamepadFocusOutline(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TelemetrySessionRow(
    session: TelemetrySessionSummary,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ratingColor = ratingColorFor(session.rating)
    val ratingLabel = ratingLabelFor(session.rating)
    val timestamp = remember(session.startEpochSec) { FpsTelemetryRepo.formatTimestamp(session.startEpochSec) }
    val duration = remember(session.durationSec) { FpsTelemetryRepo.formatDuration(session.durationSec) }
    val profile = remember(session.profile) { FpsTelemetryRepo.formatProfileLabel(session.profile) }

    val metaParts = buildList {
        session.primaryFpsAvg?.let { add("$it FPS avg") }
        session.fpsLow1?.let { add(String.format(Locale.US, "1%% %.0f", it)) }
        if (session.durationSec > 0L) add(duration)
        if (profile.isNotEmpty()) add(profile)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SidepanelPackageIcon(
            packageName = session.pkg,
            fallbackIcon = Icons.Rounded.QueryStats,
            contentDescription = session.appLabel
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = timestamp.ifEmpty { session.fileBase },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    shape = CircleShape,
                    color = ratingColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = ratingLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = ratingColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (session.incomplete) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.errorContainer
                    ) {
                        Text(
                            text = stringResource(R.string.fps_telemetry_incomplete),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.onErrorContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun GameSpaceSidepanelFpsTelemetryDetail(
    fileBase: String,
    onBackClick: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var summary by remember(fileBase) { mutableStateOf<TelemetrySessionSummary?>(null) }
    var csvDetail by remember(fileBase) { mutableStateOf<TelemetryCsvDetail?>(null) }
    var isLoading by remember(fileBase) { mutableStateOf(true) }
    var selectedChartTab by remember(fileBase) { mutableStateOf<TelemetryChartTab?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(fileBase) {
        isLoading = true
        val loadedSummary = FpsTelemetryRepo.loadSessionByBase(context, fileBase)
        summary = loadedSummary
        if (loadedSummary != null) {
            csvDetail = FpsTelemetryRepo.loadSessionCsv(context, fileBase)
        }
        isLoading = false
    }

    BackHandler(enabled = !showDeleteDialog) {
        onBackClick()
    }

    RegisterGamepadActions(
        columnScrollState = scrollState,
        onBack = {
            if (showDeleteDialog) {
                showDeleteDialog = false
            } else {
                onBackClick()
            }
            true
        }
    )

    val availableTabs = remember(csvDetail) {
        val samples = csvDetail?.samples ?: emptyList()
        if (samples.size >= 2) availableChartTabs(samples) else emptyList()
    }
    val activeChartTab = selectedChartTab?.takeIf { it in availableTabs } ?: availableTabs.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SidepanelSubTabHeader(
            title = summary?.appLabel ?: stringResource(R.string.fps_telemetry_title),
            subtitle = summary?.pkg ?: fileBase,
            onBackClick = onBackClick
        )

        when {
            isLoading -> {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp
                        )
                    }
                }
            }

            summary == null -> {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.fps_telemetry_not_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }

            else -> {
                val session = summary!!
                TelemetryHeroCard(session = session)

                val samples = csvDetail?.samples
                if (!samples.isNullOrEmpty() && samples.size >= 2 && activeChartTab != null) {
                    SidepanelSectionLabel(stringResource(R.string.fps_telemetry_section_timeline))
                    GameSpaceTelemetryTimelineCard(
                        samples = samples,
                        availableTabs = availableTabs,
                        activeTab = activeChartTab,
                        onSelectTab = { selectedChartTab = it }
                    )
                }

                // Frame Rate & Pacing tiles
                val frameTiles = buildList {
                    session.primaryFpsAvg?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_fps), "$it", "FPS"))
                    }
                    session.fpsLow1?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_low_1), String.format(Locale.US, "%.1f", it), "FPS"))
                    }
                    session.primaryFpsMin?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_overall_min_fps), "$it", "FPS"))
                    }
                    session.fpsLow01?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_low_01), String.format(Locale.US, "%.1f", it), "FPS"))
                    }
                    csvDetail?.avgFtMs?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_frametime), String.format(Locale.US, "%.1f", it), "ms"))
                    }
                    csvDetail?.maxFtMs?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_worst_frametime), String.format(Locale.US, "%.1f", it), "ms"))
                    }
                    csvDetail?.avgRefreshHz?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_refresh_rate), "$it", "Hz"))
                    }
                    session.jankCount?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_jank_frames), "$it"))
                    }
                }
                if (frameTiles.isNotEmpty()) {
                    SidepanelSectionLabel(stringResource(R.string.fps_telemetry_section_framerate))
                    TelemetryTileGrid(tiles = frameTiles)
                }

                // Thermal & Power tiles (if present in CSV/JSON)
                val thermalPowerTiles = buildList {
                    session.cpuTempMax?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_cpu_peak_temp), String.format(Locale.US, "%.1f", it), "°C"))
                    }
                    if (session.batTempStart != null && session.batTempEnd != null) {
                        add(
                            TelemetryMetricTile(
                                stringResource(R.string.fps_telemetry_metric_battery_temp),
                                String.format(Locale.US, "%.1f → %.1f", session.batTempStart, session.batTempEnd),
                                "°C"
                            )
                        )
                    }
                    session.avgPowerMw?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_power), String.format(Locale.US, "%.2f", it / 1000.0), "W"))
                    }
                    val batStart = csvDetail?.batLevelStart
                    val batEnd = csvDetail?.batLevelEnd
                    if (batStart != null && batEnd != null) {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_battery_level), "$batStart% → $batEnd%"))
                    }
                    csvDetail?.avgCurrentMa?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_current), "$it", "mA"))
                    }
                    csvDetail?.avgVoltageMv?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_voltage), "$it", "mV"))
                    }
                }
                if (thermalPowerTiles.isNotEmpty()) {
                    SidepanelSectionLabel(stringResource(R.string.fps_telemetry_section_thermal_power))
                    TelemetryTileGrid(tiles = thermalPowerTiles)
                }

                // Hardware CPU/GPU tiles (if present)
                val hwTiles = buildList {
                    csvDetail?.avgCpuLoad?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_cpu_load), "$it", "%"))
                    }
                    csvDetail?.avgGpuLoad?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_avg_gpu_load), "$it", "%"))
                    }
                    csvDetail?.avgGpuFreqMhz?.let {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_gpu_freq), "$it", "MHz"))
                    }
                    csvDetail?.avgCpuFreqLMhz?.let {
                        add(
                            TelemetryMetricTile(
                                stringResource(R.string.fps_telemetry_metric_cpu_cluster_format, stringResource(R.string.fps_telemetry_metric_cpu_cluster_little)),
                                "$it",
                                "MHz"
                            )
                        )
                    }
                    csvDetail?.avgCpuFreqMMhz?.let {
                        add(
                            TelemetryMetricTile(
                                stringResource(R.string.fps_telemetry_metric_cpu_cluster_format, stringResource(R.string.fps_telemetry_metric_cpu_cluster_mid)),
                                "$it",
                                "MHz"
                            )
                        )
                    }
                    csvDetail?.avgCpuFreqBMhz?.let {
                        add(
                            TelemetryMetricTile(
                                stringResource(R.string.fps_telemetry_metric_cpu_cluster_format, stringResource(R.string.fps_telemetry_metric_cpu_cluster_big)),
                                "$it",
                                "MHz"
                            )
                        )
                    }
                }
                if (hwTiles.isNotEmpty()) {
                    SidepanelSectionLabel(stringResource(R.string.fps_telemetry_section_hardware))
                    TelemetryTileGrid(tiles = hwTiles)
                }

                // Session Info tiles
                val sessionTiles = buildList {
                    val profile = FpsTelemetryRepo.formatProfileLabel(session.profile)
                    if (profile.isNotEmpty()) {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_profile_mode), profile))
                    }
                    add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_duration), FpsTelemetryRepo.formatDuration(session.durationSec)))
                    val recorded = FpsTelemetryRepo.formatTimestamp(session.startEpochSec)
                    if (recorded.isNotEmpty()) {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_recorded_at), recorded))
                    }
                    val stop = FpsTelemetryRepo.formatStopReason(session.stopReason)
                    if (stop.isNotEmpty()) {
                        add(TelemetryMetricTile(stringResource(R.string.fps_telemetry_metric_stop_reason), stop))
                    }
                    if (session.incomplete) {
                        add(
                            TelemetryMetricTile(
                                stringResource(R.string.fps_telemetry_metric_status),
                                stringResource(R.string.fps_telemetry_metric_status_incomplete),
                                valueColor = scheme.error
                            )
                        )
                    }
                }
                if (sessionTiles.isNotEmpty()) {
                    SidepanelSectionLabel(stringResource(R.string.fps_telemetry_section_session))
                    TelemetryTileGrid(tiles = sessionTiles)
                }

                SettingsActionCard(
                    icon = Icons.Rounded.DeleteOutline,
                    title = stringResource(R.string.fps_telemetry_delete_title),
                    summary = stringResource(R.string.fps_telemetry_delete_msg),
                    onClick = { showDeleteDialog = true }
                )
            }
        }
    }

    GameSpaceDialog(
        visible = showDeleteDialog,
        overlayTag = "FpsTelemetryDeleteDialog",
        onDismiss = { showDeleteDialog = false },
        spec = DialogSpec.Confirm
    ) {
        Text(
            text = stringResource(R.string.fps_telemetry_delete_title),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.fps_telemetry_delete_msg),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
        ) {
            TextButton(onClick = { showDeleteDialog = false }) {
                Text(stringResource(R.string.no))
            }
            Button(
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.error,
                    contentColor = scheme.onError
                ),
                onClick = {
                    showDeleteDialog = false
                    scope.launch {
                        FpsTelemetryRepo.deleteSession(context, fileBase)
                        onDeleted()
                    }
                }
            ) {
                Text(stringResource(R.string.yes))
            }
        }
    }
}

@Composable
private fun TelemetryHeroCard(session: TelemetrySessionSummary) {
    val scheme = MaterialTheme.colorScheme
    val ratingColor = ratingColorFor(session.rating)
    val ratingLabel = ratingLabelFor(session.rating)
    val ratingIcon = ratingIconFor(session.rating)
    val timestamp = remember(session.startEpochSec) { FpsTelemetryRepo.formatTimestamp(session.startEpochSec) }

    val kpis = buildList {
        session.primaryFpsAvg?.let { add(stringResource(R.string.fps_telemetry_metric_avg_fps) to "$it") }
        session.fpsLow1?.let { add(stringResource(R.string.fps_telemetry_metric_low_1) to String.format(Locale.US, "%.0f", it)) }
        session.primaryFpsMin?.let { add(stringResource(R.string.fps_telemetry_metric_overall_min_fps) to "$it") }
        add(stringResource(R.string.fps_telemetry_metric_duration) to FpsTelemetryRepo.formatDuration(session.durationSec))
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SidepanelPackageIcon(
                    packageName = session.pkg,
                    fallbackIcon = Icons.Rounded.QueryStats,
                    contentDescription = session.appLabel
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = session.appLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ratingColor.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = ratingIcon,
                                    contentDescription = null,
                                    tint = ratingColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = ratingLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = ratingColor,
                                    maxLines = 1
                                )
                            }
                        }
                        if (timestamp.isNotEmpty()) {
                            Text(
                                text = timestamp,
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (kpis.isNotEmpty()) {
                val stripBg = lerp(scheme.surfaceContainerHighest, ratingColor, 0.10f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(stripBg)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    kpis.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(28.dp)
                                    .background(scheme.outlineVariant.copy(alpha = 0.55f))
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = value,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (index == 0) ratingColor else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryTileGrid(tiles: List<TelemetryMetricTile>) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tiles.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { tile ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = tile.value,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = tile.valueColor ?: scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (tile.unit != null) {
                                    Text(
                                        text = tile.unit,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        modifier = Modifier.padding(bottom = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = tile.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GameSpaceTelemetryTimelineCard(
    samples: List<TelemetryCsvSample>,
    availableTabs: List<TelemetryChartTab>,
    activeTab: TelemetryChartTab,
    onSelectTab: (TelemetryChartTab) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var scrubIndex by remember(activeTab) { mutableStateOf<Int?>(null) }

    val primaryColor = scheme.primary
    val secondaryColor = scheme.tertiary
    val warningColor = Color(0xFFFF9800)

    val seriesList = remember(samples, activeTab, primaryColor, secondaryColor) {
        buildChartSeries(samples, activeTab, primaryColor, secondaryColor, warningColor)
    }
    val allValidValues = remember(seriesList) { seriesList.flatMap { it.values.filterNotNull() } }
    val unitSuffix = chartUnitSuffix(activeTab)
    val activeSampleIdx = scrubIndex?.coerceIn(0, samples.lastIndex)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    availableTabs.forEach { tab ->
                        TelemetryFilterPill(
                            label = tab.label,
                            selected = tab == activeTab,
                            icon = tab.icon,
                            onClick = { onSelectTab(tab) }
                        )
                    }
                }

                if (activeSampleIdx != null) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.secondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { scrubIndex = null }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "t=${FpsTelemetryRepo.formatDuration(samples[activeSampleIdx].t.toLong())}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = scheme.onSecondaryContainer
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_clear),
                                tint = scheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = String.format(Locale.US, "Peak %.0f %s", allValidValues.maxOrNull() ?: 0f, unitSuffix),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            val textMeasurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val yLabelStyle = MaterialTheme.typography.labelSmall
            val yLabelColor = scheme.onSurfaceVariant

            Crossfade(
                targetState = activeTab,
                animationSpec = tween(durationMillis = 260),
                label = "gsTelemetryGraphCrossfade"
            ) { tab ->
                val tabSeries = remember(samples, tab, primaryColor, secondaryColor) {
                    buildChartSeries(samples, tab, primaryColor, secondaryColor, warningColor)
                }
                val tabValid = remember(tabSeries) { tabSeries.flatMap { it.values.filterNotNull() } }
                val (tabMin, tabMax, tabStep) = remember(tabValid, tab) {
                    chartAxisRange(tab, tabValid)
                }
                val tickValues = remember(tabMin, tabMax, tabStep) {
                    val count = ((tabMax - tabMin) / tabStep).roundToInt().coerceIn(1, 10)
                    List(count + 1) { i -> tabMin + i * tabStep }
                }
                val measuredTicks = remember(tickValues, tabStep, yLabelStyle) {
                    tickValues.map { v ->
                        val text = if (tabStep >= 1f) {
                            String.format(Locale.US, "%.0f", v)
                        } else {
                            String.format(Locale.US, "%.1f", v)
                        }
                        v to textMeasurer.measure(text = text, style = yLabelStyle)
                    }
                }
                val labelGapPx = with(density) { 6.dp.toPx() }
                val leftPadPx = (measuredTicks.maxOfOrNull { it.second.size.width } ?: 0) + labelGapPx
                val gridColor = scheme.outlineVariant.copy(alpha = 0.45f)
                val crosshairColor = scheme.onSurface.copy(alpha = 0.65f)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .pointerInput(samples, tab, leftPadPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val plotWidthPx = (size.width - leftPadPx).coerceAtLeast(1f)
                                    fun updateScrub(x: Float) {
                                        val frac = ((x - leftPadPx) / plotWidthPx).coerceIn(0f, 1f)
                                        scrubIndex = (frac * (samples.size - 1)).roundToInt()
                                    }

                                    val startPos = down.position
                                    var horizontalLocked = false
                                    val slop = viewConfiguration.touchSlop
                                    updateScrub(startPos.x)

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val dx = abs(change.position.x - startPos.x)
                                        val dy = abs(change.position.y - startPos.y)
                                        if (!horizontalLocked) {
                                            if (dy > slop && dy > dx * 1.5f) break
                                            if (dx > slop * 0.5f) horizontalLocked = true
                                        }
                                        if (horizontalLocked) {
                                            change.consume()
                                            updateScrub(change.position.x)
                                        }
                                    }
                                }
                            }
                    ) {
                        val topPad = 8.dp.toPx()
                        val bottomPad = 8.dp.toPx()
                        val plotLeft = leftPadPx
                        val plotWidth = (size.width - plotLeft).coerceAtLeast(1f)
                        val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                        val yRange = (tabMax - tabMin).coerceAtLeast(0.001f)

                        fun yFor(v: Float): Float {
                            val norm = ((v - tabMin) / yRange).coerceIn(0f, 1f)
                            return topPad + plotHeight * (1f - norm)
                        }

                        fun xFor(i: Int): Float {
                            if (samples.size <= 1) return plotLeft
                            return plotLeft + plotWidth * (i.toFloat() / (samples.size - 1).toFloat())
                        }

                        measuredTicks.forEach { (tickVal, layout) ->
                            val y = yFor(tickVal)
                            drawLine(
                                color = gridColor,
                                start = Offset(plotLeft, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawText(
                                textLayoutResult = layout,
                                color = yLabelColor,
                                topLeft = Offset(
                                    x = (plotLeft - labelGapPx - layout.size.width).coerceAtLeast(0f),
                                    y = (y - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height)
                                )
                            )
                        }

                        tabSeries.forEachIndexed { sIdx, series ->
                            val linePath = Path()
                            val fillPath = Path()
                            var segmentStarted = false
                            var firstX = plotLeft
                            var lastX = plotLeft

                            series.values.forEachIndexed { i, v ->
                                if (v == null) {
                                    if (segmentStarted && sIdx == 0 && !series.dashed) {
                                        fillPath.lineTo(lastX, topPad + plotHeight)
                                        fillPath.lineTo(firstX, topPad + plotHeight)
                                        fillPath.close()
                                    }
                                    segmentStarted = false
                                } else {
                                    val x = xFor(i)
                                    val y = yFor(v)
                                    if (!segmentStarted) {
                                        linePath.moveTo(x, y)
                                        if (sIdx == 0 && !series.dashed) {
                                            fillPath.moveTo(x, y)
                                            firstX = x
                                        }
                                        segmentStarted = true
                                    } else {
                                        linePath.lineTo(x, y)
                                        if (sIdx == 0 && !series.dashed) {
                                            fillPath.lineTo(x, y)
                                        }
                                    }
                                    lastX = x
                                }
                            }

                            if (segmentStarted && sIdx == 0 && !series.dashed) {
                                fillPath.lineTo(lastX, topPad + plotHeight)
                                fillPath.lineTo(firstX, topPad + plotHeight)
                                fillPath.close()
                            }

                            if (sIdx == 0 && !series.dashed) {
                                drawPath(
                                    path = fillPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(series.color.copy(alpha = 0.24f), Color.Transparent),
                                        startY = topPad,
                                        endY = topPad + plotHeight
                                    )
                                )
                            }

                            drawPath(
                                path = linePath,
                                color = series.color,
                                style = Stroke(
                                    width = if (series.dashed) 1.5.dp.toPx() else 2.2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = if (series.dashed) {
                                        PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                                    } else {
                                        null
                                    }
                                )
                            )
                        }

                        if (activeSampleIdx != null) {
                            val sx = xFor(activeSampleIdx)
                            drawLine(
                                color = crosshairColor,
                                start = Offset(sx, topPad),
                                end = Offset(sx, topPad + plotHeight),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                            )
                            tabSeries.forEach { series ->
                                val sv = series.values.getOrNull(activeSampleIdx) ?: return@forEach
                                val sy = yFor(sv)
                                drawCircle(color = series.color, radius = 4.dp.toPx(), center = Offset(sx, sy))
                            }
                        }
                    }

                    // Legend + scrub values
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabSeries.forEach { series ->
                            val valueStr = if (activeSampleIdx != null) {
                                series.values.getOrNull(activeSampleIdx)?.let {
                                    String.format(Locale.US, "%.1f %s", it, unitSuffix)
                                } ?: "—"
                            } else {
                                val avgVal = series.values.filterNotNull().takeIf { it.isNotEmpty() }?.average()
                                avgVal?.let { String.format(Locale.US, "avg %.1f %s", it, unitSuffix) } ?: ""
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(series.color)
                                )
                                Text(
                                    text = if (valueStr.isNotEmpty()) "${series.name}: $valueStr" else series.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun availableChartTabs(samples: List<TelemetryCsvSample>): List<TelemetryChartTab> = buildList {
    if (samples.any { it.fps != null || it.refreshHz != null }) add(TelemetryChartTab.FPS)
    if (samples.any { it.ftAvg != null || it.ftMax != null }) add(TelemetryChartTab.FRAMETIME)
    if (samples.any { it.cpuTemp != null || it.batTemp != null }) add(TelemetryChartTab.THERMAL)
    if (samples.any { it.cpuLoad != null || it.gpuLoad != null }) add(TelemetryChartTab.LOAD)
    if (samples.any { it.currentMa != null && it.voltageMv != null }) add(TelemetryChartTab.POWER)
}

private fun buildChartSeries(
    samples: List<TelemetryCsvSample>,
    tab: TelemetryChartTab,
    primaryColor: Color,
    secondaryColor: Color,
    warningColor: Color
): List<TelemetryChartSeries> = buildList {
    when (tab) {
        TelemetryChartTab.FPS -> {
            val fpsVals = samples.map { it.fps }
            if (fpsVals.any { it != null }) add(TelemetryChartSeries("FPS", fpsVals, primaryColor))
            val rrVals = samples.map { it.refreshHz }
            if (rrVals.any { it != null }) add(TelemetryChartSeries("Refresh", rrVals, secondaryColor, dashed = true))
        }
        TelemetryChartTab.FRAMETIME -> {
            val avgVals = samples.map { it.ftAvg }
            if (avgVals.any { it != null }) add(TelemetryChartSeries("Avg", avgVals, primaryColor))
            val maxVals = samples.map { it.ftMax }
            if (maxVals.any { it != null }) add(TelemetryChartSeries("Peak", maxVals, warningColor))
        }
        TelemetryChartTab.THERMAL -> {
            val cpuVals = samples.map { it.cpuTemp }
            if (cpuVals.any { it != null }) add(TelemetryChartSeries("CPU", cpuVals, primaryColor))
            val batVals = samples.map { it.batTemp }
            if (batVals.any { it != null }) add(TelemetryChartSeries("Battery", batVals, secondaryColor))
        }
        TelemetryChartTab.LOAD -> {
            val cpuVals = samples.map { it.cpuLoad }
            if (cpuVals.any { it != null }) add(TelemetryChartSeries("CPU", cpuVals, primaryColor))
            val gpuVals = samples.map { it.gpuLoad }
            if (gpuVals.any { it != null }) add(TelemetryChartSeries("GPU", gpuVals, secondaryColor))
        }
        TelemetryChartTab.POWER -> {
            val pwrVals = samples.map { s ->
                if (s.currentMa != null && s.voltageMv != null) (s.currentMa * s.voltageMv) / 1_000_000f else null
            }
            if (pwrVals.any { it != null }) add(TelemetryChartSeries("Power", pwrVals, primaryColor))
        }
    }
}

private fun chartUnitSuffix(tab: TelemetryChartTab): String = when (tab) {
    TelemetryChartTab.FPS -> "FPS"
    TelemetryChartTab.FRAMETIME -> "ms"
    TelemetryChartTab.THERMAL -> "°C"
    TelemetryChartTab.LOAD -> "%"
    TelemetryChartTab.POWER -> "W"
}

private fun chartAxisRange(
    tab: TelemetryChartTab,
    validValues: List<Float>
): Triple<Float, Float, Float> = when (tab) {
    TelemetryChartTab.LOAD -> Triple(0f, 100f, 25f)
    TelemetryChartTab.FPS, TelemetryChartTab.POWER -> {
        val rawMax = max(validValues.maxOrNull() ?: 1f, 1f)
        niceAxisRange(0f, rawMax, tickCount = 4)
    }
    else -> {
        val rawMin = validValues.minOrNull() ?: 0f
        val rawMax = validValues.maxOrNull() ?: 1f
        niceAxisRange(rawMin, rawMax, tickCount = 4)
    }
}

private fun niceAxisRange(
    rawMin: Float,
    rawMax: Float,
    tickCount: Int = 4
): Triple<Float, Float, Float> {
    val safeTicks = tickCount.coerceAtLeast(1)
    val safeMin: Float
    val safeMax: Float
    if (rawMax <= rawMin) {
        safeMin = if (rawMin > 0f) (rawMin - 1f).coerceAtLeast(0f) else rawMin - 1f
        safeMax = rawMax + 1f
    } else {
        safeMin = rawMin
        safeMax = rawMax
    }
    val roughStep = (safeMax - safeMin) / safeTicks
    val exponent = floor(log10(roughStep.toDouble()))
    val mag = 10.0.pow(exponent).toFloat()
    val fraction = roughStep / mag
    val niceFraction = when {
        fraction <= 1f -> 1f
        fraction <= 2f -> 2f
        fraction <= 2.5f -> 2.5f
        fraction <= 5f -> 5f
        else -> 10f
    }
    val step = niceFraction * mag
    val niceMin = floor(safeMin / step) * step
    var niceMax = ceil(safeMax / step) * step
    if (niceMax <= niceMin) {
        niceMax = niceMin + step * safeTicks
    }
    return Triple(niceMin, niceMax, step)
}

@Composable
private fun ratingColorFor(rating: TelemetryRating): Color = when (rating) {
    TelemetryRating.EXCELLENT -> Color(0xFF2E9E5B)
    TelemetryRating.GOOD -> MaterialTheme.colorScheme.primary
    TelemetryRating.FAIR -> Color(0xFFE6931E)
    TelemetryRating.BAD -> MaterialTheme.colorScheme.error
}

@Composable
private fun ratingLabelFor(rating: TelemetryRating): String = when (rating) {
    TelemetryRating.EXCELLENT -> stringResource(R.string.fps_telemetry_rating_excellent)
    TelemetryRating.GOOD -> stringResource(R.string.fps_telemetry_rating_good)
    TelemetryRating.FAIR -> stringResource(R.string.fps_telemetry_rating_fair)
    TelemetryRating.BAD -> stringResource(R.string.fps_telemetry_rating_bad)
}

private fun ratingIconFor(rating: TelemetryRating): ImageVector = when (rating) {
    TelemetryRating.EXCELLENT -> Icons.Rounded.CheckCircle
    TelemetryRating.GOOD -> Icons.Rounded.ThumbUp
    TelemetryRating.FAIR -> Icons.Rounded.WarningAmber
    TelemetryRating.BAD -> Icons.Rounded.ErrorOutline
}
