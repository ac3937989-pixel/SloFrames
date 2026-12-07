package com.cinegrade.camera.ui

import android.app.Application
import android.graphics.Bitmap
import android.media.Image
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinegrade.camera.color.AutoSceneAnalysis
import com.cinegrade.camera.color.CinemaLutPreset
import com.cinegrade.camera.color.ColorGradeEngine
import com.cinegrade.camera.color.CubeLut3D
import com.cinegrade.camera.color.GradingMode
import com.cinegrade.camera.color.LutRepository
import com.cinegrade.camera.color.OnlineCubeLut
import com.cinegrade.camera.color.ResolvedGradeParams
import com.cinegrade.camera.color.SmartAutoGrader
import com.cinegrade.camera.device.CaptureAspectRatio
import com.cinegrade.camera.device.CaptureFormatHelper
import com.cinegrade.camera.device.DeviceCameraMode
import com.cinegrade.camera.device.DeviceCameraProfile
import com.cinegrade.camera.device.DeviceCapabilityProber
import com.cinegrade.camera.device.TrackedFaceBox
import com.cinegrade.camera.device.VideoFps
import com.cinegrade.camera.device.VideoResolution
import com.cinegrade.camera.storage.CapturedPhotoResult
import com.cinegrade.camera.storage.PhotoStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var lastAnalysisMs = 0L
    private var recordingTimerJob: kotlinx.coroutines.Job? = null

    init {
        val detectedTier = DeviceCapabilityProber.detectDeviceTier(application)
        _uiState.update { state ->
            state.copy(deviceProfile = state.deviceProfile.copy(tier = detectedTier))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val saved = LutRepository.loadSavedLuts(getApplication())
            _uiState.update { it.copy(importedLuts = saved) }
        }
        recomputeResolvedParams()
    }

    fun onLiveFrameAvailable(image: Image) {
        val now = System.currentTimeMillis()
        val intervalMs = _uiState.value.deviceProfile.tier.yuvAnalysisIntervalMs
        if (now - lastAnalysisMs < intervalMs) return
        lastAnalysisMs = now

        val rawAnalysis = SmartAutoGrader.analyzeYuvImage(image)
        _uiState.update { state ->
            val smoothed = SmartAutoGrader.smoothAnalysis(state.liveAnalysis, rawAnalysis, alpha = 0.28f)
            val newParams = computeParams(state, smoothed)
            val oldParams = state.resolvedParams
            val paramsChanged = newParams.sceneLabel != oldParams.sceneLabel ||
                kotlin.math.abs(newParams.exposureGain - oldParams.exposureGain) > 0.015f ||
                kotlin.math.abs(newParams.rGain - oldParams.rGain) > 0.012f ||
                kotlin.math.abs(newParams.bGain - oldParams.bGain) > 0.012f ||
                kotlin.math.abs(newParams.shadows - oldParams.shadows) > 0.015f ||
                kotlin.math.abs(newParams.highlights - oldParams.highlights) > 0.015f
            if (!paramsChanged) return@update state
            state.copy(
                liveAnalysis = smoothed,
                resolvedParams = newParams
            )
        }
    }

    private fun computeParams(state: CameraUiState, analysis: AutoSceneAnalysis): ResolvedGradeParams {
        if (!state.liveGradedPreview) {
            return ResolvedGradeParams(intensity = 0f, sceneLabel = analysis.sceneLabel)
        }
        val customLut = state.selectedCubeLut
        if (customLut != null) {
            return ResolvedGradeParams(
                intensity = state.gradeIntensity,
                sceneLabel = customLut.name,
                cubeLut = customLut
            )
        }
        return SmartAutoGrader.resolveGradeParams(
            mode = state.gradingMode,
            preset = state.selectedPreset,
            analysis = analysis,
            intensity = state.gradeIntensity
        )
    }

    private fun recomputeResolvedParams() {
        _uiState.update { state ->
            state.copy(resolvedParams = computeParams(state, state.liveAnalysis))
        }
    }

    fun selectSmartAuto() {
        _uiState.update { state ->
            val next = state.copy(
                gradingMode = GradingMode.SMART_AUTO,
                selectedCubeLut = null
            )
            next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
        }
        showToast("Auto · Adapts to any lighting")
    }

    fun selectPreset(preset: CinemaLutPreset) {
        _uiState.update { state ->
            val next = state.copy(
                selectedPreset = preset,
                selectedCubeLut = null,
                gradingMode = GradingMode.SMART_PLUS_LUT
            )
            next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
        }
        showToast(preset.bestFor)
    }

    fun selectCubeLut(lut: CubeLut3D) {
        _uiState.update { state ->
            val next = state.copy(
                selectedCubeLut = lut,
                gradingMode = GradingMode.LUT_ONLY
            )
            next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
        }
        showToast("3D LUT · ${lut.name}")
    }

    fun openLutStore() {
        _uiState.update { it.copy(lutStoreOpen = true, settingsOpen = false, formatMenuOpen = false) }
    }

    fun closeLutStore() {
        _uiState.update { it.copy(lutStoreOpen = false) }
    }

    fun downloadOnlineLut(entry: OnlineCubeLut) {
        if (_uiState.value.downloadingLutId != null) return
        val targetKey = LutRepository.normalizeKey(entry.name)
        val alreadyDownloaded = _uiState.value.importedLuts.any {
            it.id == "cube_${entry.id}" || LutRepository.normalizeKey(it.name) == targetKey
        }
        if (alreadyDownloaded) {
            return
        }

        _uiState.update { it.copy(downloadingLutId = entry.id) }
        viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    LutRepository.downloadCubeFromUrl(getApplication(), entry.id, entry.name, entry.rawUrl)
                }
                _uiState.update { state ->
                    val updatedList = state.importedLuts + imported
                    val next = state.copy(
                        importedLuts = updatedList,
                        selectedCubeLut = imported,
                        gradingMode = GradingMode.LUT_ONLY,
                        downloadingLutId = null,
                        lutStoreOpen = false
                    )
                    next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
                }
                showToast("Ready · ${imported.name}")
            } catch (e: Throwable) {
                _uiState.update { it.copy(downloadingLutId = null) }
                showToast(e.localizedMessage ?: "Download failed")
            }
        }
    }

    fun importCubeLut(uri: Uri) {
        viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    LutRepository.importCubeFromUri(getApplication(), uri)
                }
                _uiState.update { state ->
                    val updatedList = state.importedLuts + imported
                    val next = state.copy(
                        importedLuts = updatedList,
                        selectedCubeLut = imported,
                        gradingMode = GradingMode.LUT_ONLY
                    )
                    next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
                }
                showToast("Imported ${imported.name}")
            } catch (e: Exception) {
                showToast(e.localizedMessage ?: "Invalid .cube LUT file")
            }
        }
    }

    fun setGradeIntensity(intensity: Float) {
        _uiState.update { state ->
            val next = state.copy(gradeIntensity = intensity.coerceIn(0f, 1f))
            next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
        }
    }

    fun toggleLiveGradedPreview() {
        _uiState.update { state ->
            val next = state.copy(liveGradedPreview = !state.liveGradedPreview)
            next.copy(resolvedParams = computeParams(next, next.liveAnalysis))
        }
    }

    fun toggleKeepOriginal() {
        _uiState.update { it.copy(keepOriginal = !it.keepOriginal) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleSettings() {
        _uiState.update { it.copy(settingsOpen = !it.settingsOpen, formatMenuOpen = false) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(settingsOpen = false, formatMenuOpen = false) }
    }

    fun toggleFormatMenu() {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(formatMenuOpen = !it.formatMenuOpen, settingsOpen = false) }
    }

    fun setVideoResolution(resolution: VideoResolution) {
        _uiState.update { it.copy(videoResolution = resolution) }
    }

    fun setVideoFps(fps: VideoFps) {
        _uiState.update { it.copy(videoFps = fps) }
    }

    fun setAspectRatio(ratio: CaptureAspectRatio) {
        _uiState.update { it.copy(aspectRatio = ratio) }
    }

    fun setFocusLocked(locked: Boolean) {
        _uiState.update { it.copy(isFocusLocked = locked) }
        showToast(if (locked) "AF/AE Locked" else "Auto Focus")
    }

    fun toggleFaceTracking() {
        _uiState.update { state ->
            val next = !state.faceTrackingEnabled
            state.copy(
                faceTrackingEnabled = next,
                trackedFaces = if (next) state.trackedFaces else emptyList()
            )
        }
    }

    fun toggleAntiShake() {
        _uiState.update { state ->
            val next = !state.antiShakeEnabled
            showToast(if (next) "Anti-Shake ON" else "Anti-Shake OFF")
            state.copy(antiShakeEnabled = next)
        }
    }

    fun selectPhotoOrVideoMode(videoMode: Boolean, cameraMode: DeviceCameraMode = DeviceCameraMode.PHOTO) {
        if (_uiState.value.isRecording) return
        _uiState.update {
            it.copy(
                isVideoMode = videoMode,
                activeCameraMode = cameraMode
            )
        }
        showToast(if (videoMode) "Video mode" else "${cameraMode.label} mode")
    }

    fun setRecordingStarted() {
        recordingTimerJob?.cancel()
        _uiState.update { it.copy(isRecording = true, recordingSeconds = 0, settingsOpen = false) }
        recordingTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
            }
        }
    }

    fun setRecordingStopped(savedUri: Uri?) {
        recordingTimerJob?.cancel()
        recordingTimerJob = null
        _uiState.update {
            it.copy(
                isRecording = false,
                recordingSeconds = 0,
                lastSavedVideoUri = savedUri ?: it.lastSavedVideoUri,
                lastSavedMediaUri = savedUri ?: it.lastSavedMediaUri,
                lastSavedIsVideo = if (savedUri != null) true else it.lastSavedIsVideo
            )
        }
        showToast(if (savedUri != null) "Steady Video saved" else "Recording stopped")
    }

    fun updateTrackedFaces(faces: List<TrackedFaceBox>) {
        _uiState.update { state ->
            if (!state.faceTrackingEnabled) {
                if (state.trackedFaces.isEmpty()) state else state.copy(trackedFaces = emptyList())
            } else if (faces.isEmpty() && state.trackedFaces.isEmpty()) {
                state
            } else if (faces.size == state.trackedFaces.size && faces.size == 1 && state.trackedFaces.size == 1) {
                val a = faces[0]
                val b = state.trackedFaces[0]
                val delta = kotlin.math.abs(a.leftNorm - b.leftNorm) +
                    kotlin.math.abs(a.topNorm - b.topNorm) +
                    kotlin.math.abs(a.rightNorm - b.rightNorm) +
                    kotlin.math.abs(a.bottomNorm - b.bottomNorm)
                if (delta < 0.025f && a.trackingId == b.trackingId) state else state.copy(trackedFaces = faces)
            } else {
                state.copy(trackedFaces = faces)
            }
        }
    }

    fun cycleFlash() {
        _uiState.update { state ->
            val values = FlashOption.entries
            val next = values[(values.indexOf(state.flashOption) + 1) % values.size]
            state.copy(flashOption = next)
        }
    }

    fun switchCamera() {
        val cur = _uiState.value
        if (cur.isRecording || cur.isCapturing) return
        _uiState.update {
            it.copy(
                isFrontCamera = !it.isFrontCamera,
                zoomRatio = 1.0f,
                activeCameraMode = DeviceCameraMode.PHOTO,
                isFocusLocked = false,
                trackedFaces = emptyList()
            )
        }
    }

    fun updateDeviceProfile(profile: DeviceCameraProfile) {
        _uiState.update { state ->
            val validMode = if (profile.supportedModes.contains(state.activeCameraMode)) {
                state.activeCameraMode
            } else {
                DeviceCameraMode.PHOTO
            }
            val validRes = if (profile.supportedVideoResolutions.contains(state.videoResolution)) {
                state.videoResolution
            } else {
                profile.supportedVideoResolutions.lastOrNull() ?: VideoResolution.HD_720
            }
            val validFps = if (profile.supportedVideoFps.contains(state.videoFps)) {
                state.videoFps
            } else {
                profile.supportedVideoFps.lastOrNull() ?: VideoFps.FPS_30
            }
            state.copy(
                deviceProfile = profile,
                activeCameraMode = validMode,
                videoResolution = validRes,
                videoFps = validFps
            )
        }
    }

    fun selectCameraMode(mode: DeviceCameraMode) {
        _uiState.update { it.copy(activeCameraMode = mode) }
        showToast("${mode.label} mode")
    }

    fun toggleHighResQuality() {
        _uiState.update { it.copy(highResQuality = !it.highResQuality) }
    }

    fun updateZoomBounds(minZoom: Float, maxZoom: Float) {
        _uiState.update { it.copy(minZoom = minZoom, maxZoom = maxZoom) }
    }

    fun setZoomRatio(ratio: Float) {
        _uiState.update { state ->
            state.copy(zoomRatio = ratio.coerceIn(state.minZoom, state.maxZoom))
        }
    }

    fun beginCapture() {
        _uiState.update {
            it.copy(
                isCapturing = true,
                settingsOpen = false,
                formatMenuOpen = false,
                shutterFlashTick = it.shutterFlashTick + 1
            )
        }
    }

    fun processCapturedImage(imageProxy: ImageProxy, shakeRadPerSec: Float = 0f) {
        val snapshotState = _uiState.value
        viewModelScope.launch {
            val startTime = System.currentTimeMillis()
            try {
                val tier = snapshotState.deviceProfile.tier
                val targetMaxEdge = if (snapshotState.highResQuality) {
                    tier.maxQualityEdge
                } else {
                    tier.fastPhotoMaxEdge
                }
                val originalBitmap = withContext(Dispatchers.Default) {
                    val raw = PhotoStorage.imageProxyToBitmap(
                        imageProxy = imageProxy,
                        mirrorHorizontally = snapshotState.isFrontCamera,
                        maxLongEdge = targetMaxEdge
                    )
                    val cropped = CaptureFormatHelper.cropBitmapToAspectRatio(raw, snapshotState.aspectRatio)
                    if (cropped !== raw) raw.recycle()
                    cropped
                }
                runCatching { imageProxy.close() }

                val clarityBoost = if (snapshotState.antiShakeEnabled && shakeRadPerSec > 0.22f) {
                    ((shakeRadPerSec - 0.20f) * 0.14f).coerceIn(0f, 0.12f)
                } else {
                    0f
                }

                val result = gradeAndSaveBitmap(
                    originalBitmap = originalBitmap,
                    mode = snapshotState.gradingMode,
                    preset = snapshotState.selectedPreset,
                    cubeLut = snapshotState.selectedCubeLut,
                    intensity = snapshotState.gradeIntensity,
                    keepOriginal = snapshotState.keepOriginal,
                    antiShakeClarityBoost = clarityBoost,
                    workerCap = tier.workerCap,
                    startTime = startTime
                )

                _uiState.update {
                    it.copy(
                        isCapturing = false,
                        lastCaptured = result,
                        lastSavedMediaUri = result.gradedUri ?: it.lastSavedMediaUri,
                        lastSavedIsVideo = if (result.gradedUri != null) false else it.lastSavedIsVideo
                    )
                }
                showToast("Saved (${result.presetName})")
            } catch (t: Throwable) {
                runCatching { imageProxy.close() }
                _uiState.update { it.copy(isCapturing = false) }
                showToast(
                    if (t is OutOfMemoryError) "Photo too large, try Fast Snap" else "Could not save photo"
                )
            }
        }
    }

    fun onCaptureFailed(message: String) {
        _uiState.update { it.copy(isCapturing = false) }
        showToast("Camera error: $message")
    }

    private suspend fun gradeAndSaveBitmap(
        originalBitmap: Bitmap,
        mode: GradingMode,
        preset: CinemaLutPreset,
        cubeLut: CubeLut3D?,
        intensity: Float,
        keepOriginal: Boolean,
        antiShakeClarityBoost: Float,
        workerCap: Int,
        startTime: Long
    ): CapturedPhotoResult = withContext(Dispatchers.Default) {
        val params = if (cubeLut != null) {
            ResolvedGradeParams(
                intensity = intensity,
                sceneLabel = cubeLut.name,
                cubeLut = cubeLut,
                antiShakeClarityBoost = antiShakeClarityBoost
            )
        } else {
            val analysis = SmartAutoGrader.analyzeBitmap(originalBitmap)
            SmartAutoGrader.resolveGradeParams(
                mode = mode,
                preset = preset,
                analysis = analysis,
                intensity = intensity
            ).copy(antiShakeClarityBoost = antiShakeClarityBoost)
        }

        val gradedBitmap = ColorGradeEngine.applyGradeToBitmap(originalBitmap, params, workerCap = workerCap)

        val suffix = when {
            cubeLut != null -> cubeLut.name.replace(" ", "_").uppercase(Locale.US)
            mode == GradingMode.SMART_AUTO -> "AUTO"
            else -> preset.id.uppercase(Locale.US)
        }
        val gradedUri = PhotoStorage.saveBitmapToGallery(getApplication(), gradedBitmap, suffix)
        val originalUri = if (keepOriginal) {
            PhotoStorage.saveBitmapToGallery(getApplication(), originalBitmap, "ORIG")
        } else {
            null
        }

        val previewGraded = PhotoStorage.createInspectorThumbnail(gradedBitmap, maxEdge = 256)

        originalBitmap.recycle()
        if (previewGraded !== gradedBitmap) gradedBitmap.recycle()

        val elapsed = System.currentTimeMillis() - startTime
        val label = when {
            cubeLut != null -> cubeLut.name
            mode == GradingMode.SMART_AUTO -> "Auto"
            else -> preset.name
        }
        val timeText = SimpleDateFormat("HH:mm", Locale.US).format(Date())

        CapturedPhotoResult(
            gradedUri = gradedUri,
            originalUri = originalUri,
            gradedPreviewBitmap = previewGraded,
            originalPreviewBitmap = previewGraded,
            presetName = label,
            sceneLabel = params.sceneLabel,
            processingMs = elapsed,
            timestampLabel = timeText
        )
    }

    private fun showToast(msg: String) {
        _uiState.update { it.copy(statusToast = msg) }
        viewModelScope.launch {
            delay(2100L)
            _uiState.update { state ->
                if (state.statusToast == msg) state.copy(statusToast = null) else state
            }
        }
    }
}
