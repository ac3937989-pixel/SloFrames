package com.cinegrade.camera.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.provider.MediaStore
import android.util.Range
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cinegrade.camera.device.AntiShakeStabilizer
import com.cinegrade.camera.device.CaptureAspectRatio
import com.cinegrade.camera.device.CaptureFormatHelper
import com.cinegrade.camera.device.DeviceCapabilityProber
import com.cinegrade.camera.device.DeviceCameraMode
import com.cinegrade.camera.device.FaceTrackerHelper
import com.cinegrade.camera.gl.CinemaGLSurfaceView
import com.cinegrade.camera.storage.VideoRecorderHelper
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

@Composable
fun CinemaCameraScreen(viewModel: CameraViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val cubePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCubeLut(uri)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        PermissionGateScreen(
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) }
        )
        return
    }

    val stabilizer = remember { AntiShakeStabilizer(context) }
    val videoRecorder = remember { VideoRecorderHelper(context) }
    val glSurfaceView = remember { CinemaGLSurfaceView(context, stabilizer) }
    val faceTracker = remember { FaceTrackerHelper() }
    val isFaceBusy = remember { AtomicBoolean(false) }
    var lastFaceDetectMs by remember { mutableStateOf(0L) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    val coroutineScope = rememberCoroutineScope()

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var showFocusOverlay by remember { mutableStateOf(false) }
    var focusTick by remember { mutableStateOf(0) }
    var focusConfirmed by remember { mutableStateOf(false) }
    var manualTapPauseUntilMs by remember { mutableStateOf(0L) }
    var lastFaceAfMs by remember { mutableStateOf(0L) }
    var lastFaceAfNorm by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var shutterFlashAlpha by remember { mutableFloatStateOf(0f) }
    var viewfinderW by remember { mutableFloatStateOf(1f) }
    var viewfinderH by remember { mutableFloatStateOf(1f) }
    var isStoppingVideo by remember { mutableStateOf(false) }

    LaunchedEffect(state.antiShakeEnabled, cameraRef, state.isVideoMode, state.videoFps) {
        stabilizer.enabled = state.antiShakeEnabled
        val cam = cameraRef ?: return@LaunchedEffect
        enableStabilizationAndFaceDetect(
            camera = cam,
            hasOis = state.deviceProfile.hasOis,
            hasFaceDetect = state.deviceProfile.hasFaceDetect,
            antiShake = state.antiShakeEnabled,
            isVideoMode = state.isVideoMode,
            targetFps = if (state.isVideoMode) state.videoFps.fps else null
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> glSurfaceView.onResume()
                Lifecycle.Event.ON_RESUME -> stabilizer.start()
                Lifecycle.Event.ON_PAUSE -> stabilizer.stop()
                Lifecycle.Event.ON_STOP -> glSurfaceView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stabilizer.stop()
            glSurfaceView.onPause()
            glSurfaceView.release()
            faceTracker.close()
            analysisExecutor.shutdown()
            captureExecutor.shutdown()
        }
    }

    LaunchedEffect(state.resolvedParams) {
        glSurfaceView.updateGradeParams(state.resolvedParams)
    }

    LaunchedEffect(state.shutterFlashTick) {
        if (state.shutterFlashTick > 0) {
            shutterFlashAlpha = 0.5f
            delay(80L)
            shutterFlashAlpha = 0f
        }
    }

    // Auto-hide focus square & AE/AF lock badge cleanly after 1.6s
    LaunchedEffect(focusTick) {
        if (focusTick > 0) {
            showFocusOverlay = true
            delay(1600L)
            showFocusOverlay = false
            if (!state.isFocusLocked) {
                focusPoint = null
                focusConfirmed = false
            }
        }
    }

    // Bind CameraX with device-specific OEM extensions, lens stops, and OIS/High-Res (coroutine-cancellable)
    LaunchedEffect(state.isFrontCamera, state.activeCameraMode, state.highResQuality) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        try {
            val cameraProvider = ProcessCameraProvider.getInstance(context).awaitResult(mainExecutor)
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect

            val extensionsManager = runCatching {
                ExtensionsManager.getInstanceAsync(context, cameraProvider).awaitResult(mainExecutor)
            }.getOrNull()
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect

            val baseSelector = if (state.isFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val activeExtMode = state.activeCameraMode.extensionMode
            val selectorToBind = if (
                activeExtMode != ExtensionMode.NONE &&
                extensionsManager?.isExtensionAvailable(baseSelector, activeExtMode) == true
            ) {
                extensionsManager.getExtensionEnabledCameraSelector(baseSelector, activeExtMode)
            } else {
                baseSelector
            }

            val captureMode = if (state.highResQuality) {
                ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            } else {
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            }

            fun buildPreview(enableHwStabilization: Boolean): Preview {
                val b = Preview.Builder()
                if (enableHwStabilization) {
                    runCatching { b.setPreviewStabilizationEnabled(true) }
                }
                return b.build().also { it.surfaceProvider = glSurfaceView }
            }

            fun buildCapture(mode: Int): ImageCapture {
                return ImageCapture.Builder()
                    .setCaptureMode(mode)
                    .build()
            }

            fun buildAnalysis(): ImageAnalysis {
                return ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(analysisExecutor) { proxy ->
                            val mediaImg = proxy.image
                            if (mediaImg == null) {
                                proxy.close()
                                return@setAnalyzer
                            }
                            runCatching { viewModel.onLiveFrameAvailable(mediaImg) }

                            val curState = viewModel.uiState.value
                            val now = System.currentTimeMillis()
                            val faceIntervalMs = curState.deviceProfile.tier.faceTrackIntervalMs
                            if (
                                curState.faceTrackingEnabled &&
                                now - lastFaceDetectMs >= faceIntervalMs &&
                                isFaceBusy.compareAndSet(false, true)
                            ) {
                                lastFaceDetectMs = now
                                runCatching {
                                    faceTracker.processImage(
                                        mediaImage = mediaImg,
                                        rotationDegrees = proxy.imageInfo.rotationDegrees,
                                        isFrontCamera = curState.isFrontCamera,
                                        onFacesDetected = { faces ->
                                            viewModel.updateTrackedFaces(faces)
                                        },
                                        onComplete = {
                                            isFaceBusy.set(false)
                                            proxy.close()
                                        }
                                    )
                                }.onFailure {
                                    isFaceBusy.set(false)
                                    proxy.close()
                                }
                            } else {
                                proxy.close()
                            }
                        }
                    }
            }

            var boundCapture = buildCapture(captureMode)
            val camera = runCatching {
                cameraProvider.unbindAll()
                if (activeExtMode != ExtensionMode.NONE) {
                    // OEM extensions (Portrait / Smooth) run lightest without concurrent ImageAnalysis
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selectorToBind,
                        buildPreview(false),
                        boundCapture
                    )
                } else {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selectorToBind,
                        buildPreview(false),
                        boundCapture,
                        buildAnalysis()
                    )
                }
            }.recoverCatching {
                cameraProvider.unbindAll()
                boundCapture = buildCapture(captureMode)
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selectorToBind,
                    buildPreview(false),
                    boundCapture
                )
            }.getOrElse {
                cameraProvider.unbindAll()
                boundCapture = buildCapture(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    baseSelector,
                    buildPreview(false),
                    boundCapture
                )
            }

            cameraRef = camera
            imageCaptureRef = boundCapture

            val zoomState = camera.cameraInfo.zoomState.value
            val minZ = zoomState?.minZoomRatio ?: 1.0f
            val maxZ = zoomState?.maxZoomRatio ?: 4.0f
            viewModel.updateZoomBounds(minZ, maxZ)

            val profile = withContext(Dispatchers.Default) {
                DeviceCapabilityProber.probe(
                    context = context,
                    isFrontCamera = state.isFrontCamera,
                    minZoom = minZ,
                    maxZoom = maxZ,
                    extensionsManager = extensionsManager,
                    baseSelector = baseSelector
                )
            }
            viewModel.updateDeviceProfile(profile)

            if (profile.hasOis || state.antiShakeEnabled || state.isVideoMode) {
                enableStabilizationAndFaceDetect(
                    camera = camera,
                    hasOis = profile.hasOis,
                    hasFaceDetect = profile.hasFaceDetect,
                    antiShake = state.antiShakeEnabled,
                    isVideoMode = state.isVideoMode,
                    targetFps = if (state.isVideoMode) state.videoFps.fps else null
                )
            }
            applyContinuousAutoFocus(camera, profile.supportsAutoFocus)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Throwable) {
            viewModel.onCaptureFailed(e.localizedMessage ?: "Camera error")
        }
    }

    // Automatically steer Auto-Focus & Metering onto the primary tracked face
    LaunchedEffect(state.trackedFaces, state.faceTrackingEnabled, state.isFocusLocked, cameraRef) {
        if (!state.faceTrackingEnabled || state.isFocusLocked) return@LaunchedEffect
        if (viewfinderW <= 10f || viewfinderH <= 10f) return@LaunchedEffect
        val cam = cameraRef ?: return@LaunchedEffect
        val primary = state.trackedFaces.firstOrNull { it.isPrimary } ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now < manualTapPauseUntilMs) return@LaunchedEffect

        val cx = primary.centerXNorm
        val cy = primary.centerYNorm
        val prev = lastFaceAfNorm
        val movedEnough = prev == null || abs(cx - prev.first) > 0.11f || abs(cy - prev.second) > 0.11f
        val timeElapsed = now - lastFaceAfMs > 1400L

        if (movedEnough || timeElapsed) {
            lastFaceAfMs = now
            lastFaceAfNorm = Pair(cx, cy)
            val (sx, sy) = FaceTrackerHelper.mapNormToScreen(
                nx = cx,
                ny = cy,
                imageAspect = primary.imageAspect,
                viewW = viewfinderW,
                viewH = viewfinderH
            )
            triggerTapFocus(
                camera = cam,
                offset = Offset(sx, sy),
                w = viewfinderW,
                h = viewfinderH,
                lockFocus = false,
                supportsAutoFocus = state.deviceProfile.supportsAutoFocus,
                executor = ContextCompat.getMainExecutor(context),
                onResult = { }
            )
        }
    }

    LaunchedEffect(cameraRef, state.zoomRatio, state.flashOption) {
        val camera = cameraRef ?: return@LaunchedEffect
        camera.cameraControl.setZoomRatio(state.zoomRatio)
        imageCaptureRef?.flashMode = when (state.flashOption) {
            FlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashOption.ON -> ImageCapture.FLASH_MODE_ON
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A0D))
    ) {
        // Aspect-ratio-aware live color-graded viewfinder (9:16 fullscreen, or cropped 16:9 / 4:3 / 1:1 / 21:9)
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val containerRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
            val targetRatio = state.aspectRatio.floatRatio
            val viewfinderModifier = if (state.aspectRatio == CaptureAspectRatio.RATIO_9_16) {
                Modifier.fillMaxSize()
            } else {
                Modifier.aspectRatio(
                    ratio = targetRatio,
                    matchHeightConstraintsFirst = containerRatio > targetRatio
                )
            }

            Box(
                modifier = viewfinderModifier
                    .onSizeChanged {
                        viewfinderW = it.width.toFloat().coerceAtLeast(1f)
                        viewfinderH = it.height.toFloat().coerceAtLeast(1f)
                    }
                    .pointerInput(cameraRef, state.isFocusLocked) {
                        detectTapGestures(
                            onTap = { offset ->
                                viewModel.closeSettings()
                                manualTapPauseUntilMs = System.currentTimeMillis() + 3500L
                                focusPoint = offset
                                focusConfirmed = false
                                focusTick++
                                if (state.isFocusLocked) {
                                    viewModel.setFocusLocked(false)
                                    cameraRef?.let { applyContinuousAutoFocus(it, state.deviceProfile.supportsAutoFocus) }
                                }
                                val cam = cameraRef ?: return@detectTapGestures
                                triggerTapFocus(
                                    camera = cam,
                                    offset = offset,
                                    w = viewfinderW,
                                    h = viewfinderH,
                                    lockFocus = false,
                                    supportsAutoFocus = state.deviceProfile.supportsAutoFocus,
                                    executor = ContextCompat.getMainExecutor(context),
                                    onResult = { ok -> focusConfirmed = ok }
                                )
                            },
                            onLongPress = { offset ->
                                viewModel.closeSettings()
                                manualTapPauseUntilMs = System.currentTimeMillis() + 3500L
                                focusPoint = offset
                                focusConfirmed = false
                                focusTick++
                                val cam = cameraRef ?: return@detectTapGestures
                                viewModel.setFocusLocked(true)
                                triggerTapFocus(
                                    camera = cam,
                                    offset = offset,
                                    w = viewfinderW,
                                    h = viewfinderH,
                                    lockFocus = true,
                                    supportsAutoFocus = state.deviceProfile.supportsAutoFocus,
                                    executor = ContextCompat.getMainExecutor(context),
                                    onResult = { ok -> focusConfirmed = ok }
                                )
                            }
                        )
                    }
                    .pointerInput(state.minZoom, state.maxZoom) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            if (zoomChange != 1f) {
                                viewModel.setZoomRatio(viewModel.uiState.value.zoomRatio * zoomChange)
                            }
                        }
                    }
            ) {
                AndroidView(
                    factory = { glSurfaceView },
                    modifier = Modifier.fillMaxSize()
                )

                SimpleCameraOverlays(
                    showGrid = state.showGrid,
                    focusPoint = focusPoint,
                    showFocusOverlay = showFocusOverlay,
                    focusConfirmed = focusConfirmed,
                    isFocusLocked = state.isFocusLocked,
                    trackedFaces = state.trackedFaces,
                    onToggleFocusLock = {
                        val cam = cameraRef ?: return@SimpleCameraOverlays
                        val pt = focusPoint ?: Offset(viewfinderW / 2f, viewfinderH / 2f)
                        focusTick++
                        if (state.isFocusLocked) {
                            viewModel.setFocusLocked(false)
                            cam.cameraControl.cancelFocusAndMetering()
                            applyContinuousAutoFocus(cam, state.deviceProfile.supportsAutoFocus)
                            showFocusOverlay = false
                            focusPoint = null
                        } else {
                            viewModel.setFocusLocked(true)
                            triggerTapFocus(
                                camera = cam,
                                offset = pt,
                                w = viewfinderW,
                                h = viewfinderH,
                                lockFocus = true,
                                supportsAutoFocus = state.deviceProfile.supportsAutoFocus,
                                executor = ContextCompat.getMainExecutor(context),
                                onResult = { ok -> focusConfirmed = ok }
                            )
                        }
                    }
                )
            }
        }

        // Single-row iPhone-style translucent top bar & floating glass menus
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SimpleTopBar(
                state = state,
                onFlashClick = viewModel::cycleFlash,
                onToggleLivePreview = viewModel::toggleLiveGradedPreview,
                onToggleFormatMenu = viewModel::toggleFormatMenu,
                onToggleAntiShake = viewModel::toggleAntiShake,
                onToggleSettings = viewModel::toggleSettings
            )

            FormatSelectorSheet(
                state = state,
                onSelectResolution = viewModel::setVideoResolution,
                onSelectFps = viewModel::setVideoFps,
                onSelectAspectRatio = viewModel::setAspectRatio,
                onToggleHighRes = viewModel::toggleHighResQuality
            )

            SimpleSettingsSheet(
                state = state,
                onToggleLivePreview = viewModel::toggleLiveGradedPreview,
                onToggleAntiShake = viewModel::toggleAntiShake,
                onToggleKeepOriginal = viewModel::toggleKeepOriginal,
                onToggleHighRes = viewModel::toggleHighResQuality,
                onToggleFaceTracking = viewModel::toggleFaceTracking,
                onToggleGrid = viewModel::toggleGrid,
                onIntensityChange = viewModel::setGradeIntensity
            )
        }

        // Translucent frosted glass status toast
        AnimatedVisibility(
            visible = state.statusToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 120.dp)
        ) {
            Text(
                text = state.statusToast.orEmpty(),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0x59000000))
                    .border(0.6.dp, Color(0x44FFFFFF), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        // Bottom controls
        SimpleBottomControls(
            state = state,
            onZoomSelect = viewModel::setZoomRatio,
            onSelectPhotoMode = { mode -> viewModel.selectPhotoOrVideoMode(videoMode = false, cameraMode = mode) },
            onSelectVideoMode = {
                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                viewModel.selectPhotoOrVideoMode(videoMode = true, cameraMode = DeviceCameraMode.PHOTO)
            },
            onSelectAuto = viewModel::selectSmartAuto,
            onSelectPreset = viewModel::selectPreset,
            onSelectCubeLut = viewModel::selectCubeLut,
            onImportCubeClick = viewModel::openLutStore,
            onShutterClick = {
                if (state.isVideoMode) {
                    if (state.isRecording) {
                        if (isStoppingVideo) return@SimpleBottomControls
                        isStoppingVideo = true
                        coroutineScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    glSurfaceView.stopRecordingSurface()
                                }
                                val savedUri = videoRecorder.stopAndSaveToGallery()
                                viewModel.setRecordingStopped(savedUri)
                            } catch (t: Throwable) {
                                viewModel.setRecordingStopped(null)
                                viewModel.onCaptureFailed(t.localizedMessage ?: "Video save failed")
                            } finally {
                                isStoppingVideo = false
                            }
                        }
                    } else {
                        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        val (vidW, vidH) = CaptureFormatHelper.computeVideoSize(
                            state.videoResolution,
                            state.aspectRatio
                        )
                        val targetFps = state.videoFps.fps
                        runCatching {
                            val surface = videoRecorder.start(vidW, vidH, targetFps, includeAudio = hasMic)
                            glSurfaceView.startRecordingSurface(surface, vidW, vidH)
                            viewModel.setRecordingStarted()
                        }.onFailure { err ->
                            viewModel.onCaptureFailed(err.localizedMessage ?: "Video start failed")
                        }
                    }
                    return@SimpleBottomControls
                }

                val capture = imageCaptureRef ?: return@SimpleBottomControls
                viewModel.beginCapture()
                coroutineScope.launch {
                    try {
                        // Anti-shake steady-moment gate: wait up to 120ms for hand tremor dip
                        if (state.antiShakeEnabled) {
                            var waited = 0L
                            while (waited < 120L && stabilizer.currentShakeRadPerSec > 0.22f) {
                                delay(15L)
                                waited += 15L
                            }
                        }
                        val snapShake = stabilizer.currentShakeRadPerSec
                        capture.takePicture(
                            captureExecutor,
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: androidx.camera.core.ImageProxy) {
                                    viewModel.processCapturedImage(image, shakeRadPerSec = snapShake)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    viewModel.onCaptureFailed(exception.message ?: "Capture error")
                                }
                            }
                        )
                    } catch (t: Throwable) {
                        viewModel.onCaptureFailed(t.localizedMessage ?: "Capture error")
                    }
                }
            },
            onSwitchCamera = viewModel::switchCamera,
            onOpenViewer = {
                openInSystemGallery(
                    context = context,
                    mediaUri = state.lastSavedMediaUri,
                    isVideo = state.lastSavedIsVideo
                )
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
        )

        if (shutterFlashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = shutterFlashAlpha))
            )
        }
    }

    if (state.lutStoreOpen) {
        CubeLutStoreDialog(
            importedLuts = state.importedLuts,
            downloadingLutId = state.downloadingLutId,
            onDownloadLut = viewModel::downloadOnlineLut,
            onImportLocalFile = {
                viewModel.closeLutStore()
                cubePickerLauncher.launch(arrayOf("*/*"))
            },
            onDismiss = viewModel::closeLutStore
        )
    }
}

private fun openInSystemGallery(context: Context, mediaUri: Uri?, isVideo: Boolean = false) {
    if (mediaUri != null) {
        val mimeType = if (isVideo) "video/*" else "image/*"
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(mediaUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val launched = runCatching { context.startActivity(viewIntent) }.isSuccess
        if (launched) return
    }

    val galleryAppIntent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
    val launchedApp = runCatching { context.startActivity(galleryAppIntent) }.isSuccess
    if (!launchedApp) {
        val fallback = Intent(
            Intent.ACTION_VIEW,
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        )
        runCatching { context.startActivity(fallback) }
    }
}

private suspend fun <T> ListenableFuture<T>.awaitResult(executor: java.util.concurrent.Executor): T =
    suspendCancellableCoroutine { cont ->
        addListener({
            if (cont.isCancelled) return@addListener
            try {
                cont.resume(get())
            } catch (t: Throwable) {
                cont.resumeWithException(t.cause ?: t)
            }
        }, executor)
    }

@OptIn(ExperimentalCamera2Interop::class)
private fun applyContinuousAutoFocus(camera: Camera, supportsAutoFocus: Boolean = true) {
    runCatching {
        val cam2 = Camera2CameraControl.from(camera.cameraControl)
        val builder = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, false)
        if (supportsAutoFocus) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
        }
        cam2.setCaptureRequestOptions(builder.build())
    }
}

@OptIn(ExperimentalCamera2Interop::class)
private fun triggerTapFocus(
    camera: Camera,
    offset: Offset,
    w: Float,
    h: Float,
    lockFocus: Boolean,
    supportsAutoFocus: Boolean = true,
    executor: java.util.concurrent.Executor,
    onResult: (Boolean) -> Unit
) {
    if (w <= 1f || h <= 1f) {
        onResult(false)
        return
    }
    runCatching {
        val factory = SurfaceOrientedMeteringPointFactory(w, h)
        val point = factory.createPoint(offset.x.coerceIn(0f, w), offset.y.coerceIn(0f, h))
        val flags = if (supportsAutoFocus) {
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        } else {
            FocusMeteringAction.FLAG_AE
        }
        val builder = FocusMeteringAction.Builder(point, flags)
        if (lockFocus) {
            builder.disableAutoCancel()
        } else {
            builder.setAutoCancelDuration(3, TimeUnit.SECONDS)
        }
        val future = camera.cameraControl.startFocusAndMetering(builder.build())
        future.addListener({
            val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
            onResult(ok)
            if (lockFocus) {
                runCatching {
                    val cam2 = Camera2CameraControl.from(camera.cameraControl)
                    val options = CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
                        .build()
                    cam2.setCaptureRequestOptions(options)
                }
            }
        }, executor)
    }.onFailure {
        onResult(false)
    }
}

@OptIn(ExperimentalCamera2Interop::class)
private fun enableStabilizationAndFaceDetect(
    camera: Camera,
    hasOis: Boolean,
    hasFaceDetect: Boolean,
    antiShake: Boolean,
    isVideoMode: Boolean,
    targetFps: Int?
) {
    runCatching {
        val cam2 = Camera2CameraControl.from(camera.cameraControl)
        val builder = CaptureRequestOptions.Builder()
        if (hasOis && antiShake) {
            builder.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }
        if (antiShake && isVideoMode) {
            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        }
        if (hasFaceDetect) {
            builder.setCaptureRequestOption(
                CaptureRequest.STATISTICS_FACE_DETECT_MODE,
                CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE
            )
        }
        if (targetFps != null) {
            val ranges = Camera2CameraInfo.from(camera.cameraInfo)
                .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            val bestRange = ranges
                ?.filter { it.upper >= targetFps }
                ?.minByOrNull { kotlin.math.abs(it.upper - targetFps) * 10 + kotlin.math.abs(it.lower - targetFps) }
                ?: ranges?.maxByOrNull { it.upper }
            if (bestRange != null) {
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestRange)
            }
        }
        cam2.setCaptureRequestOptions(builder.build())
    }
}

@Composable
private fun PermissionGateScreen(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A0D))
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.CameraAlt,
            contentDescription = null,
            tint = Color(0xFFF5A623),
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "SoloFrames",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Allow camera access to take photos with instant auto color grading.",
            color = Color(0xFF9BA4B5),
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRequestPermission,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFF5A623),
                contentColor = Color.Black
            )
        ) {
            Text(
                text = "Allow Camera",
                fontWeight = FontWeight.Bold
            )
        }
    }
}
