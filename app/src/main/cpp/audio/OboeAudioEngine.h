#pragma once

#include <oboe/Oboe.h>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <vector>
#include "../dsp/EffectsChain.h"
#include "../dsp/TimePitchProcessor.h"

namespace musicspeed {

class OboeAudioEngine : public oboe::AudioStreamDataCallback,
                        public oboe::AudioStreamErrorCallback {
public:
    OboeAudioEngine();
    ~OboeAudioEngine() override;

    bool initStream(int preferredSampleRate = 0, int framesPerBurst = 0);
    void closeStream();
    bool isStreamOpen() const;
    int getStreamSampleRate() const { return streamSampleRate_.load(); }
    int64_t getCallbackCount() const { return callbackCount_.load(); }

    // Streaming track buffer API
    void beginStreamingTrack(int sampleRate, int64_t estimatedTotalFrames);
    void pushStreamPcm(const float* stereoPcm, int numFrames);
    void markStreamEof();
    void resetForSeek(int64_t targetFrame);
    bool seekInBufferIfAvailable(double positionMs);
    double getBufferedAheadMs() const;

    // Direct load helper (used in tests / short buffers)
    void loadTrackPcm(const float* stereoPcm, int numFrames, int sampleRate);
    void clearTrack();

    // Transport
    bool play(bool allowWithoutOboe = false);
    void pause();
    void stop();
    void seekToMs(double positionMs);
    bool isPlaying() const { return isPlaying_.load(); }
    double getPositionMs() const;
    double getDurationMs() const;
    bool consumeTrackFinished();

    // DSP Parameters
    void setTimePitchParams(float tempoPercent, float pitchSemitones);
    void setReverbParams(bool enabled, float roomSize, float damping, float mix);

    // Pull processed block (also usable by Kotlin AudioTrack fallback if Oboe fails)
    int renderAudioBlock(float* outStereo, int numFrames);

    // Oboe callbacks
    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* audioStream,
        void* audioData,
        int32_t numFrames
    ) override;

    void onErrorAfterClose(oboe::AudioStream* audioStream, oboe::Result error) override;

private:
    bool openStreamWithFallback(int preferredSampleRate, int framesPerBurst);
    void applyPendingParams();
    int readRingFramesLocked(int64_t startFrame, float* dstStereo, int numFrames) const;

    // 24 seconds stereo ring capacity @ 48kHz (~9.2 MB total RAM)
    static constexpr int64_t kRingCapacityFrames = 48000LL * 24LL;
    static constexpr int kMaxStagingFrames = 4096;

    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<int> streamSampleRate_{48000};
    std::atomic<int> sourceSampleRate_{48000};
    std::atomic<int64_t> callbackCount_{0};

    mutable std::mutex dataMutex_;
    std::vector<float> ringBuf_;
    int64_t ringStartFrame_ = 0;
    int64_t ringWriteFrame_ = 0;
    int64_t expectedTotalFrames_ = 0;
    bool eofReached_ = false;

    std::atomic<bool> isPlaying_{false};
    std::atomic<bool> trackFinished_{false};
    std::atomic<int64_t> currentFrame_{0};

    std::mutex paramMutex_;
    std::atomic<bool> paramsDirty_{true};
    float tempoRatio_ = 1.0f;
    float pitchSemitones_ = 0.0f;
    ReverbParams reverbParams_{};

    TimePitchProcessor timePitch_;
    EffectsChain effects_;

    std::vector<float> rawReadBuf_;
    std::vector<float> processedBuf_;
};

} // namespace musicspeed
