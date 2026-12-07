package com.cinegrade.camera.color

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object ColorGradeEngine {

    // Precomputed sRGB <-> Linear lookup tables for fast, accurate filmic color grading
    private val SRGB_TO_LINEAR = FloatArray(256) { i ->
        val s = i / 255f
        if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).pow(2.4f)
    }

    private const val LIN_LUT_SIZE = 2048
    private val LINEAR_TO_SRGB = IntArray(LIN_LUT_SIZE + 1) { i ->
        val l = i.toFloat() / LIN_LUT_SIZE
        val s = if (l <= 0.0031308f) l * 12.92f else 1.055f * l.pow(1f / 2.4f) - 0.055f
        (s * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    private const val SQRT_LUT_SIZE = 4096
    private val SQRT_LUT = FloatArray(SQRT_LUT_SIZE + 1) { i ->
        kotlin.math.sqrt(i.toFloat() / SQRT_LUT_SIZE)
    }

    /**
     * Applies natural flagship-style color grading in linear light:
     * - Linear exposure & subtle white balance correction (preserves hue accuracy)
     * - Filmic highlight roll-off (bright whites stay clean, never muddy gray)
     * - Mid-shadow lift with anchored blacks (rich depth, zero washed-out haze)
     * - Skin-safe vibrance + subtle color density (rich velvety color, never neon)
     * - Ultra-gentle optional micro-crispness (no crunchy oversharpening halos)
     */
    suspend fun applyGradeToBitmap(
        source: Bitmap,
        params: ResolvedGradeParams,
        workerCap: Int = 8
    ): Bitmap = coroutineScope {
        val width = source.width
        val height = source.height
        val totalPixels = width * height
        val pixels = IntArray(totalPixels)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val workerCount = Runtime.getRuntime().availableProcessors().coerceIn(2, workerCap.coerceAtLeast(2))
        val rowsPerChunk = (height + workerCount - 1) / workerCount

        val expR = params.exposureGain * params.rGain
        val expG = params.exposureGain * params.gGain
        val expB = params.exposureGain * params.bGain
        val contrast = params.contrast
        val shadows = params.shadows
        val highlights = params.highlights
        val saturation = params.saturation
        val vibrance = params.vibrance
        val filmFade = params.filmFade
        val skyFoliagePop = params.skyFoliagePop
        val sharpness = (params.sharpness + params.antiShakeClarityBoost) * params.intensity
        val shR = params.shadowTint.r
        val shG = params.shadowTint.g
        val shB = params.shadowTint.b
        val midR = params.midTint.r
        val midG = params.midTint.g
        val midB = params.midTint.b
        val hiR = params.highlightTint.r
        val hiG = params.highlightTint.g
        val hiB = params.highlightTint.b
        val monochrome = params.monochrome
        val intensity = params.intensity
        val invIntensity = 1f - intensity
        val cubeLut = params.cubeLut

        if (cubeLut != null) {
            val lutJobs = (0 until workerCount).map { chunkIdx ->
                val startRow = chunkIdx * rowsPerChunk
                val endRow = min(height, startRow + rowsPerChunk)
                async(Dispatchers.Default) {
                    if (startRow >= endRow) return@async
                    val startIdx = startRow * width
                    val endIdx = endRow * width
                    val n = cubeLut.size
                    val maxIdx = n - 1
                    val lutData = cubeLut.data
                    val n3 = n * 3
                    val nn3 = n * n * 3
                    var i = startIdx
                    while (i < endIdx) {
                        val px = pixels[i]
                        val a = px and -0x1000000
                        val origR = ((px ushr 16) and 0xFF) / 255f
                        val origG = ((px ushr 8) and 0xFF) / 255f
                        val origB = (px and 0xFF) / 255f

                        val rf = (origR * maxIdx).coerceIn(0f, maxIdx.toFloat())
                        val gf = (origG * maxIdx).coerceIn(0f, maxIdx.toFloat())
                        val bf = (origB * maxIdx).coerceIn(0f, maxIdx.toFloat())

                        val r0 = rf.toInt().coerceIn(0, maxIdx)
                        val g0 = gf.toInt().coerceIn(0, maxIdx)
                        val b0 = bf.toInt().coerceIn(0, maxIdx)
                        val r1 = min(r0 + 1, maxIdx)
                        val g1 = min(g0 + 1, maxIdx)
                        val b1 = min(b0 + 1, maxIdx)

                        val dr = rf - r0
                        val dg = gf - g0
                        val db = bf - b0

                        val i000 = b0 * nn3 + g0 * n3 + r0 * 3
                        val i100 = b0 * nn3 + g0 * n3 + r1 * 3
                        val i010 = b0 * nn3 + g1 * n3 + r0 * 3
                        val i110 = b0 * nn3 + g1 * n3 + r1 * 3
                        val i001 = b1 * nn3 + g0 * n3 + r0 * 3
                        val i101 = b1 * nn3 + g0 * n3 + r1 * 3
                        val i011 = b1 * nn3 + g1 * n3 + r0 * 3
                        val i111 = b1 * nn3 + g1 * n3 + r1 * 3

                        val lr = trilinear(lutData, i000, i100, i010, i110, i001, i101, i011, i111, 0, dr, dg, db)
                        val lg = trilinear(lutData, i000, i100, i010, i110, i001, i101, i011, i111, 1, dr, dg, db)
                        val lb = trilinear(lutData, i000, i100, i010, i110, i001, i101, i011, i111, 2, dr, dg, db)

                        val outR = (origR * invIntensity + lr * intensity).coerceIn(0f, 1f)
                        val outG = (origG * invIntensity + lg * intensity).coerceIn(0f, 1f)
                        val outB = (origB * invIntensity + lb * intensity).coerceIn(0f, 1f)

                        val ir = (outR * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val ig = (outG * 255f + 0.5f).toInt().coerceIn(0, 255)
                        val ib = (outB * 255f + 0.5f).toInt().coerceIn(0, 255)
                        pixels[i] = a or (ir shl 16) or (ig shl 8) or ib
                        i++
                    }
                }
            }
            lutJobs.awaitAll()
            return@coroutineScope Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }

        val srgbToLin = SRGB_TO_LINEAR
        val linToSrgb = LINEAR_TO_SRGB

        val colorJobs = (0 until workerCount).map { chunkIdx ->
            val startRow = chunkIdx * rowsPerChunk
            val endRow = min(height, startRow + rowsPerChunk)
            async(Dispatchers.Default) {
                if (startRow >= endRow) return@async
                val startIdx = startRow * width
                val endIdx = endRow * width
                var i = startIdx
                while (i < endIdx) {
                    val px = pixels[i]
                    val a = px and -0x1000000
                    val origLinR = srgbToLin[(px ushr 16) and 0xFF]
                    val origLinG = srgbToLin[(px ushr 8) and 0xFF]
                    val origLinB = srgbToLin[px and 0xFF]

                    // 1. Exposure + WB in linear light (hue-preserving)
                    var r = origLinR * expR
                    var g = origLinG * expG
                    var b = origLinB * expB

                    // 2. Filmic highlight compression (only rolls off bright peaks > 0.65, whites stay white)
                    val hStrength = 0.7f - highlights * 1.4f
                    r = filmicRollOff(r, hStrength)
                    g = filmicRollOff(g, hStrength)
                    b = filmicRollOff(b, hStrength)

                    // 3. Anchored shadow recovery (lifts dark midtones without washing out deep blacks)
                    val linLuma = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                    if (shadows != 0f) {
                        // Bell-shaped shadow weight peaking around luma 0.14, tapering to 0 at black 0.0
                        val anchor = (linLuma / (linLuma + 0.035f))
                        val shadowBand = anchor * (1f - linLuma) * (1f - linLuma) * 1.6f
                        val gain = (1f + shadows * shadowBand).coerceIn(0.6f, 1.8f)
                        r = (r * gain).coerceIn(0f, 1f)
                        g = (g * gain).coerceIn(0f, 1f)
                        b = (b * gain).coerceIn(0f, 1f)
                    }

                    // Convert to perceptual domain briefly for smooth filmic contrast & color grading
                    var pr = fastLinToPerceptual(r)
                    var pg = fastLinToPerceptual(g)
                    var pb = fastLinToPerceptual(b)

                    // 4. Clean photographic contrast curve
                    pr = smoothContrast(pr, contrast)
                    pg = smoothContrast(pg, contrast)
                    pb = smoothContrast(pb, contrast)

                    // 5. Monochrome OR Natural Skin-Safe Vibrance + Rich Color Density
                    val pLuma = 0.2126f * pr + 0.7152f * pg + 0.0722f * pb
                    if (monochrome) {
                        pr = pLuma
                        pg = pLuma
                        pb = pLuma
                    } else {
                        val maxC = max(pr, max(pg, pb))
                        val minC = min(pr, min(pg, pb))
                        val curSat = maxC - minC

                        // Protect natural warm skin hues (r > g > b)
                        val rg = pr - pg
                        val gb = pg - pb
                        val skinMask = if (rg > 0f && gb > 0f) {
                            (min(rg * 5f, gb * 6f) * (1f - max(0f, rg - 0.26f) * 3f)).coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        // Gentle blue/green depth without neon clipping
                        val coolGreenWeight = if (pb > pr || pg > pr) {
                            (max(pb - pr, pg - pr) * 1.6f).coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        // Taper vibrance as color approaches saturation so already-vivid objects never look neon
                        val vibFactor = 1f + vibrance * (1f - curSat) * (1f - curSat) * (1f - 0.75f * skinMask)
                        val satFactor = ((saturation + skyFoliagePop * coolGreenWeight * 0.5f) * vibFactor)
                            .coerceIn(0f, 1.38f)

                        // Rich color density: slightly deepen saturated blues/greens instead of brightening them
                        val densityLuma = (pLuma - skyFoliagePop * coolGreenWeight * 0.025f).coerceIn(0f, 1f)

                        pr = (densityLuma + (pr - pLuma) * satFactor).coerceIn(0f, 1f)
                        pg = (densityLuma + (pg - pLuma) * satFactor).coerceIn(0f, 1f)
                        pb = (densityLuma + (pb - pLuma) * satFactor).coerceIn(0f, 1f)
                    }

                    // 6. Subtle 3-way color harmony
                    val sW = (1f - pLuma) * (1f - pLuma)
                    val hW = pLuma * pLuma
                    val mW = (4f * pLuma * (1f - pLuma)).coerceIn(0f, 1f)

                    pr = (pr + shR * sW + midR * mW + hiR * hW).coerceIn(0f, 1f)
                    pg = (pg + shG * sW + midG * mW + hiG * hW).coerceIn(0f, 1f)
                    pb = (pb + shB * sW + midB * mW + hiB * hW).coerceIn(0f, 1f)

                    // 7. Very subtle matte fade only on film presets
                    if (filmFade > 0f) {
                        val scale = 1f - filmFade
                        pr = filmFade + pr * scale
                        pg = filmFade + pg * scale
                        pb = filmFade + pb * scale
                    }

                    // Blend with original perceptual values
                    val origPr = fastLinToPerceptual(origLinR)
                    val origPg = fastLinToPerceptual(origLinG)
                    val origPb = fastLinToPerceptual(origLinB)

                    val outPr = (origPr * invIntensity + pr * intensity).coerceIn(0f, 1f)
                    val outPg = (origPg * invIntensity + pg * intensity).coerceIn(0f, 1f)
                    val outPb = (origPb * invIntensity + pb * intensity).coerceIn(0f, 1f)

                    // Back to linear -> sRGB LUT for clean output
                    val outLinR = outPr * outPr
                    val outLinG = outPg * outPg
                    val outLinB = outPb * outPb

                    val ir = linToSrgb[(outLinR * LIN_LUT_SIZE).toInt().coerceIn(0, LIN_LUT_SIZE)]
                    val ig = linToSrgb[(outLinG * LIN_LUT_SIZE).toInt().coerceIn(0, LIN_LUT_SIZE)]
                    val ib = linToSrgb[(outLinB * LIN_LUT_SIZE).toInt().coerceIn(0, LIN_LUT_SIZE)]

                    pixels[i] = a or (ir shl 16) or (ig shl 8) or ib
                    i++
                }
            }
        }
        colorJobs.awaitAll()

        // 8. Ultra-gentle micro-detail clarity using rolling 2-row buffer (avoids duplicating full-res pixel array)
        if (sharpness > 0.02f && width > 2 && height > 2) {
            var prevRow = IntArray(width)
            System.arraycopy(pixels, 0, prevRow, 0, width)
            var currRow = IntArray(width)

            for (row in 1 until (height - 1)) {
                val rowOffset = row * width
                System.arraycopy(pixels, rowOffset, currRow, 0, width)
                for (col in 1 until (width - 1)) {
                    val idx = rowOffset + col
                    val c = currRow[col]
                    val u = prevRow[col]
                    val d = pixels[idx + width]
                    val l = currRow[col - 1]
                    val rPx = currRow[col + 1]

                    val cL = fastLuma(c)
                    val avgL = (fastLuma(u) + fastLuma(d) + fastLuma(l) + fastLuma(rPx)) ushr 2
                    val diff = cL - avgL

                    if (abs(diff) in 3..45) {
                        val delta = (diff * sharpness).toInt().coerceIn(-8, 8)
                        val a = c and -0x1000000
                        val nr = (((c ushr 16) and 0xFF) + delta).coerceIn(0, 255)
                        val ng = (((c ushr 8) and 0xFF) + delta).coerceIn(0, 255)
                        val nb = ((c and 0xFF) + delta).coerceIn(0, 255)
                        pixels[idx] = a or (nr shl 16) or (ng shl 8) or nb
                    }
                }
                val tmp = prevRow
                prevRow = currRow
                currRow = tmp
            }
        }

        val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        outBitmap
    }

    private fun trilinear(
        data: FloatArray,
        i000: Int, i100: Int, i010: Int, i110: Int,
        i001: Int, i101: Int, i011: Int, i111: Int,
        ch: Int,
        dr: Float, dg: Float, db: Float
    ): Float {
        val c00 = data[i000 + ch] + (data[i100 + ch] - data[i000 + ch]) * dr
        val c10 = data[i010 + ch] + (data[i110 + ch] - data[i010 + ch]) * dr
        val c01 = data[i001 + ch] + (data[i101 + ch] - data[i001 + ch]) * dr
        val c11 = data[i011 + ch] + (data[i111 + ch] - data[i011 + ch]) * dr
        val c0 = c00 + (c10 - c00) * dg
        val c1 = c01 + (c11 - c01) * dg
        return c0 + (c1 - c0) * db
    }

    private fun fastLuma(px: Int): Int {
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        return (r * 77 + g * 150 + b * 29) ushr 8
    }

    private fun fastLinToPerceptual(x: Float): Float {
        val idx = (x * SQRT_LUT_SIZE).toInt().coerceIn(0, SQRT_LUT_SIZE)
        return SQRT_LUT[idx]
    }

    private fun filmicRollOff(x: Float, strength: Float): Float {
        if (x <= 0.65f) return x.coerceAtLeast(0f)
        val over = x - 0.65f
        val knee = 0.35f
        val compressed = over / (1f + over * strength.coerceIn(0.3f, 1.8f))
        return (0.65f + (compressed / (1f + compressed * 0.25f)).coerceAtMost(knee)).coerceIn(0f, 1f)
    }

    private fun smoothContrast(x: Float, contrast: Float): Float {
        val centered = x - 0.48f
        val scaled = 0.48f + centered * contrast
        val clamped = scaled.coerceIn(0f, 1f)
        val s = clamped * clamped * (3f - 2f * clamped)
        val blend = ((contrast - 1f) * 0.35f).coerceIn(0f, 0.25f)
        return (clamped * (1f - blend) + s * blend).coerceIn(0f, 1f)
    }
}
