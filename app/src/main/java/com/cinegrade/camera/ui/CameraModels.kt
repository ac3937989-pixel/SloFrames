package com.cinegrade.camera.ui

import com.cinegrade.camera.color.AutoSceneAnalysis
import com.cinegrade.camera.color.CinemaLutPreset
import com.cinegrade.camera.color.CinemaPresets
import com.cinegrade.camera.color.CubeLut3D
import com.cinegrade.camera.color.GradingMode
import com.cinegrade.camera.color.ResolvedGradeParams
import com.cinegrade.camera.device.CaptureAspectRatio
import com.cinegrade.camera.device.DeviceCameraMode
import com.cinegrade.camera.device.DeviceCameraProfile
import com.cinegrade.camera.device.TrackedFaceBox
import com.cinegrade.camera.device.VideoFps
import com.cinegrade.camera.device.VideoResolution
import com.cinegrade.camera.storage.CapturedPhotoResult

enum class FlashOption(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On")
}

data class CameraUiState(
    val isFrontCamera: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val minZoom: Float = 0.6f,
    val maxZoom: Float = 8.0f,
    val flashOption: FlashOption = FlashOption.OFF,

    // Device-adaptive hardware capabilities & OEM camera modes
    val deviceProfile: DeviceCameraProfile = DeviceCameraProfile(),
    val activeCameraMode: DeviceCameraMode = DeviceCameraMode.PHOTO,
    val highResQuality: Boolean = false,
    val videoResolution: VideoResolution = VideoResolution.FHD_1080,
    val videoFps: VideoFps = VideoFps.FPS_30,
    val aspectRatio: CaptureAspectRatio = CaptureAspectRatio.RATIO_9_16,
    val formatMenuOpen: Boolean = false,

    // Color-grading choices & imported .cube LUTs
    val gradingMode: GradingMode = GradingMode.SMART_AUTO,
    val selectedPreset: CinemaLutPreset = CinemaPresets.CANON_CLEAN,
    val importedLuts: List<CubeLut3D> = emptyList(),
    val selectedCubeLut: CubeLut3D? = null,
    val lutStoreOpen: Boolean = false,
    val downloadingLutId: String? = null,
    val gradeIntensity: Float = 0.88f,
    val liveGradedPreview: Boolean = true,
    val keepOriginal: Boolean = false,
    val showGrid: Boolean = false,
    val settingsOpen: Boolean = false,
    val isFocusLocked: Boolean = false,
    val faceTrackingEnabled: Boolean = true,
    val trackedFaces: List<TrackedFaceBox> = emptyList(),
    val antiShakeEnabled: Boolean = false,
    val isVideoMode: Boolean = false,
    val isRecording: Boolean = false,
    val recordingSeconds: Int = 0,
    val lastSavedVideoUri: android.net.Uri? = null,
    val lastSavedMediaUri: android.net.Uri? = null,
    val lastSavedIsVideo: Boolean = false,

    // Live analysis & capture state
    val liveAnalysis: AutoSceneAnalysis = AutoSceneAnalysis(),
    val resolvedParams: ResolvedGradeParams = ResolvedGradeParams(),
    val isCapturing: Boolean = false,
    val shutterFlashTick: Int = 0,
    val lastCaptured: CapturedPhotoResult? = null,
    val statusToast: String? = null
)
