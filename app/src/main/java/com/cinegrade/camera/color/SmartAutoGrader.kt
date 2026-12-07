package com.cinegrade.camera.color

import android.graphics.Bitmap
import android.media.Image
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object SmartAutoGrader {

    private const val HIST_BINS = 32
    private const val FINE_BINS = 64

    fun analyzeBitmap(bitmap: Bitmap): AutoSceneAnalysis {
        val w = bitmap.width
        val h = bitmap.height
        val stepX = max(1, w / 120)
        val stepY = max(1, h / 90)
        val rowBuffer = IntArray(w)

        val lumaFine = IntArray(FINE_BINS)
        val lumaBins = IntArray(HIST_BINS)
        val rBins = IntArray(HIST_BINS)
        val gBins = IntArray(HIST_BINS)
        val bBins = IntArray(HIST_BINS)

        var count = 0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var wbCount = 0
        var satSum = 0.0
        var clippedCount = 0
        var crushedCount = 0

        var y = 0
        while (y < h) {
            bitmap.getPixels(rowBuffer, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                val px = rowBuffer[x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
                val fineIdx = (luma * (FINE_BINS - 1)).toInt().coerceIn(0, FINE_BINS - 1)
                lumaFine[fineIdx]++

                val histIdx = (luma * (HIST_BINS - 1)).toInt().coerceIn(0, HIST_BINS - 1)
                lumaBins[histIdx]++
                rBins[(r * (HIST_BINS - 1)) / 255]++
                gBins[(g * (HIST_BINS - 1)) / 255]++
                bBins[(b * (HIST_BINS - 1)) / 255]++

                if (luma > 0.94f) clippedCount++
                if (luma < 0.06f) crushedCount++

                if (luma in 0.10f..0.90f) {
                    sumR += r
                    sumG += g
                    sumB += b
                    wbCount++
                }

                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                if (maxC > 0) {
                    satSum += (maxC - minC).toFloat() / maxC.toFloat()
                }
                count++
                x += stepX
            }
            y += stepY
        }

        return buildAnalysis(
            count = count,
            wbCount = wbCount,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            satSum = satSum,
            clippedCount = clippedCount,
            crushedCount = crushedCount,
            lumaFine = lumaFine,
            lumaBins = lumaBins,
            rBins = rBins,
            gBins = gBins,
            bBins = bBins
        )
    }

    /**
     * Fast YUV_420_888 analyzer for live CameraX ImageAnalysis frames (zero Bitmap allocation).
     */
    fun analyzeYuvImage(image: Image): AutoSceneAnalysis {
        val planes = image.planes
        if (planes.size < 3) return AutoSceneAnalysis()

        val w = image.width
        val h = image.height
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val stepX = max(2, w / 96)
        val stepY = max(2, h / 72)

        val lumaFine = IntArray(FINE_BINS)
        val lumaBins = IntArray(HIST_BINS)
        val rBins = IntArray(HIST_BINS)
        val gBins = IntArray(HIST_BINS)
        val bBins = IntArray(HIST_BINS)

        var count = 0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var wbCount = 0
        var satSum = 0.0
        var clippedCount = 0
        var crushedCount = 0

        var row = 0
        while (row < h) {
            val yRowOffset = row * yRowStride
            val uvRow = row shr 1
            val uRowOffset = uvRow * uRowStride
            val vRowOffset = uvRow * vRowStride

            var col = 0
            while (col < w) {
                val yIdx = yRowOffset + col * yPixelStride
                val uvCol = col shr 1
                val uIdx = uRowOffset + uvCol * uPixelStride
                val vIdx = vRowOffset + uvCol * vPixelStride

                if (yIdx < yBuf.limit() && uIdx < uBuf.limit() && vIdx < vBuf.limit()) {
                    val yVal = (yBuf.get(yIdx).toInt() and 0xFF)
                    val uVal = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                    val vVal = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                    val r = (yVal + 1.402f * vVal).toInt().coerceIn(0, 255)
                    val g = (yVal - 0.344136f * uVal - 0.714136f * vVal).toInt().coerceIn(0, 255)
                    val b = (yVal + 1.772f * uVal).toInt().coerceIn(0, 255)

                    val luma = yVal / 255f
                    val fineIdx = (luma * (FINE_BINS - 1)).toInt().coerceIn(0, FINE_BINS - 1)
                    lumaFine[fineIdx]++

                    val histIdx = (luma * (HIST_BINS - 1)).toInt().coerceIn(0, HIST_BINS - 1)
                    lumaBins[histIdx]++
                    rBins[(r * (HIST_BINS - 1)) / 255]++
                    gBins[(g * (HIST_BINS - 1)) / 255]++
                    bBins[(b * (HIST_BINS - 1)) / 255]++

                    if (luma > 0.94f) clippedCount++
                    if (luma < 0.06f) crushedCount++

                    if (luma in 0.10f..0.90f) {
                        sumR += r
                        sumG += g
                        sumB += b
                        wbCount++
                    }

                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    if (maxC > 0) {
                        satSum += (maxC - minC).toFloat() / maxC.toFloat()
                    }
                    count++
                }
                col += stepX
            }
            row += stepY
        }

        return buildAnalysis(
            count = count,
            wbCount = wbCount,
            sumR = sumR,
            sumG = sumG,
            sumB = sumB,
            satSum = satSum,
            clippedCount = clippedCount,
            crushedCount = crushedCount,
            lumaFine = lumaFine,
            lumaBins = lumaBins,
            rBins = rBins,
            gBins = gBins,
            bBins = bBins
        )
    }

    private fun buildAnalysis(
        count: Int,
        wbCount: Int,
        sumR: Double,
        sumG: Double,
        sumB: Double,
        satSum: Double,
        clippedCount: Int,
        crushedCount: Int,
        lumaFine: IntArray,
        lumaBins: IntArray,
        rBins: IntArray,
        gBins: IntArray,
        bBins: IntArray
    ): AutoSceneAnalysis {
        if (count == 0) return AutoSceneAnalysis()

        val p05 = percentile(lumaFine, count, 0.05f)
        val p25 = percentile(lumaFine, count, 0.25f)
        val p50 = percentile(lumaFine, count, 0.50f)
        val p90 = percentile(lumaFine, count, 0.90f)
        val p95 = percentile(lumaFine, count, 0.95f)

        val dynamicRange = (p95 - p05).coerceIn(0.05f, 1f)
        val clippedRatio = clippedCount.toFloat() / count
        val crushedRatio = crushedCount.toFloat() / count
        val avgSat = (satSum / count).toFloat()

        // Gentle exposure nudge so we enhance the camera's exposure rather than washing out shadows
        val targetMid = 0.46f
        var exposureDeltaEv = if (p50 > 0.04f) {
            (ln((targetMid / p50).toDouble()) / ln(2.0)).toFloat() * 0.42f
        } else {
            0.38f
        }
        if (clippedRatio > 0.06f && exposureDeltaEv > 0f) {
            exposureDeltaEv *= 0.25f
        }
        exposureDeltaEv = exposureDeltaEv.coerceIn(-0.30f, 0.38f)

        // Clean, natural flagship tone mapping (anchored blacks, smooth highlights)
        var contrastBoost = 1.07f
        var shadowLift = 0.08f
        var highlightPull = -0.10f

        val sceneLabel = when {
            p50 < 0.24f -> {
                shadowLift = 0.16f
                highlightPull = -0.06f
                contrastBoost = 1.05f
                "LOW LIGHT"
            }
            dynamicRange > 0.76f && p25 < 0.25f -> {
                shadowLift = 0.18f
                highlightPull = -0.18f
                contrastBoost = 1.06f
                "BACKLIT HDR"
            }
            p50 > 0.65f || clippedRatio > 0.10f -> {
                highlightPull = -0.24f
                shadowLift = 0.02f
                contrastBoost = 1.08f
                "HIGH KEY"
            }
            (p90 - p05) < 0.46f -> {
                contrastBoost = 1.13f
                shadowLift = 0.04f
                highlightPull = -0.08f
                "FLAT / HAZY"
            }
            crushedRatio > 0.16f -> {
                shadowLift = 0.14f
                highlightPull = -0.10f
                "HIGH CONTRAST"
            }
            else -> "BALANCED"
        }

        // Subtle cast cleanup (keeps natural lighting mood intact)
        var wbWarmthDelta = 0.008f
        var wbTintDelta = 0f
        if (wbCount > 20) {
            val meanR = (sumR / wbCount).toFloat().coerceAtLeast(1f)
            val meanG = (sumG / wbCount).toFloat().coerceAtLeast(1f)
            val meanB = (sumB / wbCount).toFloat().coerceAtLeast(1f)
            val gray = (meanR + meanG + meanB) / 3f

            val rRatio = (gray / meanR) - 1f
            val bRatio = (gray / meanB) - 1f
            val gRatio = (gray / meanG) - 1f

            wbWarmthDelta = (0.008f + (rRatio - bRatio) * 0.16f).coerceIn(-0.08f, 0.08f)
            wbTintDelta = (gRatio * 0.14f).coerceIn(-0.06f, 0.06f)
        }

        // Tasteful vibrance boost without neon oversaturation
        val vibranceBoost = when {
            avgSat < 0.22f -> 0.18f
            avgSat < 0.36f -> 0.13f
            avgSat < 0.50f -> 0.08f
            else -> 0.03f
        }

        return AutoSceneAnalysis(
            sceneLabel = sceneLabel,
            exposureDeltaEv = exposureDeltaEv,
            contrastBoost = contrastBoost,
            shadowLift = shadowLift,
            highlightPull = highlightPull,
            vibranceBoost = vibranceBoost,
            wbWarmthDelta = wbWarmthDelta,
            wbTintDelta = wbTintDelta,
            medianLuma = p50,
            dynamicRange = dynamicRange,
            lumaHistogram = normalizeHistogram(lumaBins),
            redHistogram = normalizeHistogram(rBins),
            greenHistogram = normalizeHistogram(gBins),
            blueHistogram = normalizeHistogram(bBins)
        )
    }

    private fun percentile(bins: IntArray, total: Int, p: Float): Float {
        val target = (total * p).toInt()
        var acc = 0
        for (i in bins.indices) {
            acc += bins[i]
            if (acc >= target) {
                return i.toFloat() / (bins.size - 1)
            }
        }
        return 1f
    }

    private fun normalizeHistogram(bins: IntArray): List<Float> {
        val peak = (bins.maxOrNull() ?: 1).coerceAtLeast(1)
        return bins.map { (it.toFloat() / peak).coerceIn(0f, 1f) }
    }

    fun smoothAnalysis(prev: AutoSceneAnalysis, next: AutoSceneAnalysis, alpha: Float = 0.22f): AutoSceneAnalysis {
        val inv = 1f - alpha
        return AutoSceneAnalysis(
            sceneLabel = next.sceneLabel,
            exposureDeltaEv = prev.exposureDeltaEv * inv + next.exposureDeltaEv * alpha,
            contrastBoost = prev.contrastBoost * inv + next.contrastBoost * alpha,
            shadowLift = prev.shadowLift * inv + next.shadowLift * alpha,
            highlightPull = prev.highlightPull * inv + next.highlightPull * alpha,
            vibranceBoost = prev.vibranceBoost * inv + next.vibranceBoost * alpha,
            wbWarmthDelta = prev.wbWarmthDelta * inv + next.wbWarmthDelta * alpha,
            wbTintDelta = prev.wbTintDelta * inv + next.wbTintDelta * alpha,
            medianLuma = prev.medianLuma * inv + next.medianLuma * alpha,
            dynamicRange = prev.dynamicRange * inv + next.dynamicRange * alpha,
            lumaHistogram = next.lumaHistogram,
            redHistogram = next.redHistogram,
            greenHistogram = next.greenHistogram,
            blueHistogram = next.blueHistogram
        )
    }

    fun resolveGradeParams(
        mode: GradingMode,
        preset: CinemaLutPreset,
        analysis: AutoSceneAnalysis,
        intensity: Float
    ): ResolvedGradeParams {
        val clampedIntensity = intensity.coerceIn(0f, 1f)
        return when (mode) {
            GradingMode.SMART_AUTO -> {
                // Balanced, natural flagship enhancement: clean dynamic range + rich color without plastic artifacts
                val expGain = 2f.pow(analysis.exposureDeltaEv)
                val rGain = (1f + analysis.wbWarmthDelta).coerceIn(0.88f, 1.14f)
                val gGain = (1f + analysis.wbTintDelta).coerceIn(0.92f, 1.08f)
                val bGain = (1f - analysis.wbWarmthDelta).coerceIn(0.88f, 1.14f)
                ResolvedGradeParams(
                    exposureGain = expGain,
                    rGain = rGain,
                    gGain = gGain,
                    bGain = bGain,
                    contrast = analysis.contrastBoost,
                    shadows = analysis.shadowLift,
                    highlights = analysis.highlightPull,
                    saturation = 1.05f,
                    vibrance = analysis.vibranceBoost,
                    filmFade = 0f,
                    sharpness = 0.08f,
                    skyFoliagePop = 0.10f,
                    shadowTint = Vec3(-0.002f, 0.001f, 0.004f),
                    midTint = Vec3(0.003f, 0.001f, -0.001f),
                    highlightTint = Vec3(0.005f, 0.003f, -0.002f),
                    monochrome = false,
                    intensity = clampedIntensity,
                    sceneLabel = analysis.sceneLabel
                )
            }

            GradingMode.SMART_PLUS_LUT -> {
                val expGain = 2f.pow(analysis.exposureDeltaEv * 0.65f)
                val warmth = preset.warmth + analysis.wbWarmthDelta * 0.6f
                val tint = preset.tint + analysis.wbTintDelta * 0.6f
                ResolvedGradeParams(
                    exposureGain = expGain,
                    rGain = (1f + warmth).coerceIn(0.84f, 1.18f),
                    gGain = (1f + tint).coerceIn(0.90f, 1.10f),
                    bGain = (1f - warmth).coerceIn(0.84f, 1.18f),
                    contrast = (preset.contrast * 0.78f + analysis.contrastBoost * 0.22f).coerceIn(0.95f, 1.24f),
                    shadows = (preset.shadows + analysis.shadowLift * 0.45f).coerceIn(-0.18f, 0.24f),
                    highlights = (preset.highlights + analysis.highlightPull * 0.4f).coerceIn(-0.28f, 0.10f),
                    saturation = preset.saturation,
                    vibrance = (preset.vibrance + analysis.vibranceBoost * 0.35f).coerceIn(-0.1f, 0.28f),
                    filmFade = preset.filmFade,
                    sharpness = preset.sharpness,
                    skyFoliagePop = preset.skyFoliagePop,
                    shadowTint = preset.shadowTint,
                    midTint = preset.midTint,
                    highlightTint = preset.highlightTint,
                    monochrome = preset.monochrome,
                    intensity = clampedIntensity,
                    sceneLabel = analysis.sceneLabel
                )
            }

            GradingMode.LUT_ONLY -> {
                ResolvedGradeParams(
                    exposureGain = 1f,
                    rGain = (1f + preset.warmth).coerceIn(0.75f, 1.30f),
                    gGain = (1f + preset.tint).coerceIn(0.85f, 1.18f),
                    bGain = (1f - preset.warmth).coerceIn(0.75f, 1.30f),
                    contrast = preset.contrast,
                    shadows = preset.shadows,
                    highlights = preset.highlights,
                    saturation = preset.saturation,
                    vibrance = preset.vibrance,
                    filmFade = preset.filmFade,
                    sharpness = preset.sharpness,
                    skyFoliagePop = preset.skyFoliagePop,
                    shadowTint = preset.shadowTint,
                    midTint = preset.midTint,
                    highlightTint = preset.highlightTint,
                    monochrome = preset.monochrome,
                    intensity = clampedIntensity,
                    sceneLabel = "LUT MANUAL"
                )
            }
        }
    }
}
