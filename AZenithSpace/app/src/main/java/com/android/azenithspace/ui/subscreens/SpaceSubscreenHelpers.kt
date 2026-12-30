package com.android.azenithspace.ui.subscreens

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.android.azenithspace.R
import com.android.azenithspace.ui.component.MediaBannerRenderer
import com.android.azenithspace.ui.component.ZenithSlider
import com.android.azenithspace.ui.sidepanel.ZXSidePanelIcons
import com.android.azenithspace.ui.theme.azShape

enum class ColorPreset(
    val labelRes: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val s: Float
) {
    DEFAULT(R.string.default_label, 1000f, 1000f, 1000f, 1000f),
    VIVID(R.string.color_preset_vivid, 1000f, 1000f, 1000f, 1250f),
    WARM(R.string.color_preset_warm, 1050f, 1000f, 950f, 1100f),
    COOL(R.string.color_preset_cool, 950f, 1000f, 1050f, 1000f),
    AMOLED(R.string.color_preset_amoled, 1020f, 1020f, 1020f, 1150f),
    CUSTOM(R.string.custom, -1f, -1f, -1f, -1f)
}

internal fun colorPresetToFilterId(preset: ColorPreset): String = when (preset) {
    ColorPreset.DEFAULT -> "default"
    ColorPreset.VIVID -> "vivid"
    ColorPreset.WARM -> "warm"
    ColorPreset.COOL -> "cool"
    ColorPreset.AMOLED -> "amoled"
    ColorPreset.CUSTOM -> "custom"
}

internal fun filterIdToColorPreset(filterId: String?): ColorPreset = when (filterId?.trim()?.lowercase()) {
    null, "", "default" -> ColorPreset.DEFAULT
    "vivid" -> ColorPreset.VIVID
    "warm" -> ColorPreset.WARM
    "cool" -> ColorPreset.COOL
    "amoled" -> ColorPreset.AMOLED
    else -> ColorPreset.CUSTOM
}

@Suppress("DEPRECATION")
fun isGameCategory(context: Context, packageName: String?): Boolean {
    if (packageName.isNullOrEmpty()) return false
    return try {
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appInfo.category == ApplicationInfo.CATEGORY_GAME
        } else {
            appInfo.category == ApplicationInfo.CATEGORY_GAME ||
                (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        }
    } catch (_: Exception) {
        false
    }
}

fun getAppDetails(context: Context, packageName: String?): Triple<String, ApplicationInfo?, String> {
    return try {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName ?: "", 0)
        val packageInfo = pm.getPackageInfo(packageName ?: "", 0)
        val label = pm.getApplicationLabel(info).toString()
        val version = packageInfo.versionName ?: context.getString(R.string.status_unknown)
        Triple(label, info, version)
    } catch (_: Exception) {
        Triple(context.getString(R.string.unknown_app), null, "0.0.0")
    }
}

@Composable
internal fun SidepanelPackageIcon(
    packageName: String,
    fallbackIcon: ImageVector,
    contentDescription: String
) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            drawable.toBitmap(width = 96, height = 96).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
    }
}

@Composable
fun ColorSliderItem(
    label: String,
    summary: String,
    value: Float,
    accentColor: Color,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onFinish: () -> Unit,
    onReset: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDefault = value == 1000f
    val pillBg by animateColorAsState(
        targetValue = if (isDefault) colorScheme.surfaceContainerHighest else colorScheme.primaryContainer,
        animationSpec = tween(180),
        label = "ColorSliderPillBg"
    )
    val pillFg by animateColorAsState(
        targetValue = if (isDefault) colorScheme.onSurfaceVariant else colorScheme.onPrimaryContainer,
        animationSpec = tween(180),
        label = "ColorSliderPillFg"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = pillBg,
                    shape = CircleShape
                ) {
                    Text(
                        text = value.toInt().toString(),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = pillFg
                    )
                }
                if (onReset != null) {
                    val resetAlpha by animateFloatAsState(
                        targetValue = if (isDefault) 0.28f else 1f,
                        animationSpec = tween(160),
                        label = "ColorSliderResetAlpha"
                    )
                    Surface(
                        shape = CircleShape,
                        color = colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .size(28.dp)
                            .alpha(resetAlpha)
                            .clip(CircleShape)
                            .clickable(enabled = !isDefault, onClick = onReset)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = stringResource(R.string.cd_reset_item, label),
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        ZenithSlider(
            value = value,
            onValueChange = { newValue ->
                if (enabled) {
                    val stickyValue = when {
                        newValue < 60f -> 0f
                        newValue in 960f..1040f -> 1000f
                        newValue > 1940f -> 2000f
                        else -> newValue
                    }
                    onValueChange(stickyValue)
                }
            },
            onValueChangeFinished = onFinish,
            valueRange = 0f..2000f,
            enabled = enabled,
            accent = accentColor,
            modifier = Modifier.fillMaxWidth().height(36.dp)
        )
    }
}

@Composable
internal fun NetworkClockBannerPreviewCard(
    bannerUri: String?,
    gradientAlpha: Float,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(3f)
            .clip(azShape(18.dp))
            .background(scheme.surfaceContainerLow)
    ) {
        val uiScale = (maxWidth.value / 280f).coerceIn(1f, 1.75f)

        Crossfade(
            targetState = bannerUri,
            animationSpec = tween(durationMillis = 400),
            label = "SidepanelPreviewBannerFade"
        ) { currentUri ->
            MediaBannerRenderer(
                uriString = currentUri,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            scheme.surfaceContainerLow.copy(alpha = gradientAlpha.coerceAtLeast(0.78f))
                        )
                    )
                )
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(
                    horizontal = (12f * uiScale).dp,
                    vertical = (9f * uiScale).dp
                ),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
        ) {
            Surface(
                shape = RoundedCornerShape((11f * uiScale).dp),
                color = scheme.primaryContainer.copy(alpha = 0.92f),
                modifier = Modifier.size((32f * uiScale).dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = ZXSidePanelIcons.get("wifi"),
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size((16f * uiScale).dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((5f * uiScale).dp)
                ) {
                    Text(
                        text = "12:00",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = (14.5f * uiScale).sp,
                            lineHeight = (18f * uiScale).sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = scheme.onSurface
                    )
                    Surface(
                        shape = CircleShape,
                        color = scheme.primary.copy(alpha = 0.88f)
                    ) {
                        Text(
                            text = "18 ms",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = (9f * uiScale).sp,
                                lineHeight = (11f * uiScale).sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = scheme.onPrimary,
                            modifier = Modifier.padding(
                                horizontal = (5.5f * uiScale).dp,
                                vertical = (1.5f * uiScale).dp
                            )
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.sidepanel_preview_wifi_battery),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = (10f * uiScale).sp,
                        lineHeight = (13f * uiScale).sp
                    ),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((2.5f * uiScale).dp)
            ) {
                Text(
                    text = "120",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = (22f * uiScale).sp,
                        lineHeight = (25f * uiScale).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = scheme.primary,
                    maxLines = 1
                )
                Text(
                    text = "FPS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = (10.5f * uiScale).sp,
                        lineHeight = (13f * uiScale).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = (3f * uiScale).dp)
                )
            }
        }
    }
}
