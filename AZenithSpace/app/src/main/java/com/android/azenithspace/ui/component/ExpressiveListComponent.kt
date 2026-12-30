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

package com.android.azenithspace.ui.component

import android.util.Log
import com.android.azenithspace.ui.theme.azShape


import android.annotation.SuppressLint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox as MiuixCheckbox
import top.yukonga.miuix.kmp.basic.RadioButton as MiuixRadioButton
import top.yukonga.miuix.kmp.basic.SmallTitle as MiuixSmallTitle
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.CircleShape
import com.android.azenithspace.ExpressiveShapes
import com.android.azenithspace.ui.theme.currentPersonalization


private val largeCorner = 26.dp
private val smallCorner = 4.dp

// Group outlines are built per composition so the single roundness dial moves
// the first/last rows together instead of leaving hard-coded group corners.
internal fun topShape(m: Float) = RoundedCornerShape(
    topStart = largeCorner * m,
    topEnd = largeCorner * m,
    bottomStart = smallCorner * m,
    bottomEnd = smallCorner * m
)
internal fun middleShape(m: Float) = RoundedCornerShape(smallCorner * m)
internal fun bottomShape(m: Float) = RoundedCornerShape(
    topStart = smallCorner * m,
    topEnd = smallCorner * m,
    bottomStart = largeCorner * m,
    bottomEnd = largeCorner * m
)
private fun singleShape(m: Float) = RoundedCornerShape(largeCorner * m)

@Composable
fun ExpressiveList(
    modifier: Modifier = Modifier,
    title: String = "",
    content: List<@Composable () -> Unit>,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
) {
    if (content.isEmpty()) return
    val m = currentPersonalization().cornerMultiplier
    val cardCorner = 16.dp * m
    val dividerColor = MiuixTheme.colorScheme.dividerLine

    Column(modifier = modifier) {
        if (title.isNotEmpty()) {
            MiuixSmallTitle(
                text = title,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            MiuixCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = cardCorner,
                colors = MiuixCardDefaults.defaultColors(color = containerColor)
            ) {
                content.forEach { itemContent ->
                    val shape = RoundedCornerShape(0.dp)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ProvideRowShape(shape) { itemContent() }
                    }
                }
            }
        }
    }
}

@Composable
fun <T> ExpressiveLazyList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(all = 16.dp),
    title: String = "",
    key: ((T) -> Any)? = null,
    items: List<T>,
    itemContent: (@Composable (T) -> Unit)? = null,
    itemContentIndexed: (@Composable (index: Int, T) -> Unit)? = null,
) {
    val m = currentPersonalization().cornerMultiplier
    val itemShape = RoundedCornerShape(16.dp * m)
    Column(modifier = modifier) {
        if (title.isNotEmpty()) {
            MiuixSmallTitle(
                text = title,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = contentPadding
        ) {
            itemsIndexed(
                items = items,
                key = if (key != null) { _, item -> key(item) } else null
            ) { index, item ->
                Column(
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessLow
                            )
                        )
                        .clip(itemShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onSurface
                    ) {
                        ProvideRowShape(itemShape) {
                            if (itemContentIndexed != null) {
                                itemContentIndexed(index, item)
                            } else {
                                itemContent?.invoke(item)
                            }
                        }
                    }
                }
            }
        }

    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpressiveListItem(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    supportingContent: @Composable (() -> Unit)? = null,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    focusKey: String? = null,
    focusIndex: Int? = null,
    enabled: Boolean = true,
) {
    val animatedItemAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.5f,
        animationSpec = tween(durationMillis = 300),
        label = "ExpressiveListItemAlpha"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.gamepadFocusOutline(
                        register = true,
                        focusKey = focusKey,
                        focusIndex = focusIndex,
                        onActivate = onClick ?: onLongClick
                    )
                } else Modifier
            )
            .let {
                if (enabled && (onClick != null || onLongClick != null)) {
                    it.combinedClickable(
                        enabled = true,
                        onClick = onClick ?: {},
                        onLongClick = onLongClick
                    )
                } else {
                    it
                }
            }
            .then(modifier)
            .alpha(animatedItemAlpha)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            Box(
                modifier = Modifier.padding(end = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                leadingContent()
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
        ) {
            headlineContent()
            if (supportingContent != null) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                        supportingContent()
                    }
                }
            }
        }
        if (trailingContent != null) {
            Box(
                modifier = Modifier.padding(start = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                    trailingContent()
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpressiveListItemHighlight(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
    containerColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Transparent, 
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    supportingContent: @Composable (() -> Unit)? = null,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor) 
            .gamepadFocusOutline(
                register = true,
                focusKey = focusKey,
                focusIndex = focusIndex,
                onActivate = onClick ?: onLongClick
            )
            .let {
                if (onClick != null || onLongClick != null) {
                    it.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                } else {
                    it
                }
            }
            .then(modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            Box(
                modifier = Modifier.padding(end = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                leadingContent()
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
        ) {
            headlineContent()
            if (supportingContent != null) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                        supportingContent()
                    }
                }
            }
        }
        if (trailingContent != null) {
            Box(
                modifier = Modifier.padding(start = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                    trailingContent()
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpressiveInfoCard(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    containerColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Transparent, 
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier,
    supportingContent: @Composable (() -> Unit)? = null,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor) 
            .gamepadFocusOutline(
                register = true,
                focusKey = focusKey,
                focusIndex = focusIndex,
                onActivate = onClick ?: onLongClick
            )
            .let {
                if (onClick != null || onLongClick != null) {
                    it.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                } else {
                    it
                }
            }
            .then(modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            Box(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .alpha(0.68f)
                    .graphicsLayer {
                        scaleX = 0.82f
                        scaleY = 0.82f
                    },
                contentAlignment = Alignment.Center
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    leadingContent()
                }
            }
        }
        

        if (supportingContent != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.Center
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    ProvideTextStyle(
                        value = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    ) {
                        supportingContent()
                    }
                }
            }
        } else {

            Spacer(modifier = Modifier.weight(1f))
        }
        
        if (trailingContent != null) {
            Box(
                modifier = Modifier.padding(start = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                    trailingContent()
                }
            }
        }
    }
}


@Composable
fun ExpressiveSwitchItem(
    icon: ImageVector? = null,
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    // A disabled switch still has to explain itself, so the row stays clickable
    // when this is set and the tap does not reach onCheckedChange.
    onDisabledClick: (() -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val handleCheckedChange: (Boolean) -> Unit = { newChecked ->
        onCheckedChange(newChecked)
    }

    ExpressiveListItem(
        onClick = if (enabled || onDisabledClick == null) {
            { handleCheckedChange(!checked) }
        } else {
            onDisabledClick
        },
        focusKey = focusKey,
        focusIndex = focusIndex,
        modifier = Modifier.toggleable(
            value = checked,
            interactionSource = interactionSource,
            role = Role.Switch,
            enabled = enabled,
            indication = LocalIndication.current,
            onValueChange = handleCheckedChange
        ),
        headlineContent = { Text(title) },
        leadingContent = null,
        trailingContent = {
            MiuixSwitch(
                checked = checked,
                onCheckedChange = handleCheckedChange,
                enabled = enabled
            )
        },
        supportingContent = summary?.let { { Text(it) } },
        enabled = enabled
    )
}

/**
 * How [ExpressiveDropdownItem] presents its options.
 *
 * [Sheet] suits the longer option lists (governors, schedulers, refresh rates)
 * where an anchored popup either scrolls off-screen or gets clipped by the row.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveDropdownItem(
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    title: String,
    summary: String? = null,
    items: List<String>,
    enabled: Boolean = true,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    externalMenuState: ZXDropDownState? = null,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    // With an external state the caller renders the menu outside whatever scrolls this row,
    // because an in-window overlay inside a lazy item is clipped to the list viewport.
    val ownState = remember { ZXDropDownState() }
    val menuState = externalMenuState ?: ownState

    val hasItems = items.isNotEmpty()
    val safeIndex = if (hasItems) {
        selectedIndex.coerceIn(0, items.lastIndex)
    } else {
        -1
    }
    val selectedLabel = if (hasItems && safeIndex >= 0) items[safeIndex] else ""

    val latestEnabled by rememberUpdatedState(enabled)
    val openMenu: () -> Unit = remember(menuState) {
        {
            if (latestEnabled) {
                Log.d("PAD", "dropdown activate title=$title enabled=$latestEnabled state=${menuState.expanded}")
                menuState.show()
            } else {
                Log.d("PAD", "dropdown activate ignored title=$title enabled=$latestEnabled")
            }
        }
    }
    var seenMenuState by remember { mutableStateOf(false) }
    LaunchedEffect(menuState.expanded) {
        if (!seenMenuState) {
            seenMenuState = true
            if (!menuState.expanded) return@LaunchedEffect
        }
        Log.d("PAD", "dropdown popup ${if (menuState.expanded) "opened" else "closed"} title=$title")
        if (!menuState.expanded && externalMenuState == null) {
            // Return focus to the dropdown row after the sheet/popup closes.
            // External ZXDropDownMenu handles its own focus restoration after releasing its focus trap.
            menuState.restoreReturnFocus()
            Log.d("PAD", "dropdown focus restore requested title=$title focusKey=$focusKey")
        }
    }

    ExpressiveListItem(
        modifier = modifier,
        focusKey = focusKey,
        focusIndex = focusIndex,
        onClick = if (enabled) openMenu else null,
        leadingContent = null,
        headlineContent = { Text(text = title) },
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedLabel.isNotEmpty()) {
                    BlurCrossfadeText(
                        text = selectedLabel,
                        modifier = Modifier.widthIn(max = 128.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                MiuixArrowRight()
            }
        },
        enabled = enabled
    )

    if (hasItems && externalMenuState == null) {
        OptionPickerSheet(
            show = menuState.expanded,
            title = title,
            subtitle = summary,
            items = items,
            selectedIndex = safeIndex,
            accent = MaterialTheme.colorScheme.primary,
            onSelect = { index ->
                Log.d("PAD", "dropdown option selected title=$title index=$index")
                if (index in items.indices) {
                    onItemSelected(index)
                }
            },
            onDismiss = {
                Log.d("PAD", "dropdown sheet dismiss title=$title")
                menuState.dismiss()
            },
        )
    }
}

@Composable
private fun OptionPickerSheet(
    show: Boolean,
    title: String,
    subtitle: String?,
    items: List<String>,
    selectedIndex: Int,
    accent: Color,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeIndex = if (selectedIndex in items.indices) selectedIndex else -1

    AZenithSheet(
        show = show,
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
        style = SheetRowStyle.SingleSelect,
        items = items.mapIndexed { index, label ->
            SheetItem(
                label = label,
                selected = index == safeIndex,
                animateLabel = true
            )
        },
        onItemClick = { index ->
            if (index in items.indices) onSelect(index)
        },
    )
}


@Composable
fun ExpressiveRadioItem(
    title: String,
    summary: String? = null,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    ExpressiveListItem(
        onClick = onClick,
        focusKey = focusKey,
        focusIndex = focusIndex,
        modifier = Modifier.toggleable(
            value = selected,
            onValueChange = { onClick() },
            enabled = enabled,
            role = Role.RadioButton
        ),
        headlineContent = { Text(title) },
        leadingContent = {
            MiuixRadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled
            )
        },
        supportingContent = summary?.let { { Text(it) } },
        enabled = enabled
    )
}

@Composable
fun ExpressiveCheckboxItem(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    focusKey: String? = null,
    focusIndex: Int? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }

    ExpressiveListItem(
        onClick = { onCheckedChange(!checked) },
        focusKey = focusKey,
        focusIndex = focusIndex,
        modifier = Modifier.toggleable(
            value = checked,
            interactionSource = interactionSource,
            role = Role.Checkbox,
            enabled = enabled,
            indication = LocalIndication.current,
            onValueChange = onCheckedChange
        ),
        headlineContent = { Text(title) },
        leadingContent = {
            MiuixCheckbox(
                state = ToggleableState(checked),
                onClick = { onCheckedChange(!checked) },
                enabled = enabled
            )
        },
        supportingContent = summary?.let { { Text(it) } },
        enabled = enabled
    )
}

@Composable
fun ExpressiveColumn(
    modifier: Modifier = Modifier,
    title: String = "",
    content: List<@Composable () -> Unit>,
) {
    if (content.isEmpty()) return
    val m = currentPersonalization().cornerMultiplier
    val cardCorner = 16.dp * m
    val dividerColor = MiuixTheme.colorScheme.dividerLine

    Column(modifier = modifier) {
        if (title.isNotEmpty()) {
            MiuixSmallTitle(
                text = title,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            MiuixCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = cardCorner,
                colors = MiuixCardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)
            ) {
                content.forEach { itemContent ->
                    val shape = RoundedCornerShape(0.dp)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ProvideRowShape(shape) { itemContent() }
                    }
                }
            }
        }
    }
}

@Composable
fun LeadingIcon(
    icon: ImageVector,
    contentDescription: String? = null,
    containerColor: androidx.compose.ui.graphics.Color = Color.Transparent,
    contentColor: androidx.compose.ui.graphics.Color = LocalContentColor.current
) {
    Box(
        modifier = Modifier.size(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(22.dp),
            tint = contentColor
        )
    }
}

@Composable
fun SmallLeadingIcon(icon: ImageVector) {
    Box(
        modifier = Modifier.size(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * Crisp ultra-thin HyperOS/Miuix right chevron matching KowSU's SuperArrow.
 */
@Composable
fun MiuixArrowRight(
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantActions
) {
    Canvas(modifier = modifier.size(width = 10.dp, height = 16.dp)) {
        val stroke = 1.6.dp.toPx()
        val insetX = size.width * 0.22f
        val insetY = size.height * 0.16f
        val path = Path().apply {
            moveTo(insetX, insetY)
            lineTo(size.width - insetX, size.height / 2f)
            lineTo(insetX, size.height - insetY)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = stroke,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

/**
 * Crisp HyperOS/Miuix back chevron matching KowSU subscreen top bars.
 */
@Composable
fun MiuixArrowBack(
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface
) {
    Canvas(modifier = modifier.size(width = 14.dp, height = 22.dp)) {
        val stroke = 1.9.dp.toPx()
        val insetX = size.width * 0.22f
        val insetY = size.height * 0.16f
        val path = Path().apply {
            moveTo(size.width - insetX, insetY)
            lineTo(insetX, size.height / 2f)
            lineTo(size.width - insetX, size.height - insetY)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = stroke,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

/**
 * Renders the gradient progress track behind a [Slider].
 *
 * The animated progress is read inside [drawBehind] rather than in the
 * composable body: the track is the only thing that changes while dragging, so
 * reading the animation in the draw phase keeps the row's title, subtitle and
 * badge out of the per-frame recomposition.
 */
@Composable
fun SliderTrack(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    brush: Brush,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight)
            .drawBehind {
                val corner = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = trackColor, cornerRadius = corner)
                val fraction = progress().coerceIn(0f, 1f)
                if (fraction > 0f) {
                    drawRoundRect(
                        brush = brush,
                        size = Size(size.width * fraction, size.height),
                        cornerRadius = corner
                    )
                }
            }
    )
}

private val trackHeight = 8.dp

@Composable
fun ExpressiveSliderItem(
    icon: ImageVector? = null,
    title: String,
    subtitle: String? = null,
    badgeText: String,
    sliderPosition: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme

    val animatedAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.4f,
        animationSpec = tween(durationMillis = 300),
        label = "SliderEnabledAlpha"
    )
    
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(animatedAlpha)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
            }

            Text(
                text = badgeText,
                style = MaterialTheme.typography.bodyMedium,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions
            )
        }
        
        Spacer(modifier = Modifier.height(4.dp))

        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        ZenithSlider(
            value = sliderPosition,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
