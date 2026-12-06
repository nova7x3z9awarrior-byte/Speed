package com.example.musicspeed.dsp

import android.util.Log

object NativeAudioEngine {
    private const val TAG = "NativeAudioEngine"

    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("musicspeed_dsp")
            isLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native library not loaded (expected in JVM unit tests): ${e.message}")
            isLoaded = false
        }
    }

    fun init(sampleRate: Int = 0, framesPerBurst: Int = 0): Boolean {
        if (!isLoaded) return false
        return nativeInit(sampleRate, framesPerBurst)
    }

    fun close() {
        if (isLoaded) nativeClose()
    }

    fun getStreamSampleRate(): Int {
        if (!isLoaded) return 48000
        return nativeGetStreamSampleRate().coerceIn(8000, 192000)
    }

    fun getCallbackCount(): Long = if (isLoaded) nativeGetCallbackCount() else 0L

    fun beginStreamingTrack(sampleRate: Int, estimatedTotalFrames: Long) {
        if (isLoaded) nativeBeginStreamingTrack(sampleRate, estimatedTotalFrames)
    }

    fun pushStreamPcm(pcmStereo: FloatArray, numFrames: Int) {
        if (isLoaded && numFrames > 0) nativePushStreamPcm(pcmStereo, numFrames)
    }

    fun markStreamEof() {
        if (isLoaded) nativeMarkStreamEof()
    }

    fun resetForSeek(targetFrame: Long) {
        if (isLoaded) nativeResetForSeek(targetFrame)
    }

    fun seekInBufferIfAvailable(positionMs: Double): Boolean {
        return isLoaded && nativeSeekInBufferIfAvailable(positionMs)
    }

    fun getBufferedAheadMs(): Double {
        return if (isLoaded) nativeGetBufferedAheadMs() else 0.0
    }

    fun clearTrack() {
        if (isLoaded) nativeClearTrack()
    }

    fun play(allowWithoutOboe: Boolean = false): Boolean {
        return isLoaded && nativePlay(allowWithoutOboe)
    }

    fun pause() {
        if (isLoaded) nativePause()
    }

    fun stop() {
        if (isLoaded) nativeStop()
    }

    fun isPlaying(): Boolean = isLoaded && nativeIsPlaying()

    fun getPositionMs(): Double = if (isLoaded) nativeGetPositionMs() else 0.0

    fun getDurationMs(): Double = if (isLoaded) nativeGetDurationMs() else 0.0

    fun consumeTrackFinished(): Boolean = isLoaded && nativeConsumeTrackFinished()

    fun setTimePitchParams(tempoPercent: Float, pitchSemitones: Float) {
        if (isLoaded) nativeSetTimePitchParams(tempoPercent, pitchSemitones)
    }

    fun setReverbParams(enabled: Boolean, roomSize: Float, damping: Float, mix: Float) {
        if (isLoaded) nativeSetReverbParams(enabled, roomSize, damping, mix)
    }

    fun renderAudioBlock(outStereo: FloatArray, numFrames: Int): Int {
        if (!isLoaded || numFrames <= 0) return 0
        return nativeRenderAudioBlock(outStereo, numFrames)
    }

    private external fun nativeInit(sampleRate: Int, framesPerBurst: Int): Boolean
    private external fun nativeClose()
    private external fun nativeGetStreamSampleRate(): Int
    private external fun nativeGetCallbackCount(): Long
    private external fun nativeBeginStreamingTrack(sampleRate: Int, estimatedTotalFrames: Long)
    private external fun nativePushStreamPcm(pcmStereo: FloatArray, numFrames: Int)
    private external fun nativeMarkStreamEof()
    private external fun nativeResetForSeek(targetFrame: Long)
    private external fun nativeSeekInBufferIfAvailable(positionMs: Double): Boolean
    private external fun nativeGetBufferedAheadMs(): Double
    private external fun nativeClearTrack()
    private external fun nativePlay(allowWithoutOboe: Boolean): Boolean
    private external fun nativePause()
    private external fun nativeStop()
    private external fun nativeIsPlaying(): Boolean
    private external fun nativeGetPositionMs(): Double
    private external fun nativeGetDurationMs(): Double
    private external fun nativeConsumeTrackFinished(): Boolean
    private external fun nativeSetTimePitchParams(tempoPercent: Float, pitchSemitones: Float)
    private external fun nativeSetReverbParams(enabled: Boolean, roomSize: Float, damping: Float, mix: Float)
    private external fun nativeRenderAudioBlock(outStereo: FloatArray, numFrames: Int): Int
}
