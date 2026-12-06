# Offline AI Stem Separation — Model Installation Guide

Music Speed Changer runs **100% offline** stem separation using **ONNX Runtime Mobile** (`com.microsoft.onnxruntime:onnxruntime-android`) with CPU, XNNPACK, and optional Android NNAPI acceleration.

## Supported Model Architectures

1. **4-Stem Models (Recommended for 6 GB RAM devices like Infinix Hot 50i):**
   - Outputs: **Vocals, Drums, Bass, Other**
   - Compatible families: **Demucs v4 / HTDemucs** (exported to ONNX time-domain stereo `[1, 2, chunkSamples]` -> `[1, 4, 2, chunkSamples]`) or **BS-RoFormer** ONNX exports.

2. **6-Stem Models (Optional, Higher Memory):**
   - Outputs: **Vocals, Drums, Bass, Piano, Guitar, Other**
   - Recommended for devices with 6 GB+ RAM and Low-Memory Chunked Mode enabled.

## How to Install a Model Locally

1. Download or export your `.onnx` model weights file (e.g., `htdemucs_4stem_fp32.onnx` or `htdemucs_int8.onnx`) to your Android device's Downloads folder.
2. Open **Studio -> AI Stems** in Music Speed Changer.
3. Tap **Import .onnx**, choose **4 Stems** or **6 Stems** and model family, and pick the `.onnx` file using Android's file picker.
4. The app validates the ONNX graph locally and stores it in private app storage (`files/ai_models/`). No internet connection is ever used.

## Performance Tips

- Enable **Low-Memory Chunked Mode** on 4 GB–6 GB RAM devices to process shorter 4-second overlapping chunks with Hann crossfades.
- Keep **NNAPI** enabled on Android 9+ devices with supported NPUs; disable it if your device SoC exhibits driver fallback overhead.
