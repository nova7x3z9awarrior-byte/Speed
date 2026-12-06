package com.example.musicspeed.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class TrackMetadataInfo(
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val mimeType: String
)

class StreamingDecodeController {
    private val pendingSeekMs = AtomicLong(-1L)

    fun requestSeek(positionMs: Long) {
        pendingSeekMs.set(positionMs.coerceAtLeast(0L))
    }

    internal fun pollSeekMs(): Long = pendingSeekMs.getAndSet(-1L)
}

object AudioDecoder {
    private const val INITIAL_READY_FRAMES = 22_050 // ~0.46s at 48kHz -> fast playback startup
    private const val PUSH_BATCH_FRAMES = 4_096
    private const val MAX_STALL_ITERATIONS = 450 // ~4.5 seconds max codec stall before failing cleanly

    /**
     * Validates that the URI points to a readable, non-empty audio file and extracts format metadata.
     */
    fun validateAndInspect(context: Context, uriString: String): TrackMetadataInfo {
        require(uriString.isNotBlank()) { "Audio file URI is empty" }
        val uri = Uri.parse(uriString)
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null

        try {
            pfd = openValidatedSource(context, uri, extractor)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && inputFormat != null) {
                "Unsupported file: no audio stream found"
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: "audio/unknown"
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            require(sampleRate in 8000..192000) { "Unsupported sample rate: $sampleRate Hz" }
            require(channels in 1..8) { "Unsupported channel count: $channels" }

            return TrackMetadataInfo(
                durationMs = (durationUs / 1000L).coerceAtLeast(0L),
                sampleRate = sampleRate,
                channels = channels,
                mimeType = mime
            )
        } finally {
            runCatching { extractor.release() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Streams decoded stereo PCM chunks directly to the native audio engine ring buffer.
     * Fires [onInitialReady] once the first ~0.5s (or full short track) is decoded so playback starts
     * immediately without waiting to decode the entire song into RAM.
     */
    suspend fun streamDecodeToEngine(
        context: Context,
        uriString: String,
        targetSampleRate: Int,
        controller: StreamingDecodeController,
        shouldPauseProduction: () -> Boolean,
        onMetadata: (durationMs: Long, estimatedTargetFrames: Long) -> Unit,
        onPushChunk: (pcmStereo: FloatArray, numFrames: Int) -> Unit,
        onInitialReady: () -> Unit,
        onSeekReset: (actualTargetFrame: Long) -> Unit,
        onEofReached: () -> Unit
    ) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null

        try {
            pfd = openValidatedSource(context, uri, extractor)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && inputFormat != null) {
                "Unsupported file: no audio track found"
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Missing audio MIME type")

            var srcSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetSampleRate
            var srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            var pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val durationMs = (durationUs / 1000L).coerceAtLeast(0L)
            val estimatedTargetFrames = ((durationMs / 1000.0) * targetSampleRate).toLong().coerceAtLeast(0L)
            onMetadata(durationMs, estimatedTargetFrames)

            val codec = try {
                MediaCodec.createDecoderByType(mime).apply {
                    configure(inputFormat, null, null, 0)
                    start()
                }
            } catch (e: Exception) {
                throw IllegalStateException("Cannot initialize audio decoder for $mime: ${e.message}", e)
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var initialReadyFired = false
            var totalDecodedTargetFrames = 0L
            var noProgressCount = 0

            val stagingStereo = FloatArray(PUSH_BATCH_FRAMES * 2)
            var stagingFrames = 0
            var resamplerPhase = 0.0
            var lastResampleL = 0f
            var lastResampleR = 0f

            fun flushStaging() {
                if (stagingFrames > 0) {
                    onPushChunk(stagingStereo, stagingFrames)
                    totalDecodedTargetFrames += stagingFrames
                    stagingFrames = 0
                    if (!initialReadyFired && totalDecodedTargetFrames >= INITIAL_READY_FRAMES) {
                        initialReadyFired = true
                        onInitialReady()
                    }
                }
            }

            try {
                while (true) {
                    currentCoroutineContext().ensureActive()

                    // Handle pending seek even after EOF so user can scrub back into a finished track
                    val seekMs = controller.pollSeekMs()
                    if (seekMs >= 0L) {
                        val seekUs = seekMs * 1000L
                        extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                        runCatching { codec.flush() }
                        val actualUs = extractor.sampleTime.coerceAtLeast(0L)
                        val actualFrame = ((actualUs / 1_000_000.0) * targetSampleRate).toLong().coerceAtLeast(0L)
                        stagingFrames = 0
                        resamplerPhase = 0.0
                        lastResampleL = 0f
                        lastResampleR = 0f
                        inputDone = false
                        outputDone = false
                        noProgressCount = 0
                        onSeekReset(actualFrame)
                        continue
                    }

                    if (outputDone) {
                        flushStaging()
                        if (!initialReadyFired) {
                            if (totalDecodedTargetFrames <= 0L) {
                                throw IllegalStateException("Audio file produced no playable audio frames")
                            }
                            initialReadyFired = true
                            onInitialReady()
                        }
                        onEofReached()

                        // Stay alive quietly while track is loaded in case user seeks after EOF
                        while (controller.pollSeekMs().also { pending ->
                                if (pending >= 0L) {
                                    controller.requestSeek(pending)
                                }
                            } < 0L
                        ) {
                            currentCoroutineContext().ensureActive()
                            delay(80L)
                        }
                        continue
                    }

                    // Pace decoding once ring buffer has plenty of lookahead (>= 14s)
                    if (initialReadyFired && shouldPauseProduction()) {
                        delay(40L)
                        continue
                    }

                    var madeProgress = false

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime.coerceAtLeast(0L)
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                }
                                madeProgress = true
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                val decodedSrc = decodePcmBufferToStereoFloat(
                                    buffer = outBuf,
                                    offset = bufferInfo.offset,
                                    size = bufferInfo.size,
                                    channels = srcChannels,
                                    pcmEncoding = pcmEncoding
                                )
                                val srcFrames = decodedSrc.size / 2
                                if (srcFrames > 0) {
                                    madeProgress = true
                                    if (srcSampleRate == targetSampleRate) {
                                        var srcOff = 0
                                        while (srcOff < srcFrames) {
                                            val copy = min(PUSH_BATCH_FRAMES - stagingFrames, srcFrames - srcOff)
                                            System.arraycopy(
                                                decodedSrc,
                                                srcOff * 2,
                                                stagingStereo,
                                                stagingFrames * 2,
                                                copy * 2
                                            )
                                            stagingFrames += copy
                                            srcOff += copy
                                            if (stagingFrames >= PUSH_BATCH_FRAMES) {
                                                flushStaging()
                                            }
                                        }
                                    } else {
                                        val ratio = srcSampleRate.toDouble() / targetSampleRate.toDouble()
                                        var pos = resamplerPhase
                                        while (pos < srcFrames.toDouble()) {
                                            val idx = pos.toInt()
                                            val frac = (pos - idx).toFloat()
                                            val l0 = if (idx == 0 && pos < 0.0) lastResampleL else decodedSrc[idx * 2]
                                            val r0 = if (idx == 0 && pos < 0.0) lastResampleR else decodedSrc[idx * 2 + 1]
                                            val nextIdx = min(srcFrames - 1, idx + 1)
                                            val l1 = decodedSrc[nextIdx * 2]
                                            val r1 = decodedSrc[nextIdx * 2 + 1]
                                            stagingStereo[stagingFrames * 2] = l0 * (1f - frac) + l1 * frac
                                            stagingStereo[stagingFrames * 2 + 1] = r0 * (1f - frac) + r1 * frac
                                            stagingFrames++
                                            if (stagingFrames >= PUSH_BATCH_FRAMES) {
                                                flushStaging()
                                            }
                                            pos += ratio
                                        }
                                        resamplerPhase = pos - srcFrames.toDouble()
                                        lastResampleL = decodedSrc[(srcFrames - 1) * 2]
                                        lastResampleR = decodedSrc[(srcFrames - 1) * 2 + 1]
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                                madeProgress = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = codec.outputFormat
                            if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcSampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                            }
                            if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                            }
                            if (newFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = newFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                            madeProgress = true
                        }
                    }

                    if (madeProgress) {
                        noProgressCount = 0
                    } else {
                        noProgressCount++
                        if (noProgressCount >= MAX_STALL_ITERATIONS) {
                            throw IllegalStateException("Audio decoder timed out before producing audio")
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            runCatching { extractor.release() }
            runCatching { pfd?.close() }
        }
    }

    private fun openValidatedSource(
        context: Context,
        uri: Uri,
        extractor: MediaExtractor
    ): ParcelFileDescriptor? {
        if (uri.scheme == "file") {
            val path = uri.path ?: throw IllegalArgumentException("Invalid file URI")
            val file = File(path)
            if (!file.exists() || !file.isFile) {
                throw IllegalStateException("Audio file not found: ${file.name}")
            }
            if (file.length() <= 0L) {
                throw IllegalStateException("Audio file is empty: ${file.name}")
            }
            extractor.setDataSource(path)
            return null
        }

        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (se: SecurityException) {
            throw IllegalStateException("Permission denied to read audio file", se)
        } catch (e: Exception) {
            null
        }

        if (pfd != null) {
            val statSize = pfd.statSize
            if (statSize == 0L) {
                runCatching { pfd.close() }
                throw IllegalStateException("Audio file is empty")
            }
            extractor.setDataSource(pfd.fileDescriptor)
            return pfd
        }

        extractor.setDataSource(context, uri, null)
        return null
    }

    /**
     * Converts raw MediaCodec PCM bytes (8-bit, 16-bit, 24-bit packed, 32-bit int, or 32-bit float)
     * into normalized [-1..1] stereo interleaved floats.
     */
    fun decodePcmBufferToStereoFloat(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        if (size <= 0 || channels <= 0) return FloatArray(0)
        val slice = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        slice.position(offset)
        slice.limit(offset + size)

        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = slice.asFloatBuffer()
                val frames = fb.remaining() / channels
                if (frames <= 0) return FloatArray(0)
                val out = FloatArray(frames * 2)
                for (f in 0 until frames) {
                    val l = fb.get().coerceIn(-1f, 1f)
                    val r = if (channels == 1) l else fb.get().coerceIn(-1f, 1f)
                    for (c in 2 until channels) fb.get()
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val frames = slice.remaining() / channels
                if (frames <= 0) return FloatArray(0)
                val out = FloatArray(frames * 2)
                for (f in 0 until frames) {
                    val l = ((slice.get().toInt() and 0xFF) - 128) / 128f
                    val r = if (channels == 1) l else ((slice.get().toInt() and 0xFF) - 128) / 128f
                    for (c in 2 until channels) slice.get()
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val frames = slice.remaining() / (3 * channels)
                if (frames <= 0) return FloatArray(0)
                val out = FloatArray(frames * 2)
                fun readInt24(): Float {
                    val b0 = slice.get().toInt() and 0xFF
                    val b1 = slice.get().toInt() and 0xFF
                    val b2 = slice.get().toInt() // signed high byte
                    val raw = (b2 shl 16) or (b1 shl 8) or b0
                    return (raw / 8388608f).coerceIn(-1f, 1f)
                }
                for (f in 0 until frames) {
                    val l = readInt24()
                    val r = if (channels == 1) l else readInt24()
                    for (c in 2 until channels) readInt24()
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val ib = slice.asIntBuffer()
                val frames = ib.remaining() / channels
                if (frames <= 0) return FloatArray(0)
                val out = FloatArray(frames * 2)
                for (f in 0 until frames) {
                    val l = (ib.get() / 2147483648f).coerceIn(-1f, 1f)
                    val r = if (channels == 1) l else (ib.get() / 2147483648f).coerceIn(-1f, 1f)
                    for (c in 2 until channels) ib.get()
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
            else -> { // ENCODING_PCM_16BIT
                val sb = slice.asShortBuffer()
                val frames = sb.remaining() / channels
                if (frames <= 0) return FloatArray(0)
                val out = FloatArray(frames * 2)
                for (f in 0 until frames) {
                    val l = sb.get() / 32768f
                    val r = if (channels == 1) l else sb.get() / 32768f
                    for (c in 2 until channels) sb.get()
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
        }
    }

    /**
     * Generates a lightweight ~96-bar waveform envelope in the background via sparse MediaExtractor
     * seeking so waveform display never blocks playback or spikes RAM.
     */
    suspend fun extractFastWaveformPeaks(
        context: Context,
        uriString: String,
        targetBars: Int = 96
    ): FloatArray = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        val peaks = FloatArray(targetBars) { 0.12f }

        try {
            pfd = openValidatedSource(context, uri, extractor)
            var audioIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    format = fmt
                    break
                }
            }
            if (audioIdx < 0 || format == null) return@withContext peaks
            extractor.selectTrack(audioIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext peaks
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            if (durationUs <= 0L) return@withContext peaks

            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2
            var pcmEnc = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            try {
                for (bar in 0 until targetBars) {
                    currentCoroutineContext().ensureActive()
                    val tUs = ((bar + 0.5) / targetBars.toDouble() * durationUs).toLong()
                    extractor.seekTo(tUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()

                    var barPeak = 0f
                    var inputFramesFed = 0
                    var attempts = 0
                    while (attempts < 14) {
                        if (inputFramesFed < 2) {
                            val inIdx = codec.dequeueInputBuffer(4000)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)
                                val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                if (sz >= 0) {
                                    codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                                    extractor.advance()
                                    inputFramesFed++
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputFramesFed = 2
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(info, 4000)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                val stereo = decodePcmBufferToStereoFloat(outBuf, info.offset, info.size, channels, pcmEnc)
                                for (s in stereo) {
                                    val a = abs(s)
                                    if (a > barPeak) barPeak = a
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if (barPeak > 0.01f) break
                        } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val nf = codec.outputFormat
                            if (nf.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                            if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEnc = nf.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        attempts++
                    }
                    peaks[bar] = barPeak.coerceIn(0.06f, 1f)
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Keep clean default bars if sparse seek is unsupported on an exotic container
        } finally {
            runCatching { extractor.release() }
            runCatching { pfd?.close() }
        }
        peaks
    }

    fun computeWaveformPeaks(pcmStereo: FloatArray, numFrames: Int, targetPeaks: Int = 96): FloatArray {
        if (numFrames <= 0 || targetPeaks <= 0) return FloatArray(0)
        val peaks = FloatArray(targetPeaks)
        val framesPerBin = max(1.0, numFrames.toDouble() / targetPeaks.toDouble())
        for (b in 0 until targetPeaks) {
            val start = (b * framesPerBin).toInt().coerceIn(0, numFrames - 1)
            val end = ((b + 1) * framesPerBin).toInt().coerceIn(start + 1, numFrames)
            val step = max(1, (end - start) / 64)
            var peak = 0f
            var idx = start
            while (idx < end) {
                val amp = max(abs(pcmStereo[idx * 2]), abs(pcmStereo[idx * 2 + 1]))
                if (amp > peak) peak = amp
                idx += step
            }
            peaks[b] = peak.coerceIn(0.05f, 1f)
        }
        return peaks
    }

    fun savePeaksToFile(file: File, peaks: FloatArray) {
        file.parentFile?.mkdirs()
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(peaks.size)
            for (p in peaks) out.writeFloat(p)
        }
    }

    fun loadPeaksFromFile(file: File): FloatArray? {
        if (!file.exists()) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { inp ->
                val count = inp.readInt().coerceIn(0, 10000)
                FloatArray(count) { inp.readFloat() }
            }
        }.getOrNull()
    }
}
