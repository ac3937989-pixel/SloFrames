package com.cinegrade.camera.device

import android.graphics.Bitmap
import kotlin.math.roundToInt

enum class VideoResolution(val label: String, val shortSide: Int) {
    HD_720("720p", 720),
    FHD_1080("1080p", 1080),
    UHD_4K("4K", 2160)
}

enum class VideoFps(val label: String, val fps: Int) {
    FPS_24("24 fps", 24),
    FPS_30("30 fps", 30),
    FPS_60("60 fps", 60)
}

enum class CaptureAspectRatio(
    val label: String,
    val widthRatio: Int,
    val heightRatio: Int
) {
    RATIO_9_16("9:16", 9, 16),
    RATIO_16_9("16:9", 16, 9),
    RATIO_4_3("4:3", 3, 4),
    RATIO_1_1("1:1", 1, 1),
    RATIO_21_9("21:9", 21, 9);

    val floatRatio: Float get() = widthRatio.toFloat() / heightRatio.toFloat()
}

object CaptureFormatHelper {

    /**
     * Computes hardware-encoder-safe (8px-aligned) video dimensions for any resolution + aspect ratio.
     */
    fun computeVideoSize(resolution: VideoResolution, aspect: CaptureAspectRatio): Pair<Int, Int> {
        val base = resolution.shortSide
        val rawW: Float
        val rawH: Float
        if (aspect.widthRatio >= aspect.heightRatio) {
            // Landscape ratios (16:9, 21:9, 1:1): height is short side
            rawH = base.toFloat()
            rawW = base * (aspect.widthRatio.toFloat() / aspect.heightRatio.toFloat())
        } else {
            // Portrait ratios (9:16, 4:3 vertical): width is short side
            rawW = base.toFloat()
            rawH = base * (aspect.heightRatio.toFloat() / aspect.widthRatio.toFloat())
        }
        val alignedW = align8(rawW.roundToInt()).coerceAtLeast(320)
        val alignedH = align8(rawH.roundToInt()).coerceAtLeast(320)
        return Pair(alignedW, alignedH)
    }

    /**
     * Center-crops a captured photo Bitmap to match the selected aspect ratio (WYSIWYG).
     */
    fun cropBitmapToAspectRatio(source: Bitmap, aspect: CaptureAspectRatio): Bitmap {
        val srcW = source.width
        val srcH = source.height
        val targetRatio = aspect.floatRatio
        val srcRatio = srcW.toFloat() / srcH.coerceAtLeast(1).toFloat()

        if (kotlin.math.abs(srcRatio - targetRatio) < 0.02f) {
            return source
        }

        val cropW: Int
        val cropH: Int
        if (srcRatio > targetRatio) {
            cropH = srcH
            cropW = (srcH * targetRatio).roundToInt().coerceIn(1, srcW)
        } else {
            cropW = srcW
            cropH = (srcW / targetRatio).roundToInt().coerceIn(1, srcH)
        }

        val x = ((srcW - cropW) / 2).coerceAtLeast(0)
        val y = ((srcH - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(source, x, y, cropW, cropH)
    }

    private fun align8(value: Int): Int {
        return ((value + 4) / 8) * 8
    }
}
