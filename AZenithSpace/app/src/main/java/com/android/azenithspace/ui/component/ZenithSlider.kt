/*
 * Copyright 2026 Zexshia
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

@file:OptIn(ExperimentalMaterial3Api::class)

package com.android.azenithspace.ui.component

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.SliderDefaults as MiuixSliderDefaults
import com.android.azenithspace.ui.util.fireTapHaptic
import com.android.azenithspace.ui.util.sliderTick

/**
 * The app's single slider implementation, so every slider matches instead of
 * each screen hand-rolling its own.
 *
 * This is the stock Material 3 slider with no custom track or thumb slot, which
 * is what makes it the current design rather than the 2023 one. The library
 * draws a wide bar handle with a gap in the active track and a stop indicator
 * under the finger, and widens all three while pressed; supplying a slot
 * replaces that whole treatment, so this deliberately passes none.
 *
 * The track is straight. The wavy treatment in this library belongs to the
 * progress indicators, not the slider, so the stock component already satisfies
 * that without a custom shape.
 *
 * Only the colour is customised, via the [SliderDefaults.colors] arguments, so
 * screens that tint a slider keep working while the geometry stays Material's.
 *
 * The focus outline comes from [gamepadFocusOutline], which only draws while
 * [GamepadInput.active] is true (a real d-pad/gamepad key was pressed), so touch
 * sessions never show it.
 */
@Composable
internal fun ZenithSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val haptic = LocalHapticFeedback.current
    // Buzzing from onValueChange would fire once per frame of a drag, which reads as a rattle
    // rather than as detents. Tick on the index instead, so there is exactly one pulse per step.
    var lastTick by remember { mutableIntStateOf(Int.MIN_VALUE) }

    // D-pad left/right is the slider's own keyboard gesture: one tick per press
    // (one step when the slider has steps, otherwise a twentieth of the range).
    val keyStep = run {
        val span = valueRange.endInclusive - valueRange.start
        if (steps > 0) span / (steps + 1) else span / 20f
    }

    Box(modifier = modifier) {
        MiuixSlider(
            value = value,
            onValueChange = { raw ->
                val tick = sliderTick(raw, valueRange, steps)
                if (tick != lastTick) {
                    lastTick = tick
                    fireTapHaptic(haptic)
                }
                onValueChange(raw)
            },
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (!enabled || event.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            val next = (value - keyStep).coerceAtLeast(valueRange.start)
                            if (next != value) {
                                onValueChange(next)
                                onValueChangeFinished()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val next = (value + keyStep).coerceAtMost(valueRange.endInclusive)
                            if (next != value) {
                                onValueChange(next)
                                onValueChangeFinished()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .gamepadFocusOutline(register = true, slider = true),
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = MiuixSliderDefaults.sliderColors(
                foregroundColor = accent,
                disabledForegroundColor = accent.copy(alpha = 0.38f),
            ),
        )
    }
}
