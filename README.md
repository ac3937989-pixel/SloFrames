<div align="center">

# SoloFrames

**Instant Filmic Color Grading & Steady Camera for Every Android Device**

[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Compose%20%2B%20Coroutines-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![OpenGL ES](https://img.shields.io/badge/OpenGL%20ES-2.0%20Live%20LUT-5586A4?style=for-the-badge&logo=opengl&logoColor=white)](https://www.khronos.org/opengles/)
[![Release](https://img.shields.io/github/v/release/ac3937989-pixel/SloFrames?style=for-the-badge&color=FFD60A)](https://github.com/ac3937989-pixel/SloFrames/releases)

[Download APK](https://github.com/ac3937989-pixel/SloFrames/releases) · [Report Bug](https://github.com/ac3937989-pixel/SloFrames/issues)

</div>

---

## Overview

**SoloFrames** is a fast, lightweight Android camera app built with **CameraX**, **Jetpack Compose**, and **OpenGL ES 2.0**. It delivers real-time filmic color grading, `.cube` 3D LUT support, and universal gyro/accelerometer stabilization in a clean, translucent iPhone-inspired interface — automatically scaling across **Low**, **Mid**, and **High-end** Android devices.

---

## Key Capabilities

| Feature | Details |
| :--- | :--- |
| **Live OpenGL Grading** | Real-time scene-adaptive **Auto** mode + 10 curated filmic looks (*Canon Clean*, *Shine*, *Beige*, *Foliage*, *Ultra Water*, *VSCO*, *Warm Light*, *City Film*, *Blue Night*, *Monochrome*) |
| **In-App `.cube` Library** | Tap **`+.cube`** to download and apply MIT-licensed 3D film LUTs (*Fuji Velvia 50*, *Provia 100F*, *Astia 100F*, *Superia X-Pro*, *Kodak Ektachrome VS*, *T-Max 100*, *Ilford HP5 Plus*, etc.) directly inside the app, or import local `.cube` files |
| **Universal `Steady` EIS** | Real-time gyroscope stabilization (with accelerometer fallback on gyro-less phones) + hardware OIS, off by default until toggled on |
| **Pro Format Controls** | `720p` / `1080p` / `4K`, `24` / `30` / `60 fps`, and `9:16` / `16:9` / `4:3` / `1:1` / `21:9` — dynamically probed against device encoder & sensor limits |
| **Focus & Face Tracking** | Smooth ML Kit face tracking, tap-to-focus, and long-press **AF/AE Lock** with auto-hiding translucent reticle |
| **Adaptive Device Tiers** | Automatic `LOW` / `MID` / `HIGH` tiering scales JPEG decode edges, thread pools, and analyzer cadence to prevent lag and OOM on any phone |
| **System Gallery** | One-tap thumbnail opens your latest photo or video directly in your device's built-in Gallery |

---

## Architecture

```text
app/src/main/java/com/cinegrade/camera/
├── color/      # Linear-light ColorGradeEngine, SmartAutoGrader, CubeLut parser & catalog
├── device/     # DeviceTier & capability prober, AntiShakeStabilizer, FaceTrackerHelper, CaptureFormatModels
├── gl/         # CinemaGLSurfaceView (dual-surface EGL14 recording) & CinemaShaders (GLSL ES 2.0)
├── storage/    # PhotoStorage (OOM-safe decode & MediaStore) & VideoRecorderHelper (HEVC/H.264 fallbacks)
└── ui/         # Jetpack Compose translucent HUD, CameraViewModel & CameraX lifecycle binding
```

---

## Download & Install

1. Download **`SoloFrames-Universal.apk`** from [**Releases**](https://github.com/ac3937989-pixel/SloFrames/releases).
2. Open the APK on your Android device (**Android 8.0+**) and allow **Install unknown apps** if prompted.

> **Tip:** Click **Watch → Custom → Releases** at the top right of this repository to get notified whenever a new version is published.

---

## Build from Source

```bash
git clone https://github.com/ac3937989-pixel/SloFrames.git
cd SloFrames
./gradlew testDebugUnitTest assembleDebug
```
