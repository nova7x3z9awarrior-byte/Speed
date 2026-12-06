#include <jni.h>
#include <memory>
#include <vector>
#include "../audio/OboeAudioEngine.h"

using namespace musicspeed;

namespace {
std::unique_ptr<OboeAudioEngine> gEngine;

OboeAudioEngine* getEngine() {
    if (!gEngine) {
        gEngine = std::make_unique<OboeAudioEngine>();
    }
    return gEngine.get();
}
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeInit(
    JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate, jint framesPerBurst
) {
    return getEngine()->initStream(sampleRate, framesPerBurst) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeClose(JNIEnv* /*env*/, jobject /*thiz*/) {
    if (gEngine) {
        gEngine->closeStream();
    }
}

JNIEXPORT jint JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetStreamSampleRate(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getStreamSampleRate();
}

JNIEXPORT jlong JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetCallbackCount(JNIEnv* /*env*/, jobject /*thiz*/) {
    return static_cast<jlong>(getEngine()->getCallbackCount());
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeBeginStreamingTrack(
    JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate, jlong estimatedTotalFrames
) {
    getEngine()->beginStreamingTrack(sampleRate, estimatedTotalFrames);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativePushStreamPcm(
    JNIEnv* env, jobject /*thiz*/, jfloatArray pcmStereo, jint numFrames
) {
    if (!pcmStereo || numFrames <= 0) return;
    jfloat* data = env->GetFloatArrayElements(pcmStereo, nullptr);
    if (data) {
        getEngine()->pushStreamPcm(data, numFrames);
        env->ReleaseFloatArrayElements(pcmStereo, data, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeMarkStreamEof(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->markStreamEof();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeResetForSeek(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong targetFrame
) {
    getEngine()->resetForSeek(targetFrame);
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSeekInBufferIfAvailable(
    JNIEnv* /*env*/, jobject /*thiz*/, jdouble positionMs
) {
    return getEngine()->seekInBufferIfAvailable(positionMs) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdouble JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetBufferedAheadMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getBufferedAheadMs();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeClearTrack(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->clearTrack();
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativePlay(
    JNIEnv* /*env*/, jobject /*thiz*/, jboolean allowWithoutOboe
) {
    return getEngine()->play(allowWithoutOboe == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativePause(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->pause();
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeStop(JNIEnv* /*env*/, jobject /*thiz*/) {
    getEngine()->stop();
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeIsPlaying(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->isPlaying() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdouble JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetPositionMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getPositionMs();
}

JNIEXPORT jdouble JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeGetDurationMs(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->getDurationMs();
}

JNIEXPORT jboolean JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeConsumeTrackFinished(JNIEnv* /*env*/, jobject /*thiz*/) {
    return getEngine()->consumeTrackFinished() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetTimePitchParams(
    JNIEnv* /*env*/, jobject /*thiz*/, jfloat tempoPercent, jfloat pitchSemitones
) {
    getEngine()->setTimePitchParams(tempoPercent, pitchSemitones);
}

JNIEXPORT void JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeSetReverbParams(
    JNIEnv* /*env*/, jobject /*thiz*/, jboolean enabled, jfloat roomSize, jfloat damping, jfloat mix
) {
    getEngine()->setReverbParams(enabled == JNI_TRUE, roomSize, damping, mix);
}

JNIEXPORT jint JNICALL
Java_com_example_musicspeed_dsp_NativeAudioEngine_nativeRenderAudioBlock(
    JNIEnv* env, jobject /*thiz*/, jfloatArray outStereo, jint numFrames
) {
    if (!outStereo || numFrames <= 0) return 0;
    jfloat* data = env->GetFloatArrayElements(outStereo, nullptr);
    if (!data) return 0;
    const int produced = getEngine()->renderAudioBlock(data, numFrames);
    env->ReleaseFloatArrayElements(outStereo, data, 0);
    return produced;
}

} // extern "C"
