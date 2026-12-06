package com.example.musicspeed.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.round

/**
 * Clean vertical bar waveform visualization supporting tap-to-seek and horizontal swipe/drag scrubbing.
 */
@Composable
fun WaveformBarView(
    peaks: FloatArray,
    durationMs: Long,
    positionMs: Long,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBarColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.86f)
    val inactiveBarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val currentPosMs by rememberUpdatedState(positionMs)
    val currentDurMs by rememberUpdatedState(durationMs)
    val currentOnSeek by rememberUpdatedState(onSeekMs)

    var isDragging by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    val effectivePosMs = if (isDragging) dragPreviewMs else positionMs
    val playedFraction = if (durationMs > 0L) {
        (effectivePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val bars = remember(peaks) {
        if (peaks.isNotEmpty()) peaks
        else FloatArray(72) { 0.14f }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .testTag("waveform_bar_view")
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = currentDurMs
                    if (dur > 0L && size.width > 0) {
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        currentOnSeek((frac * dur).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragPreviewMs = currentPosMs
                    },
                    onDragEnd = {
                        if (currentDurMs > 0L) {
                            currentOnSeek(dragPreviewMs)
                        }
                        isDragging = false
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val dur = currentDurMs
                        if (dur > 0L && size.width > 0) {
                            val deltaMs = ((dragAmount / size.width.toFloat()) * dur).toLong()
                            dragPreviewMs = (dragPreviewMs + deltaMs).coerceIn(0L, dur)
                        }
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || bars.isEmpty()) return@Canvas

        val count = bars.size
        val stepX = w / count.toFloat()
        val strokeW = max(2.2f, stepX * 0.45f).coerceAtMost(7f)
        val centerY = h * 0.5f
        val maxHalfH = h * 0.44f

        for (i in 0 until count) {
            val frac = i.toFloat() / count.toFloat()
            val amp = bars[i].coerceIn(0.03f, 1f)
            val halfH = max(2.5f, amp * maxHalfH)
            val x = (i + 0.5f) * stepX
            val color = if (frac <= playedFraction) activeBarColor else inactiveBarColor
            drawLine(
                color = color,
                start = Offset(x, centerY - halfH),
                end = Offset(x, centerY + halfH),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Compact screenshot-matched slider row for Tempo and Pitch:
 * Row 1: [Label]     [Blue Value (tap for manual entry)]     [Reset icon]
 * Row 2: [ - ]       [---------●---------]                   [ + ]
 */
@Composable
fun CompactEffectSliderRow(
    label: String,
    value: Float,
    minValue: Float,
    maxValue: Float,
    defaultValue: Float,
    step: Float,
    formattedValue: String,
    onValueChange: (Float) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    unitSuffix: String = "",
    decimals: Int = 0
) {
    var showManualDialog by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { showManualDialog = true },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("${testTagPrefix}_value_button")
            ) {
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                IconButton(
                    onClick = { latestOnChange(defaultValue.coerceIn(minValue, maxValue)) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("${testTagPrefix}_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset $label",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepRepeatIconButton(
                isPlus = false,
                enabled = value > minValue + 0.0001f,
                contentDescription = "Decrease $label",
                testTag = "${testTagPrefix}_minus_button",
                onStep = { latestOnChange((latestValue - step).coerceIn(minValue, maxValue)) },
                scope = scope
            )

            Slider(
                value = value.coerceIn(minValue, maxValue),
                onValueChange = { latestOnChange(it.coerceIn(minValue, maxValue)) },
                valueRange = minValue..maxValue,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .testTag("${testTagPrefix}_slider")
            )

            StepRepeatIconButton(
                isPlus = true,
                enabled = value < maxValue - 0.0001f,
                contentDescription = "Increase $label",
                testTag = "${testTagPrefix}_plus_button",
                onStep = { latestOnChange((latestValue + step).coerceIn(minValue, maxValue)) },
                scope = scope
            )
        }
    }

    if (showManualDialog) {
        var input by remember {
            mutableStateOf(
                if (decimals <= 0) round(value).toInt().toString()
                else String.format("%.${decimals}f", value)
            )
        }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Set $label") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    suffix = if (unitSuffix.isNotEmpty()) {
                        { Text(unitSuffix) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        input.trim().toFloatOrNull()?.let {
                            latestOnChange(it.coerceIn(minValue, maxValue))
                        }
                        showManualDialog = false
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    input.trim().toFloatOrNull()?.let {
                        latestOnChange(it.coerceIn(minValue, maxValue))
                    }
                    showManualDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StepRepeatIconButton(
    isPlus: Boolean,
    enabled: Boolean,
    contentDescription: String,
    testTag: String,
    onStep: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val currentStep by rememberUpdatedState(onStep)
    val currentEnabled by rememberUpdatedState(enabled)
    var holdJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val pressed = down.changes.any { it.pressed }
                        if (pressed && currentEnabled && holdJob == null) {
                            currentStep()
                            holdJob = scope.launch {
                                delay(350L)
                                while (currentEnabled) {
                                    currentStep()
                                    delay(85L)
                                }
                            }
                        } else if (!pressed && holdJob != null) {
                            holdJob?.cancel()
                            holdJob = null
                        }
                    }
                }
            }
    ) {
        Icon(
            imageVector = if (isPlus) Icons.Rounded.Add else Icons.Rounded.Remove,
            contentDescription = contentDescription,
            tint = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        )
    }
}
