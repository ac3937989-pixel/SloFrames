package com.cinegrade.camera.device

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.camera.core.CameraSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import kotlin.math.roundToInt

enum class DeviceTier(
    val fastPhotoMaxEdge: Int,
    val maxQualityEdge: Int,
    val yuvAnalysisIntervalMs: Long,
    val faceTrackIntervalMs: Long,
    val workerCap: Int
) {
    LOW(
        fastPhotoMaxEdge = 2560,
        maxQualityEdge = 3200,
        yuvAnalysisIntervalMs = 550L,
        faceTrackIntervalMs = 450L,
        workerCap = 3
    ),
    MID(
        fastPhotoMaxEdge = 3200,
        maxQualityEdge = 4096,
        yuvAnalysisIntervalMs = 380L,
        faceTrackIntervalMs = 300L,
        workerCap = 4
    ),
    HIGH(
        fastPhotoMaxEdge = 4080,
        maxQualityEdge = 6144,
        yuvAnalysisIntervalMs = 300L,
        faceTrackIntervalMs = 240L,
        workerCap = 8
    )
}

enum class DeviceCameraMode(val label: String, val extensionMode: Int) {
    PHOTO("Photo", ExtensionMode.NONE),
    NIGHT("Night", ExtensionMode.NIGHT),
    PORTRAIT("Portrait", ExtensionMode.BOKEH),
    HDR("HDR", ExtensionMode.HDR),
    RETOUCH("Smooth", ExtensionMode.FACE_RETOUCH)
}

data class DeviceCameraProfile(
    val deviceTitle: String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
    val tier: DeviceTier = DeviceTier.MID,
    val maxMegapixels: Int = 12,
    val hasOis: Boolean = false,
    val supportsRaw: Boolean = false,
    val hasFlash: Boolean = true,
    val hasFaceDetect: Boolean = false,
    val supportsAutoFocus: Boolean = true,
    val supportedVideoResolutions: List<VideoResolution> = listOf(VideoResolution.HD_720, VideoResolution.FHD_1080),
    val supportedVideoFps: List<VideoFps> = listOf(VideoFps.FPS_24, VideoFps.FPS_30),
    val supportedModes: List<DeviceCameraMode> = listOf(DeviceCameraMode.PHOTO),
    val zoomStops: List<Float> = listOf(1.0f, 2.0f)
)

object DeviceCapabilityProber {

    fun detectDeviceTier(context: Context): DeviceTier {
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val isLowRam = am?.isLowRamDevice == true
        val memClass = am?.memoryClass ?: 256
        val cores = Runtime.getRuntime().availableProcessors()

        return classifyTier(
            isLowRam = isLowRam,
            totalRamGb = if (totalGb > 0.1) totalGb else 4.0,
            memoryClassMb = memClass,
            cpuCores = cores
        )
    }

    fun classifyTier(
        isLowRam: Boolean,
        totalRamGb: Double,
        memoryClassMb: Int,
        cpuCores: Int
    ): DeviceTier {
        if (isLowRam || totalRamGb <= 3.8 || memoryClassMb <= 192 || cpuCores <= 4) {
            return DeviceTier.LOW
        }
        if (totalRamGb <= 6.5 || memoryClassMb < 384) {
            return DeviceTier.MID
        }
        return DeviceTier.HIGH
    }

    fun probe(
        context: Context,
        isFrontCamera: Boolean,
        minZoom: Float,
        maxZoom: Float,
        extensionsManager: ExtensionsManager?,
        baseSelector: CameraSelector
    ): DeviceCameraProfile {
        val tier = detectDeviceTier(context)
        val manager = context.getSystemService(CameraManager::class.java)
        val targetFacing = if (isFrontCamera) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }

        var maxMp = 12
        var hasOis = false
        var supportsRaw = false
        var hasFlash = false
        var hasFaceDetect = false
        var supportsAutoFocus = !isFrontCamera
        var sensorSupports60Fps = false

        runCatching {
            val ids = manager?.cameraIdList ?: emptyArray()
            for (id in ids) {
                val chars = manager?.getCameraCharacteristics(id) ?: continue
                if (chars.get(CameraCharacteristics.LENS_FACING) != targetFacing) continue

                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val sizes = map?.getOutputSizes(ImageFormat.JPEG)
                val largest = sizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                if (largest != null) {
                    val mp = ((largest.width.toLong() * largest.height.toLong()) / 1_000_000.0).roundToInt()
                    if (mp > maxMp) maxMp = mp
                }

                val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                if (oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true) {
                    hasOis = true
                }

                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                if (caps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true) {
                    supportsRaw = true
                }

                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    hasFlash = true
                }

                val faceModes = chars.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
                if (faceModes != null && faceModes.any { it != CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF }) {
                    hasFaceDetect = true
                }

                val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                supportsAutoFocus = afModes?.any {
                    it != CameraMetadata.CONTROL_AF_MODE_OFF
                } == true && (minFocusDist > 0f || !isFrontCamera)

                val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                if (fpsRanges?.any { it.upper >= 60 } == true) {
                    sensorSupports60Fps = true
                }
                break
            }
        }

        val encoderCaps = probeVideoEncoderCapabilities()
        val videoResolutions = buildList {
            add(VideoResolution.HD_720)
            if (encoderCaps.supports1080p) add(VideoResolution.FHD_1080)
            if (encoderCaps.supports4K && tier != DeviceTier.LOW) add(VideoResolution.UHD_4K)
        }
        val videoFps = buildList {
            add(VideoFps.FPS_24)
            add(VideoFps.FPS_30)
            if ((sensorSupports60Fps || encoderCaps.supports60Fps) && tier != DeviceTier.LOW) {
                add(VideoFps.FPS_60)
            }
        }

        val modes = buildList {
            add(DeviceCameraMode.PHOTO)
            if (extensionsManager != null) {
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT)) {
                    add(DeviceCameraMode.NIGHT)
                }
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH)) {
                    add(DeviceCameraMode.PORTRAIT)
                }
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.HDR)) {
                    add(DeviceCameraMode.HDR)
                }
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.FACE_RETOUCH)) {
                    add(DeviceCameraMode.RETOUCH)
                }
            }
        }

        val zoomStops = buildZoomStops(minZoom, maxZoom)
        val manufacturer = Build.MANUFACTURER.trim().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.trim()
        val title = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"

        return DeviceCameraProfile(
            deviceTitle = title,
            tier = tier,
            maxMegapixels = maxMp,
            hasOis = hasOis,
            supportsRaw = supportsRaw,
            hasFlash = hasFlash,
            hasFaceDetect = hasFaceDetect,
            supportsAutoFocus = supportsAutoFocus,
            supportedVideoResolutions = videoResolutions,
            supportedVideoFps = videoFps,
            supportedModes = modes,
            zoomStops = zoomStops
        )
    }

    private data class EncoderSupport(
        val supports1080p: Boolean,
        val supports4K: Boolean,
        val supports60Fps: Boolean
    )

    private fun probeVideoEncoderCapabilities(): EncoderSupport {
        var supports1080 = false
        var supports4K = false
        var supports60 = false

        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            for (info in list) {
                if (!info.isEncoder) continue
                for (type in info.supportedTypes) {
                    if (!type.equals("video/avc", true) && !type.equals("video/hevc", true)) continue
                    val vCaps = info.getCapabilitiesForType(type)?.videoCapabilities ?: continue
                    if (vCaps.isSizeSupported(1920, 1080) || vCaps.isSizeSupported(1080, 1920)) {
                        supports1080 = true
                        if (vCaps.areSizeAndRateSupported(1920, 1080, 60.0) ||
                            vCaps.areSizeAndRateSupported(1080, 1920, 60.0)
                        ) {
                            supports60 = true
                        }
                    }
                    if (vCaps.isSizeSupported(3840, 2160) || vCaps.isSizeSupported(2160, 3840)) {
                        supports4K = true
                    }
                }
            }
        }
        return EncoderSupport(
            supports1080p = supports1080,
            supports4K = supports4K,
            supports60Fps = supports60
        )
    }

    fun buildZoomStops(minZoom: Float, maxZoom: Float): List<Float> {
        val stops = mutableListOf<Float>()
        if (minZoom <= 0.75f) {
            // Round to 1 decimal e.g. 0.6x on Galaxy S23 / Sony
            val uw = ((minZoom * 10f).roundToInt() / 10f).coerceIn(0.5f, 0.7f)
            stops.add(uw)
        }
        stops.add(1.0f)
        when {
            maxZoom >= 9.5f -> {
                stops.add(3.0f)
                stops.add(10.0f)
            }
            maxZoom >= 2.9f -> {
                stops.add(2.0f)
                stops.add(3.0f)
            }
            maxZoom >= 1.9f -> {
                stops.add(2.0f)
            }
        }
        return stops.distinct()
    }
}
