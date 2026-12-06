package com.example.musicspeed.playback

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.RepeatMode
import com.example.musicspeed.dsp.NativeAudioEngine
import com.example.musicspeed.service.MusicPlaybackService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class PlayerUiState(
    val currentTrack: TrackEntity? = null,
    val isLoadingTrack: Boolean = false,
    val loadError: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val dspState: AudioProcessingState = AudioProcessingState(),
    val waveformPeaks: FloatArray = FloatArray(0)
)

class PlaybackCoordinator(
    private val context: Context,
    private val repository: MusicRepository,
    private val settingsRepo: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val loadGeneration = AtomicLong(0L)
    private val loadMutex = Mutex()
    private var activeLoadJob: Job? = null
    private var activeStreamJob: Job? = null
    private var activeWaveformJob: Job? = null
    private var activeDecodeController: StreamingDecodeController? = null
    private var positionTickerJob: Job? = null

    private var usingAudioTrackFallback = false
    private var fallbackAudioTrackJob: Job? = null
    private var currentSettings = AppSettings()

    private var onServiceMetadataChanged: ((TrackEntity?, Boolean, Long, Float) -> Unit)? = null

    init {
        scope.launch {
            val initial = settingsRepo.settingsFlow.first()
            currentSettings = initial
            val restoredDsp = AudioProcessingState(
                tempoPercent = initial.tempoPercent,
                pitchSemitones = initial.pitchSemitones,
                reverbEnabled = initial.reverbEnabled,
                reverbPreset = initial.reverbPreset
            )
            _uiState.update {
                it.copy(
                    dspState = restoredDsp,
                    shuffleEnabled = initial.shuffleEnabled,
                    repeatMode = initial.repeatMode
                )
            }
            pushDspToNative(restoredDsp)

            settingsRepo.settingsFlow.drop(1).collect { s ->
                currentSettings = s
            }
        }
        startPositionTicker()
    }

    fun attachServiceCallback(callback: (TrackEntity?, Boolean, Long, Float) -> Unit) {
        onServiceMetadataChanged = callback
    }

    private fun ensureServiceStarted() {
        val intent = Intent(context, MusicPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.startForegroundService(intent) }
        } else {
            runCatching { context.startService(intent) }
        }
    }

    private fun notifyService() {
        val st = _uiState.value
        val speed = st.dspState.tempoPercent / 100f
        onServiceMetadataChanged?.invoke(st.currentTrack, st.isPlaying, st.positionMs, speed)
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            var stalledCheckTicks = 0
            var lastCallbackCount = NativeAudioEngine.getCallbackCount()

            while (isActive) {
                val st = _uiState.value
                if (st.isPlaying || NativeAudioEngine.isPlaying()) {
                    val posMs = NativeAudioEngine.getPositionMs().toLong()
                        .coerceIn(0L, st.durationMs.coerceAtLeast(posMsSafe(st)))
                    val finished = NativeAudioEngine.consumeTrackFinished()
                    val nativePlaying = NativeAudioEngine.isPlaying()

                    _uiState.update {
                        it.copy(
                            positionMs = posMs,
                            isPlaying = nativePlaying && !finished
                        )
                    }

                    // Watchdog: if Oboe claimed Started but audio callback never fired after ~500ms,
                    // switch seamlessly to Android AudioTrack fallback so user gets real audio output.
                    if (!usingAudioTrackFallback && nativePlaying && !finished) {
                        val currentCb = NativeAudioEngine.getCallbackCount()
                        if (currentCb == lastCallbackCount) {
                            stalledCheckTicks++
                            if (stalledCheckTicks >= 8) {
                                switchToAudioTrackFallback()
                                stalledCheckTicks = 0
                            }
                        } else {
                            stalledCheckTicks = 0
                            lastCallbackCount = currentCb
                        }
                    }

                    if (finished) {
                        stopFallbackAudioTrack()
                        handleTrackFinished()
                    }
                } else {
                    stalledCheckTicks = 0
                    lastCallbackCount = NativeAudioEngine.getCallbackCount()
                }
                delay(65L)
            }
        }
    }

    private fun posMsSafe(st: PlayerUiState): Long = st.durationMs.coerceAtLeast(1L)

    fun clearLoadError() {
        _uiState.update { it.copy(loadError = null) }
    }

    fun loadAndPlayTrack(track: TrackEntity, autoPlay: Boolean = true) {
        val myGen = loadGeneration.incrementAndGet()
        activeLoadJob?.cancel()
        activeStreamJob?.cancel()
        activeWaveformJob?.cancel()
        stopFallbackAudioTrack()
        NativeAudioEngine.pause()

        activeLoadJob = scope.launch {
            loadMutex.withLock {
                if (loadGeneration.get() != myGen) return@withLock

                _uiState.update {
                    it.copy(
                        currentTrack = track,
                        isLoadingTrack = true,
                        loadError = null,
                        isPlaying = false,
                        positionMs = 0L,
                        durationMs = track.durationMs.coerceAtLeast(0L),
                        waveformPeaks = FloatArray(0)
                    )
                }

                try {
                    // 1. Validate URI permission, file readability, non-empty size & audio stream
                    val meta = withContext(Dispatchers.IO) {
                        AudioDecoder.validateAndInspect(context, track.uriString)
                    }
                    ensureActive()
                    if (loadGeneration.get() != myGen) return@withLock

                    // 2. Initialize Oboe stream first (on IO/worker) to learn optimal device sample rate
                    val oboeReady = withContext(Dispatchers.IO) {
                        NativeAudioEngine.init(0, 0)
                    }
                    val targetSampleRate = if (oboeReady) {
                        NativeAudioEngine.getStreamSampleRate()
                    } else {
                        48000
                    }

                    val effectiveDurationMs = if (meta.durationMs > 0L) meta.durationMs else track.durationMs
                    val estFrames = ((effectiveDurationMs / 1000.0) * targetSampleRate).toLong().coerceAtLeast(0L)
                    NativeAudioEngine.beginStreamingTrack(targetSampleRate, estFrames)
                    pushDspToNative(_uiState.value.dspState)

                    val controller = StreamingDecodeController()
                    activeDecodeController = controller
                    val initialReadyDeferred = CompletableDeferred<Unit>()

                    // 3. Start streaming decoder coroutine (feeds C++ ring buffer progressively)
                    activeStreamJob = scope.launch(Dispatchers.IO) {
                        try {
                            AudioDecoder.streamDecodeToEngine(
                                context = context,
                                uriString = track.uriString,
                                targetSampleRate = targetSampleRate,
                                controller = controller,
                                shouldPauseProduction = {
                                    NativeAudioEngine.getBufferedAheadMs() > 14_000.0
                                },
                                onMetadata = { durMs, _ ->
                                    if (loadGeneration.get() == myGen && durMs > 0L) {
                                        _uiState.update { it.copy(durationMs = durMs) }
                                    }
                                },
                                onPushChunk = { pcm, frames ->
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.pushStreamPcm(pcm, frames)
                                    }
                                },
                                onInitialReady = {
                                    initialReadyDeferred.complete(Unit)
                                },
                                onSeekReset = { actualFrame ->
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.resetForSeek(actualFrame)
                                    }
                                },
                                onEofReached = {
                                    if (loadGeneration.get() == myGen) {
                                        NativeAudioEngine.markStreamEof()
                                        val actualDur = NativeAudioEngine.getDurationMs().toLong()
                                        if (actualDur > 0L) {
                                            _uiState.update { it.copy(durationMs = actualDur) }
                                        }
                                    }
                                }
                            )
                        } catch (ce: CancellationException) {
                            initialReadyDeferred.cancel(ce)
                            throw ce
                        } catch (t: Throwable) {
                            if (!initialReadyDeferred.isCompleted) {
                                initialReadyDeferred.completeExceptionally(t)
                            } else if (loadGeneration.get() == myGen) {
                                _uiState.update {
                                    it.copy(
                                        isLoadingTrack = false,
                                        isPlaying = false,
                                        loadError = t.message ?: "Audio decoding error"
                                    )
                                }
                            }
                        }
                    }

                    // 4. Wait with hard timeout for initial playable frames (never hang forever!)
                    withTimeout(12_000L) {
                        initialReadyDeferred.await()
                    }
                    ensureActive()
                    if (loadGeneration.get() != myGen) return@withLock

                    // 5. Loading succeeded! Clear loading indicator & start actual playback
                    _uiState.update {
                        it.copy(
                            isLoadingTrack = false,
                            loadError = null,
                            durationMs = it.durationMs.coerceAtLeast(NativeAudioEngine.getDurationMs().toLong())
                        )
                    }

                    settingsRepo.setLastTrackId(track.id)
                    repository.recordPlayback(track.id, 0L)

                    if (autoPlay) {
                        startPlaybackVerified(oboePreferred = oboeReady)
                    } else {
                        notifyService()
                    }

                    // 6. Generate/load waveform bars asynchronously without blocking playback
                    launchWaveformLoad(track, myGen)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    activeStreamJob?.cancel()
                    NativeAudioEngine.clearTrack()
                    if (loadGeneration.get() == myGen) {
                        _uiState.update {
                            it.copy(
                                isLoadingTrack = false,
                                isPlaying = false,
                                loadError = t.message ?: "Unable to play audio file"
                            )
                        }
                        notifyService()
                    }
                } finally {
                    if (loadGeneration.get() == myGen && _uiState.value.isLoadingTrack) {
                        _uiState.update { it.copy(isLoadingTrack = false) }
                    }
                }
            }
        }
    }

    private fun launchWaveformLoad(track: TrackEntity, gen: Long) {
        activeWaveformJob?.cancel()
        activeWaveformJob = scope.launch(Dispatchers.IO) {
            val peaksFile = File(context.filesDir, "waveforms/${track.id.hashCode()}.peaks")
            val cached = AudioDecoder.loadPeaksFromFile(peaksFile)
            val peaks = cached ?: AudioDecoder.extractFastWaveformPeaks(context, track.uriString, 96).also {
                AudioDecoder.savePeaksToFile(peaksFile, it)
            }
            if (loadGeneration.get() == gen && isActive) {
                _uiState.update { it.copy(waveformPeaks = peaks) }
            }
        }
    }

    private fun startPlaybackVerified(oboePreferred: Boolean) {
        ensureServiceStarted()
        if (oboePreferred) {
            usingAudioTrackFallback = false
            val started = NativeAudioEngine.play(allowWithoutOboe = false)
            if (started && NativeAudioEngine.isPlaying()) {
                _uiState.update { it.copy(isPlaying = true, loadError = null) }
                notifyService()
                return
            }
        }
        // Fallback to standard Android AudioTrack pulling processed DSP frames from C++
        switchToAudioTrackFallback()
    }

    private fun switchToAudioTrackFallback() {
        if (fallbackAudioTrackJob?.isActive == true) return
        usingAudioTrackFallback = true
        val started = NativeAudioEngine.play(allowWithoutOboe = true)
        if (!started) {
            _uiState.update {
                it.copy(isPlaying = false, loadError = "Audio output engine unavailable")
            }
            return
        }
        _uiState.update { it.copy(isPlaying = true, loadError = null) }
        notifyService()

        val sampleRate = NativeAudioEngine.getStreamSampleRate()
        fallbackAudioTrackJob = scope.launch(Dispatchers.IO) {
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_FLOAT
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBytes * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track?.release() }
                NativeAudioEngine.pause()
                _uiState.update {
                    it.copy(isPlaying = false, loadError = "Unable to open device audio output")
                }
                return@launch
            }

            val blockFrames = 1024
            val buf = FloatArray(blockFrames * 2)
            try {
                track.play()
                while (isActive && NativeAudioEngine.isPlaying()) {
                    val produced = NativeAudioEngine.renderAudioBlock(buf, blockFrames)
                    if (produced > 0) {
                        track.write(buf, 0, produced * 2, AudioTrack.WRITE_BLOCKING)
                    } else {
                        delay(15L)
                    }
                }
            } finally {
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.release() }
            }
        }
    }

    private fun stopFallbackAudioTrack() {
        fallbackAudioTrackJob?.cancel()
        fallbackAudioTrackJob = null
        usingAudioTrackFallback = false
    }

    fun play() {
        val st = _uiState.value
        if (st.currentTrack == null || st.isLoadingTrack) return
        startPlaybackVerified(oboePreferred = !usingAudioTrackFallback)
    }

    fun pause() {
        NativeAudioEngine.pause()
        stopFallbackAudioTrack()
        val pos = NativeAudioEngine.getPositionMs().toLong()
        _uiState.update { it.copy(isPlaying = false, positionMs = pos) }
        _uiState.value.currentTrack?.let { t ->
            scope.launch { repository.recordPlayback(t.id, pos) }
        }
        notifyService()
    }

    fun togglePlayPause() {
        if (_uiState.value.isLoadingTrack) return
        if (_uiState.value.isPlaying) pause() else play()
    }

    fun stop() {
        NativeAudioEngine.stop()
        stopFallbackAudioTrack()
        _uiState.update { it.copy(isPlaying = false, positionMs = 0L) }
        notifyService()
    }

    fun seekToMs(ms: Long) {
        val dur = _uiState.value.durationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, dur)
        val hitBuffered = NativeAudioEngine.seekInBufferIfAvailable(clamped.toDouble())
        if (!hitBuffered) {
            activeDecodeController?.requestSeek(clamped)
        }
        _uiState.update { it.copy(positionMs = clamped) }
        notifyService()
    }

    fun seekRelativeSeconds(deltaSec: Int) {
        seekToMs(_uiState.value.positionMs + deltaSec * 1000L)
    }

    fun toggleShuffle() {
        val next = !_uiState.value.shuffleEnabled
        _uiState.update { it.copy(shuffleEnabled = next) }
        scope.launch { settingsRepo.updateSettings { it.copy(shuffleEnabled = next) } }
    }

    fun cycleRepeatMode() {
        val next = when (_uiState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _uiState.update { it.copy(repeatMode = next) }
        scope.launch { settingsRepo.updateSettings { it.copy(repeatMode = next) } }
    }

    private fun handleTrackFinished() {
        scope.launch {
            val st = _uiState.value
            if (st.repeatMode == RepeatMode.ONE && st.currentTrack != null) {
                seekToMs(0L)
                play()
                return@launch
            }
            skipToNext(fromAutoFinish = true)
        }
    }

    fun skipToNext(fromAutoFinish: Boolean = false) {
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val orderedIds = if (queue.isNotEmpty()) queue.map { it.trackId } else allTracks.map { it.id }
            if (orderedIds.isEmpty()) return@launch

            val currentId = _uiState.value.currentTrack?.id
            val nextId = if (_uiState.value.shuffleEnabled && orderedIds.size > 1) {
                orderedIds.filter { it != currentId }.random()
            } else {
                val idx = orderedIds.indexOf(currentId)
                if (idx < 0) orderedIds.first()
                else if (idx + 1 < orderedIds.size) orderedIds[idx + 1]
                else if (_uiState.value.repeatMode == RepeatMode.ALL || !fromAutoFinish) orderedIds.first()
                else {
                    _uiState.update { it.copy(isPlaying = false) }
                    notifyService()
                    return@launch
                }
            }
            allTracks.find { it.id == nextId }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun skipToPrevious() {
        if (_uiState.value.positionMs > 4000L) {
            seekToMs(0L)
            return
        }
        scope.launch {
            val queue = repository.queueItems.first()
            val allTracks = repository.allTracks.first()
            val orderedIds = if (queue.isNotEmpty()) queue.map { it.trackId } else allTracks.map { it.id }
            if (orderedIds.isEmpty()) return@launch
            val idx = orderedIds.indexOf(_uiState.value.currentTrack?.id)
            val prevIdx = if (idx <= 0) orderedIds.lastIndex else idx - 1
            allTracks.find { it.id == orderedIds[prevIdx] }?.let { loadAndPlayTrack(it, autoPlay = true) }
        }
    }

    fun applyDspState(newState: AudioProcessingState) {
        val clamped = newState.copy(
            tempoPercent = newState.tempoPercent.coerceIn(15f, 500f),
            pitchSemitones = newState.pitchSemitones.coerceIn(-24f, 24f)
        )
        _uiState.update { it.copy(dspState = clamped) }
        pushDspToNative(clamped)
        scope.launch {
            settingsRepo.updateSettings {
                it.copy(
                    tempoPercent = clamped.tempoPercent,
                    pitchSemitones = clamped.pitchSemitones,
                    reverbEnabled = clamped.reverbEnabled,
                    reverbPreset = clamped.reverbPreset
                )
            }
        }
        notifyService()
    }

    private fun pushDspToNative(s: AudioProcessingState) {
        NativeAudioEngine.setTimePitchParams(s.tempoPercent, s.pitchSemitones)
        NativeAudioEngine.setReverbParams(
            enabled = s.reverbEnabled,
            roomSize = s.reverbPreset.roomSize,
            damping = s.reverbPreset.damping,
            mix = s.reverbPreset.mix
        )
    }
}
