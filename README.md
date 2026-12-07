# SoloFrames

**SoloFrames** is a fast, lightweight Android camera app with live OpenGL ES 2.0 film color grading, `.cube` 3D LUT support, universal gyro/accelerometer anti-shake stabilization, face tracking, and automatic Low/Mid/High device tiering.

---

## Features
- **Live OpenGL Color Grading**: Instant scene-adaptive **Auto** grading, built-in film looks (*Canon Clean*, *Shine*, *Beige*, *Foliage*, *Ultra Water*, *VSCO*, *Warm Light*, *City Film*, *Blue Night*, *Monochrome*), and real-time `.cube` 3D LUT rendering.
- **In-App Open-Source `.cube` Library**: Tap **`+.cube`** to browse, download, and apply MIT-licensed film LUTs (*Fuji Velvia 50*, *Fuji Provia 100F*, *Fuji Astia 100F*, *Fuji Superia X-Pro*, *Kodak Ektachrome VS*, *Agfa Precisa 100*, *Fuji Neopan Acros*, *Ilford HP5 Plus*, *Kodak T-Max 100*) directly inside the app — or import your own `.cube` files from device storage.
- **Universal Anti-Shake (`Steady`)**: Real-time gyroscope EIS (with accelerometer fallback on devices without a gyro) + hardware OIS, off by default until you toggle it on.
- **Video & Photo Formats**: Choose `720p` / `1080p` / `4K`, `24` / `30` / `60 fps`, and `9:16` / `16:9` / `4:3` / `1:1` / `21:9` aspect ratios, automatically adapted to your device's hardware capabilities.
- **Face Tracking & Hold-to-Lock AF/AE**: Smooth face tracking, tap-to-focus, and long-press AF/AE lock that auto-hides cleanly.
- **System Gallery Integration**: Tap the bottom-left thumbnail to open your latest photo or video directly in your phone's built-in Gallery app.
- **Universal Device Support (`LOW` / `MID` / `HIGH` Tiers)**: Automatically scales photo decoding, threading, and analyzer cadence so it runs smoothly on budget, mid-range, and flagship Android phones (`Android 8.0+` / API 26+).

---

## Download & Install
1. Go to [**Releases**](https://github.com/ac3937989-pixel/SloFrames/releases) and download `SoloFrames-Universal.apk`.
2. Open the APK on your Android phone (Android 8.0+) and allow **Install unknown apps** if prompted.

*(Click **Watch → Custom → Releases** at the top of this repository to get notified whenever a new update is published.)*

---

## Build from Source
```bash
git clone https://github.com/ac3937989-pixel/SloFrames.git
cd SloFrames
./gradlew assembleDebug
```
