package com.cinegrade.camera.color

import androidx.compose.ui.graphics.Color

enum class GradingMode(val label: String, val shortLabel: String) {
    SMART_AUTO("Smart Auto", "AUTO"),
    SMART_PLUS_LUT("Auto + LUT", "AUTO+LUT"),
    LUT_ONLY("LUT Only", "LUT")
}

data class Vec3(val r: Float, val g: Float, val b: Float)

data class CinemaLutPreset(
    val id: String,
    val name: String,
    val bestFor: String,
    val badgeColor: Color,
    val contrast: Float,
    val saturation: Float,
    val vibrance: Float,
    val warmth: Float,
    val tint: Float,
    val highlights: Float,
    val shadows: Float,
    val filmFade: Float,
    val sharpness: Float,
    val skyFoliagePop: Float,
    val shadowTint: Vec3,
    val midTint: Vec3,
    val highlightTint: Vec3,
    val monochrome: Boolean = false
)

object CinemaPresets {
    // Modeled after FixThePhoto Free Cinematic LUTs — tuned in linear light for natural, non-plastic results
    val CANON_CLEAN = CinemaLutPreset(
        id = "canon_clean",
        name = "Canon Clean",
        bestFor = "Best for: Portraits & Everyday",
        badgeColor = Color(0xFF5AC8FA),
        contrast = 1.07f,
        saturation = 1.03f,
        vibrance = 0.10f,
        warmth = 0.015f,
        tint = 0.0f,
        highlights = -0.10f,
        shadows = 0.10f,
        filmFade = 0.0f,
        sharpness = 0.08f,
        skyFoliagePop = 0.06f,
        shadowTint = Vec3(0.0f, 0.0f, 0.004f),
        midTint = Vec3(0.004f, 0.002f, -0.002f),
        highlightTint = Vec3(0.005f, 0.003f, -0.002f)
    )

    val SHINE_DAYLIGHT = CinemaLutPreset(
        id = "shine_daylight",
        name = "Shine",
        bestFor = "Best for: Bright Daylight & Travel",
        badgeColor = Color(0xFFFFD60A),
        contrast = 1.06f,
        saturation = 1.06f,
        vibrance = 0.14f,
        warmth = 0.02f,
        tint = 0.0f,
        highlights = -0.08f,
        shadows = 0.14f,
        filmFade = 0.0f,
        sharpness = 0.09f,
        skyFoliagePop = 0.10f,
        shadowTint = Vec3(0.002f, 0.002f, 0.0f),
        midTint = Vec3(0.005f, 0.004f, -0.002f),
        highlightTint = Vec3(0.008f, 0.006f, -0.003f)
    )

    val BEIGE_LIFESTYLE = CinemaLutPreset(
        id = "beige_colors",
        name = "Beige",
        bestFor = "Best for: Cafes, Fashion & Warm Indoors",
        badgeColor = Color(0xFFE6C8A0),
        contrast = 1.05f,
        saturation = 0.96f,
        vibrance = 0.08f,
        warmth = 0.045f,
        tint = 0.005f,
        highlights = -0.12f,
        shadows = 0.08f,
        filmFade = 0.012f,
        sharpness = 0.05f,
        skyFoliagePop = 0.0f,
        shadowTint = Vec3(0.008f, 0.004f, -0.008f),
        midTint = Vec3(0.012f, 0.006f, -0.010f),
        highlightTint = Vec3(0.015f, 0.008f, -0.010f)
    )

    val FOLIAGE_NATURE = CinemaLutPreset(
        id = "foliage_nature",
        name = "Foliage",
        bestFor = "Best for: Nature, Parks & Landscapes",
        badgeColor = Color(0xFF2EE59D),
        contrast = 1.09f,
        saturation = 1.08f,
        vibrance = 0.18f,
        warmth = 0.008f,
        tint = 0.004f,
        highlights = -0.12f,
        shadows = 0.12f,
        filmFade = 0.0f,
        sharpness = 0.10f,
        skyFoliagePop = 0.18f,
        shadowTint = Vec3(-0.004f, 0.005f, 0.002f),
        midTint = Vec3(0.0f, 0.004f, -0.002f),
        highlightTint = Vec3(0.006f, 0.005f, -0.002f)
    )

    val ULTRA_WATER = CinemaLutPreset(
        id = "ultra_water",
        name = "Ultra Water",
        bestFor = "Best for: Beaches, Lakes & Blue Skies",
        badgeColor = Color(0xFF38BDF8),
        contrast = 1.10f,
        saturation = 1.07f,
        vibrance = 0.16f,
        warmth = -0.015f,
        tint = 0.0f,
        highlights = -0.14f,
        shadows = 0.08f,
        filmFade = 0.0f,
        sharpness = 0.09f,
        skyFoliagePop = 0.20f,
        shadowTint = Vec3(-0.012f, 0.004f, 0.016f),
        midTint = Vec3(0.004f, 0.002f, 0.004f),
        highlightTint = Vec3(0.008f, 0.004f, -0.004f)
    )

    val VSCO_EVERYDAY = CinemaLutPreset(
        id = "vsco_film",
        name = "VSCO",
        bestFor = "Best for: Overcast & Everyday Film",
        badgeColor = Color(0xFFF5A623),
        contrast = 1.08f,
        saturation = 1.01f,
        vibrance = 0.09f,
        warmth = 0.02f,
        tint = 0.0f,
        highlights = -0.11f,
        shadows = 0.07f,
        filmFade = 0.012f,
        sharpness = 0.05f,
        skyFoliagePop = 0.04f,
        shadowTint = Vec3(-0.006f, 0.002f, 0.008f),
        midTint = Vec3(0.006f, 0.002f, -0.004f),
        highlightTint = Vec3(0.012f, 0.006f, -0.006f)
    )

    val WARM_LIGHT = CinemaLutPreset(
        id = "warm_light",
        name = "Warm Light",
        bestFor = "Best for: Golden Hour & Sunset",
        badgeColor = Color(0xFFFFBE3D),
        contrast = 1.06f,
        saturation = 1.06f,
        vibrance = 0.14f,
        warmth = 0.065f,
        tint = 0.008f,
        highlights = -0.12f,
        shadows = 0.10f,
        filmFade = 0.006f,
        sharpness = 0.06f,
        skyFoliagePop = 0.04f,
        shadowTint = Vec3(0.008f, 0.002f, -0.008f),
        midTint = Vec3(0.016f, 0.008f, -0.012f),
        highlightTint = Vec3(0.028f, 0.014f, -0.018f)
    )

    val CITY_FILM = CinemaLutPreset(
        id = "city_film",
        name = "City Film",
        bestFor = "Best for: Streets & Architecture",
        badgeColor = Color(0xFF00D2D3),
        contrast = 1.10f,
        saturation = 1.02f,
        vibrance = 0.10f,
        warmth = 0.02f,
        tint = -0.008f,
        highlights = -0.10f,
        shadows = 0.0f,
        filmFade = 0.010f,
        sharpness = 0.07f,
        skyFoliagePop = 0.05f,
        shadowTint = Vec3(-0.020f, 0.008f, 0.024f),
        midTint = Vec3(0.010f, 0.002f, -0.008f),
        highlightTint = Vec3(0.024f, 0.009f, -0.018f)
    )

    val BLUE_NIGHT = CinemaLutPreset(
        id = "blue_night",
        name = "Blue Night",
        bestFor = "Best for: Night & Moody Low-Light",
        badgeColor = Color(0xFF7B8FA1),
        contrast = 1.12f,
        saturation = 0.88f,
        vibrance = 0.06f,
        warmth = -0.03f,
        tint = 0.004f,
        highlights = -0.14f,
        shadows = 0.04f,
        filmFade = 0.012f,
        sharpness = 0.06f,
        skyFoliagePop = 0.0f,
        shadowTint = Vec3(-0.016f, 0.004f, 0.024f),
        midTint = Vec3(-0.004f, 0.0f, 0.008f),
        highlightTint = Vec3(0.010f, 0.008f, -0.004f)
    )

    val MONOCHROME = CinemaLutPreset(
        id = "monochrome",
        name = "B&W",
        bestFor = "Best for: Dramatic Street & Mixed Light",
        badgeColor = Color(0xFFD0D5DD),
        contrast = 1.16f,
        saturation = 0.0f,
        vibrance = 0.0f,
        warmth = 0.0f,
        tint = 0.0f,
        highlights = -0.12f,
        shadows = -0.05f,
        filmFade = 0.012f,
        sharpness = 0.10f,
        skyFoliagePop = 0.0f,
        shadowTint = Vec3(-0.004f, 0.0f, 0.006f),
        midTint = Vec3(0.0f, 0.0f, 0.0f),
        highlightTint = Vec3(0.010f, 0.008f, 0.002f),
        monochrome = true
    )

    val ALL = listOf(
        CANON_CLEAN,
        SHINE_DAYLIGHT,
        BEIGE_LIFESTYLE,
        FOLIAGE_NATURE,
        ULTRA_WATER,
        VSCO_EVERYDAY,
        WARM_LIGHT,
        CITY_FILM,
        BLUE_NIGHT,
        MONOCHROME
    )
}

data class AutoSceneAnalysis(
    val sceneLabel: String = "BALANCED",
    val exposureDeltaEv: Float = 0f,
    val contrastBoost: Float = 1.06f,
    val shadowLift: Float = 0.08f,
    val highlightPull: Float = -0.10f,
    val vibranceBoost: Float = 0.12f,
    val wbWarmthDelta: Float = 0f,
    val wbTintDelta: Float = 0f,
    val medianLuma: Float = 0.5f,
    val dynamicRange: Float = 0.7f,
    val lumaHistogram: List<Float> = List(32) { 0.1f },
    val redHistogram: List<Float> = List(32) { 0.1f },
    val greenHistogram: List<Float> = List(32) { 0.1f },
    val blueHistogram: List<Float> = List(32) { 0.1f }
)

data class ResolvedGradeParams(
    val exposureGain: Float = 1f,
    val rGain: Float = 1f,
    val gGain: Float = 1f,
    val bGain: Float = 1f,
    val contrast: Float = 1.06f,
    val shadows: Float = 0.08f,
    val highlights: Float = -0.10f,
    val saturation: Float = 1.05f,
    val vibrance: Float = 0.12f,
    val filmFade: Float = 0f,
    val sharpness: Float = 0.08f,
    val skyFoliagePop: Float = 0.08f,
    val shadowTint: Vec3 = Vec3(0f, 0f, 0f),
    val midTint: Vec3 = Vec3(0f, 0f, 0f),
    val highlightTint: Vec3 = Vec3(0f, 0f, 0f),
    val monochrome: Boolean = false,
    val intensity: Float = 0.88f,
    val sceneLabel: String = "BALANCED",
    val cubeLut: CubeLut3D? = null,
    val antiShakeClarityBoost: Float = 0f
)
