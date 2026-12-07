# SoloFrames

A fast, lightweight Android camera app with live OpenGL ES 2.0 film color grading, `.cube` 3D LUT support, gyro/accelerometer anti-shake stabilization, face tracking, and adaptive Low/Mid/High device tiering.

## Features
- **Live OpenGL Color Grading**: Instant Auto grading + built-in film looks + `.cube` 3D LUTs.
- **In-App Open-Source `.cube` Library**: Download MIT-licensed film LUTs directly inside the app.
- **Universal Anti-Shake (Steady)**: Real-time gyroscope (and accelerometer fallback) EIS + hardware OIS.
- **Video & Photo Formats**: `720p` / `1080p` / `4K`, `24` / `30` / `60 fps`, and `9:16` / `16:9` / `4:3` / `1:1` / `21:9` aspect ratios.
- **Face Tracking & Hold-to-Lock AF/AE**: Smooth face tracking with tap-to-focus and long-press AF/AE lock.

## Build
```bash
./gradlew assembleDebug
```
