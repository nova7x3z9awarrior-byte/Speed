package com.example.musicspeed.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.core.ui.WaveformBarView
import com.example.musicspeed.core.util.FormatUtils
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.RepeatMode
import com.example.musicspeed.domain.model.ReverbPreset
import com.example.musicspeed.feature.MainViewModel
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: MainViewModel,
    onMinimizeToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playerState by viewModel.playerState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val playingNext by viewModel.playingNextTrack.collectAsState()
    val queueItems by viewModel.queueItems.collectAsState()
    val allTracks by viewModel.allTracks.collectAsState()

    var showReverbPresets by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    val track = playerState.currentTrack
    val dsp = playerState.dspState
    val normalizedPitch = if (abs(dsp.pitchSemitones) < 0.005f) 0f else dsp.pitchSemitones
    val formattedPitch = String.format(Locale.US, "%+.2f", normalizedPitch)
    val formattedTempo = "${dsp.tempoPercent.toInt()}%"

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableFloatStateOf(0f) }
    val durationMs = playerState.durationMs.coerceAtLeast(1L)
    val displayPosMs = if (isScrubbing) scrubMs.toLong() else playerState.positionMs.coerceIn(0L, durationMs)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header Bar matching Screenshot 3
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onMinimizeToLibrary,
                modifier = Modifier.size(48.dp).testTag("player_minimize_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Back to library",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Text(
                text = track?.title ?: "No track selected",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Normal),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            )

            IconButton(
                onClick = { showThemeDialog = true },
                modifier = Modifier.size(48.dp).testTag("player_theme_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Appearance settings",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier.size(48.dp).testTag("player_overflow_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More player options",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Reset Tempo, Pitch & Reverb") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            viewModel.resetAllEffects()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Queue (${queueItems.size})") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            showQueueSheet = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Repeat: ${playerState.repeatMode.name}") },
                        leadingIcon = {
                            Icon(
                                if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            viewModel.coordinator.cycleRepeatMode()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (settings.themeMode == AppThemeMode.BLACK) {
                                    "Switch to Dark Blue"
                                } else {
                                    "Switch to Pure Black"
                                }
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                        onClick = {
                            showOverflowMenu = false
                            viewModel.toggleThemeMode()
                        }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 1. Tempo Control Row (15%..500%, default 100%)
        CompactEffectSliderRow(
            label = "Tempo",
            value = dsp.tempoPercent,
            minValue = 15f,
            maxValue = 500f,
            defaultValue = 100f,
            step = 1f,
            formattedValue = formattedTempo,
            onValueChange = viewModel::setTempoPercent,
            testTagPrefix = "tempo",
            unitSuffix = "%",
            decimals = 0
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 2. Pitch Control Row (-24..+24 semitones, default 0.00)
        CompactEffectSliderRow(
            label = "Pitch",
            value = dsp.pitchSemitones,
            minValue = -24f,
            maxValue = 24f,
            defaultValue = 0f,
            step = 0.5f,
            formattedValue = formattedPitch,
            onValueChange = viewModel::setPitchSemitones,
            testTagPrefix = "pitch",
            unitSuffix = "st",
            decimals = 2
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 3. Reverb Compact Row (Toggle + Preset Dropdown + Reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showReverbPresets = true }
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(end = 8.dp)
                        .testTag("reverb_preset_dropdown_button")
                ) {
                    Text(
                        text = "Reverb",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.width(12.dp))
                    if (dsp.reverbEnabled) {
                        Text(
                            text = dsp.reverbPreset.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Select reverb preset",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                DropdownMenu(
                    expanded = showReverbPresets,
                    onDismissRequest = { showReverbPresets = false }
                ) {
                    ReverbPreset.entries.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.displayName) },
                            leadingIcon = {
                                if (dsp.reverbPreset == preset) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            onClick = {
                                viewModel.setReverbPreset(preset)
                                showReverbPresets = false
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Switch(
                checked = dsp.reverbEnabled,
                onCheckedChange = viewModel::setReverbEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("reverb_switch")
            )

            IconButton(
                onClick = viewModel::resetReverb,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("reverb_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset Reverb",
                    tint = if (dsp.reverbEnabled || dsp.reverbPreset != ReverbPreset.STUDIO) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // 4. Center Waveform View + Loading / Error States
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            WaveformBarView(
                peaks = playerState.waveformPeaks,
                durationMs = playerState.durationMs,
                positionMs = displayPosMs,
                onSeekMs = viewModel.coordinator::seekToMs,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.62f)
            )

            if (playerState.isLoadingTrack) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    tonalElevation = 4.dp,
                    modifier = Modifier.testTag("player_loading_indicator")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Loading audio...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else if (playerState.loadError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .testTag("player_error_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = playerState.loadError ?: "Unable to play audio",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (track != null) {
                                Button(onClick = { viewModel.playTrack(track) }) {
                                    Text("Retry")
                                }
                            }
                            TextButton(onClick = viewModel.coordinator::clearLoadError) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }
        }

        // 5. Seek Progress Bar + Elapsed / Total Time
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = FormatUtils.formatTimeMs(displayPosMs),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.widthIn(min = 42.dp)
            )

            Slider(
                value = displayPosMs.toFloat(),
                onValueChange = {
                    isScrubbing = true
                    scrubMs = it
                },
                onValueChangeFinished = {
                    viewModel.coordinator.seekToMs(scrubMs.toLong())
                    isScrubbing = false
                },
                valueRange = 0f..durationMs.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .testTag("player_seek_slider")
            )

            Text(
                text = FormatUtils.formatTimeMs(playerState.durationMs),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.widthIn(min = 42.dp)
            )
        }

        // 6. 7-Icon Transport Row matching Screenshot 3
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = { showQueueSheet = true },
                modifier = Modifier.size(48.dp).testTag("transport_queue_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = "Open Queue",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = viewModel.coordinator::skipToPrevious,
                modifier = Modifier.size(48.dp).testTag("transport_previous_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = { viewModel.coordinator.seekRelativeSeconds(-10) },
                modifier = Modifier.size(48.dp).testTag("transport_rewind_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastRewind,
                    contentDescription = "Rewind 10 seconds",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            // Deep Blue Circular Play / Pause Button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(enabled = track != null && !playerState.isLoadingTrack) {
                        viewModel.coordinator.togglePlayPause()
                    }
                    .testTag("transport_play_pause_button")
            ) {
                if (playerState.isLoadingTrack) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            IconButton(
                onClick = { viewModel.coordinator.seekRelativeSeconds(10) },
                modifier = Modifier.size(48.dp).testTag("transport_forward_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastForward,
                    contentDescription = "Forward 10 seconds",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = { viewModel.coordinator.skipToNext() },
                modifier = Modifier.size(48.dp).testTag("transport_next_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = viewModel.coordinator::toggleShuffle,
                modifier = Modifier.size(48.dp).testTag("transport_shuffle_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Toggle shuffle",
                    tint = if (playerState.shuffleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    }
                )
            }
        }

        // 7. "Playing next:" Footer matching Screenshot 3
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 40.dp)
                .clickable { showQueueSheet = true }
                .padding(horizontal = 24.dp, vertical = 6.dp)
                .testTag("playing_next_footer"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = playingNext?.let { "Playing next: ${it.title}" }
                    ?: if (playerState.repeatMode == RepeatMode.ONE) "Repeat: Current track"
                    else "Playing next: End of list",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    // Theme Switcher Dialog (Black vs Dark Blue)
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Theme") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = settings.themeMode == mode
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.setThemeMode(mode)
                                    showThemeDialog = false
                                }
                                .padding(horizontal = 8.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    viewModel.setThemeMode(mode)
                                    showThemeDialog = false
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(mode.displayName, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close") }
            }
        )
    }

    // Up-Next Queue Modal Bottom Sheet
    if (showQueueSheet) {
        val trackMap = remember(allTracks) { allTracks.associateBy { it.id } }
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Up Next", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = viewModel.coordinator::cycleRepeatMode) {
                        Text("Repeat: ${playerState.repeatMode.name}")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                if (queueItems.isEmpty()) {
                    Text(
                        text = "Queue is empty. Playback follows your library order.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(queueItems, key = { it.queueId }) { qItem ->
                            val qTrack = trackMap[qItem.trackId]
                            if (qTrack != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .clickable {
                                            viewModel.playTrack(qTrack)
                                            showQueueSheet = false
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = qTrack.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = qTrack.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { viewModel.removeFromQueue(qItem.queueId) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }
        }
    }
}
