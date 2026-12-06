# Music Speed Changer

An offline, professional Android audio speed, pitch, formant, EQ, effects, waveform editor, recorder, exporter, and AI stem separation studio built with **Kotlin**, **Jetpack Compose (Material 3)**, **C++17**, **JNI**, **Google Oboe**, **Room**, **DataStore**, **MediaSession**, and **ONNX Runtime Mobile**.

## Key Features

- **Independent Tempo (15%–500%) & Pitch (-24 to +24 st)** via custom C++17 WSOLA time-stretching + cubic Hermite resampling
- **Join Tempo & Pitch (Rate Mode)** for vinyl-style coupled playback
- **STFT Cepstral Formant Correction** (Auto & Manual -12 to +12 st)
- **PrecisionSlider Controls** across every numeric parameter with synchronized `-` / `+` buttons, hold-to-repeat, manual keyboard entry, and reset
- **Interactive Waveform Editor** with cached peaks, zoom, scroll/seek, beat grid, A-B looping (beat snap, measure/beat shift, saved loops), and persistent markers
- **On-Device BPM, Beat Offset, Musical Key & A4 Tuning Detection** with confidence indicators
- **Audio-Thread Studio Metronome** with 4 click sounds, time signatures, count-in, and BPM sync
- **8-Band Biquad Graphic EQ** & **10 Real-Time Audio Effects** (Reverb, Echo w/ BPM sync, Flanger w/ BPM sync, Compressor, Limiter, Vocal Reducer, Preamp, Stereo Balance, Mono, Stereo Invert)
- **Offline AI Track Splitter** via ONNX Runtime Mobile (4-stem & optional 6-stem mixer with Volume, Mute, Solo)
- **Reverse Playback, Audio Recorder (WAV/M4A), & Multi-Format Offline Exporter (WAV, AAC/M4A, FLAC, OGG)**
- **Customizable Editor Layouts** (8 presets + 20 individual component visibility switches)
- **Background Playback Service** with MediaSession, lock-screen controls, audio focus, and Bluetooth/headphone handling

## Build Instructions

```bash
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
```

See `docs/MODEL_INSTALLATION.md` for loading offline `.onnx` stem separation weights.
