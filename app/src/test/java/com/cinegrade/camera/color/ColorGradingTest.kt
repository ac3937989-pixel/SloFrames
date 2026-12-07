package com.cinegrade.camera.color

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ColorGradingTest {

    @Test
    fun smartAutoGrader_liftsDarkLowLightScene() {
        val darkBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        darkBitmap.eraseColor(Color.rgb(32, 34, 38))

        val analysis = SmartAutoGrader.analyzeBitmap(darkBitmap)
        assertEquals("LOW LIGHT", analysis.sceneLabel)
        assertTrue("Expected positive exposure lift", analysis.exposureDeltaEv > 0.2f)
        assertTrue("Expected positive shadow lift", analysis.shadowLift > 0.15f)
    }

    @Test
    fun smartAutoGrader_protectsOverexposedHighlights() {
        val brightBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        brightBitmap.eraseColor(Color.rgb(245, 245, 242))

        val analysis = SmartAutoGrader.analyzeBitmap(brightBitmap)
        assertEquals("HIGH KEY", analysis.sceneLabel)
        assertTrue("Expected negative highlight pull", analysis.highlightPull < -0.2f)
    }

    @Test
    fun colorGradeEngine_enhancesSkyAndProtectsSkin() = runTest {
        val src = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        for (y in 0 until 40) {
            for (x in 0 until 40) {
                val color = if (y < 20) {
                    Color.rgb(120, 165, 215)
                } else {
                    Color.rgb(205, 152, 122)
                }
                src.setPixel(x, y, color)
            }
        }

        val analysis = SmartAutoGrader.analyzeBitmap(src)
        val params = SmartAutoGrader.resolveGradeParams(
            mode = GradingMode.SMART_AUTO,
            preset = CinemaPresets.FOLIAGE_NATURE,
            analysis = analysis,
            intensity = 1.0f
        )

        val graded = ColorGradeEngine.applyGradeToBitmap(src, params)
        assertEquals(src.width, graded.width)
        assertEquals(src.height, graded.height)

        val skyBefore = src.getPixel(20, 10)
        val skyAfter = graded.getPixel(20, 10)
        assertNotEquals(skyBefore, skyAfter)
        assertTrue(Color.blue(skyAfter) > Color.red(skyAfter) + 40)

        val skinAfter = graded.getPixel(20, 30)
        assertTrue(Color.red(skinAfter) > Color.green(skinAfter))
        assertTrue(Color.green(skinAfter) > Color.blue(skinAfter))
    }

    @Test
    fun monochromePreset_producesGrayscaleOutput() = runTest {
        val src = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(40, 180, 90))

        val params = SmartAutoGrader.resolveGradeParams(
            mode = GradingMode.LUT_ONLY,
            preset = CinemaPresets.MONOCHROME,
            analysis = AutoSceneAnalysis(),
            intensity = 1.0f
        )

        val graded = ColorGradeEngine.applyGradeToBitmap(src, params)
        val px = graded.getPixel(12, 12)
        val maxDiff = maxOf(
            kotlin.math.abs(Color.red(px) - Color.green(px)),
            kotlin.math.abs(Color.green(px) - Color.blue(px))
        )
        assertTrue("Expected near-neutral B&W pixel, got diff=$maxDiff", maxDiff <= 15)
    }

    @Test
    fun cubeLutParser_and_trilinearEngine_work() = runTest {
        // Build a 2x2x2 .cube LUT that swaps R and B channels
        val cubeText = """
            TITLE "SwapRB"
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            0.0 0.0 1.0
            0.0 1.0 0.0
            0.0 1.0 1.0
            1.0 0.0 0.0
            1.0 0.0 1.0
            1.0 1.0 0.0
            1.0 1.0 1.0
        """.trimIndent()

        val lut = CubeLutParser.parse(ByteArrayInputStream(cubeText.toByteArray()), "test_swap", "SwapRB")
        assertEquals("SwapRB", lut.name)
        assertEquals(2, lut.size)

        val src = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(255, 0, 0))

        val graded = ColorGradeEngine.applyGradeToBitmap(
            src,
            ResolvedGradeParams(intensity = 1.0f, cubeLut = lut)
        )
        val px = graded.getPixel(8, 8)
        assertTrue("Expected blue channel near 255", Color.blue(px) >= 250)
        assertTrue("Expected red channel near 0", Color.red(px) <= 5)
    }

    @Test
    fun deviceCapabilityProber_buildsAccurateLensZoomStops() {
        val s23Stops = com.cinegrade.camera.device.DeviceCapabilityProber.buildZoomStops(0.6f, 30.0f)
        assertEquals(listOf(0.6f, 1.0f, 3.0f, 10.0f), s23Stops)

        val standardStops = com.cinegrade.camera.device.DeviceCapabilityProber.buildZoomStops(1.0f, 4.0f)
        assertEquals(listOf(1.0f, 2.0f, 3.0f), standardStops)
    }

    @Test
    fun faceTrackerHelper_mirrorsAndMapsToScreenCorrectly() {
        val rect = android.graphics.Rect(100, 200, 300, 400)
        val backFace = com.cinegrade.camera.device.FaceTrackerHelper.mapRectToNormalized(
            rect = rect,
            imgW = 1000f,
            imgH = 1000f,
            imgAspect = 1f,
            mirrorX = false,
            trackingId = 1,
            isPrimary = true
        )
        assertEquals(0.1f, backFace.leftNorm, 0.001f)
        assertEquals(0.3f, backFace.rightNorm, 0.001f)

        val frontFace = com.cinegrade.camera.device.FaceTrackerHelper.mapRectToNormalized(
            rect = rect,
            imgW = 1000f,
            imgH = 1000f,
            imgAspect = 1f,
            mirrorX = true,
            trackingId = 1,
            isPrimary = true
        )
        assertEquals(0.7f, frontFace.leftNorm, 0.001f)
        assertEquals(0.9f, frontFace.rightNorm, 0.001f)

        val (sx, sy) = com.cinegrade.camera.device.FaceTrackerHelper.mapNormToScreen(
            nx = 0.5f,
            ny = 0.5f,
            imageAspect = 0.75f,
            viewW = 1080f,
            viewH = 2400f
        )
        assertEquals(540f, sx, 0.5f)
        assertEquals(1200f, sy, 0.5f)
    }

    @Test
    fun antiShakeStabilizer_neverExposesBlackCornersAtMaxOffset() {
        val maxOffset = com.cinegrade.camera.device.StabilizationOffset(
            shiftX = 0.075f,
            shiftY = 0.075f,
            rollRad = 0.042f,
            zoomScale = com.cinegrade.camera.device.AntiShakeStabilizer.OVERSCAN_ZOOM
        )
        val corners = listOf(
            Pair(-1f, -1f),
            Pair(1f, -1f),
            Pair(-1f, 1f),
            Pair(1f, 1f)
        )
        for ((x, y) in corners) {
            val (tx, ty) = com.cinegrade.camera.device.AntiShakeStabilizer.clampAndTransformPoint(x, y, maxOffset)
            assertTrue("X corner ($x,$y) exposed edge: $tx", kotlin.math.abs(tx) >= 1.0f)
            assertTrue("Y corner ($x,$y) exposed edge: $ty", kotlin.math.abs(ty) >= 1.0f)
        }
    }

    @Test
    fun captureFormatHelper_computesVideoSizesAndCropsPhotos() {
        assertEquals(
            Pair(1080, 1920),
            com.cinegrade.camera.device.CaptureFormatHelper.computeVideoSize(
                com.cinegrade.camera.device.VideoResolution.FHD_1080,
                com.cinegrade.camera.device.CaptureAspectRatio.RATIO_9_16
            )
        )
        assertEquals(
            Pair(3840, 2160),
            com.cinegrade.camera.device.CaptureFormatHelper.computeVideoSize(
                com.cinegrade.camera.device.VideoResolution.UHD_4K,
                com.cinegrade.camera.device.CaptureAspectRatio.RATIO_16_9
            )
        )
        assertEquals(
            Pair(1080, 1080),
            com.cinegrade.camera.device.CaptureFormatHelper.computeVideoSize(
                com.cinegrade.camera.device.VideoResolution.FHD_1080,
                com.cinegrade.camera.device.CaptureAspectRatio.RATIO_1_1
            )
        )

        val src = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        val square = com.cinegrade.camera.device.CaptureFormatHelper.cropBitmapToAspectRatio(
            src,
            com.cinegrade.camera.device.CaptureAspectRatio.RATIO_1_1
        )
        assertEquals(300, square.width)
        assertEquals(300, square.height)
    }

    @Test
    fun faceTrackerHelper_rejectsSingleFrameFalsePositive() {
        val ghost = com.cinegrade.camera.device.TrackedFaceBox(
            trackingId = 99,
            leftNorm = 0.2f,
            topNorm = 0.2f,
            rightNorm = 0.4f,
            bottomNorm = 0.4f,
            imageAspect = 0.75f,
            isPrimary = false
        )
        // First detection frame must return empty (prevents flashing square on blankets/objects)
        assertTrue(com.cinegrade.camera.device.FaceTrackerHelper.filterConfirmedFaces(emptyList(), listOf(ghost)).isEmpty())
        // Second consecutive detection confirms it
        val confirmed = com.cinegrade.camera.device.FaceTrackerHelper.filterConfirmedFaces(listOf(ghost), listOf(ghost))
        assertEquals(1, confirmed.size)
        assertTrue(confirmed[0].isPrimary)
    }

    @Test
    fun deviceCapabilityProber_classifiesLowMidHighTiers() {
        assertEquals(
            com.cinegrade.camera.device.DeviceTier.LOW,
            com.cinegrade.camera.device.DeviceCapabilityProber.classifyTier(
                isLowRam = true,
                totalRamGb = 3.0,
                memoryClassMb = 128,
                cpuCores = 4
            )
        )
        assertEquals(
            com.cinegrade.camera.device.DeviceTier.MID,
            com.cinegrade.camera.device.DeviceCapabilityProber.classifyTier(
                isLowRam = false,
                totalRamGb = 6.0,
                memoryClassMb = 256,
                cpuCores = 8
            )
        )
        assertEquals(
            com.cinegrade.camera.device.DeviceTier.HIGH,
            com.cinegrade.camera.device.DeviceCapabilityProber.classifyTier(
                isLowRam = false,
                totalRamGb = 8.0,
                memoryClassMb = 512,
                cpuCores = 8
            )
        )
    }
}
