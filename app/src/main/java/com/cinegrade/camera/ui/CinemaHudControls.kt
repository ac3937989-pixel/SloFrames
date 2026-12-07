package com.cinegrade.camera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinegrade.camera.color.CinemaLutPreset
import com.cinegrade.camera.color.CinemaPresets
import com.cinegrade.camera.color.CubeLut3D
import com.cinegrade.camera.color.GradingMode
import com.cinegrade.camera.color.OnlineCubeLut
import com.cinegrade.camera.color.OnlineLutCatalog
import com.cinegrade.camera.device.CaptureAspectRatio
import com.cinegrade.camera.device.DeviceCameraMode
import com.cinegrade.camera.device.VideoFps
import com.cinegrade.camera.device.VideoResolution
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// iPhone-inspired translucent frosted glass palette
private val GlassFill = Color(0x47000000)
private val GlassSelectedFill = Color(0x3DFFFFFF)
private val GlassSheetBg = Color(0xBA111318)
private val GlassBorder = Color(0x33FFFFFF)
private val GlassBorderActive = Color(0x99FFFFFF)
private val AppleYellow = Color(0xFFFFD60A)
private val AppleMint = Color(0xFF32D74B)
private val AppleRed = Color(0xFFFF453A)

@Composable
fun SimpleTopBar(
    state: CameraUiState,
    onFlashClick: () -> Unit,
    onToggleLivePreview: () -> Unit,
    onToggleFormatMenu: () -> Unit,
    onToggleAntiShake: () -> Unit,
    onToggleSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Flash circle
        if (state.deviceProfile.hasFlash && !state.isRecording) {
            IconButton(
                onClick = onFlashClick,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(GlassFill)
                    .border(0.6.dp, GlassBorder, CircleShape)
            ) {
                val icon = when (state.flashOption) {
                    FlashOption.OFF -> Icons.Rounded.FlashOff
                    FlashOption.AUTO -> Icons.Rounded.FlashAuto
                    FlashOption.ON -> Icons.Rounded.FlashOn
                }
                Icon(
                    imageVector = icon,
                    contentDescription = "Flash",
                    tint = if (state.flashOption == FlashOption.OFF) Color.White.copy(alpha = 0.88f) else AppleYellow,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Spacer(Modifier.size(38.dp))
        }

        // Center: Recording timer OR sleek single-row translucent Look + Format pills
        if (state.isRecording) {
            val mins = state.recordingSeconds / 60
            val secs = state.recordingSeconds % 60
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AppleRed.copy(alpha = 0.90f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = String.format(Locale.US, "%02d:%02d", mins, secs),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val activeName = when {
                    state.selectedCubeLut != null -> state.selectedCubeLut.name
                    state.gradingMode == GradingMode.SMART_AUTO -> "Auto"
                    else -> state.selectedPreset.name
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (state.liveGradedPreview) GlassFill else Color(0x28000000))
                        .border(0.6.dp, if (state.liveGradedPreview) GlassBorderActive else GlassBorder, CircleShape)
                        .clickable(onClick = onToggleLivePreview)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (state.liveGradedPreview) AppleMint else Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = activeName,
                        color = Color.White.copy(alpha = if (state.liveGradedPreview) 0.96f else 0.6f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Format pill right in the single top row
                val formatLabel = if (state.isVideoMode) {
                    "${state.videoResolution.label}·${state.videoFps.fps}·${state.aspectRatio.label}"
                } else {
                    state.aspectRatio.label
                }
                Text(
                    text = formatLabel,
                    color = if (state.formatMenuOpen) AppleYellow else Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (state.formatMenuOpen) GlassSelectedFill else GlassFill)
                        .border(
                            0.6.dp,
                            if (state.formatMenuOpen) AppleYellow.copy(alpha = 0.7f) else GlassBorder,
                            CircleShape
                        )
                        .clickable(onClick = onToggleFormatMenu)
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
        }

        // Right: Steady pill + Options pill matching the resolution/format pill style
        if (!state.isRecording) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (state.antiShakeEnabled) GlassSelectedFill else GlassFill)
                        .border(
                            0.6.dp,
                            if (state.antiShakeEnabled) AppleYellow.copy(alpha = 0.7f) else GlassBorder,
                            CircleShape
                        )
                        .clickable(onClick = onToggleAntiShake)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Waves,
                        contentDescription = "Anti-Shake Steady",
                        tint = if (state.antiShakeEnabled) AppleYellow else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Steady",
                        color = if (state.antiShakeEnabled) AppleYellow else Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (state.settingsOpen) GlassSelectedFill else GlassFill)
                        .border(
                            0.6.dp,
                            if (state.settingsOpen) AppleYellow.copy(alpha = 0.7f) else GlassBorder,
                            CircleShape
                        )
                        .clickable(onClick = onToggleSettings)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Options",
                        tint = if (state.settingsOpen) AppleYellow else Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        } else {
            Spacer(Modifier.size(38.dp))
        }
    }
}

@Composable
fun SimpleSettingsSheet(
    state: CameraUiState,
    onToggleLivePreview: () -> Unit,
    onToggleAntiShake: () -> Unit,
    onToggleKeepOriginal: () -> Unit,
    onToggleHighRes: () -> Unit,
    onToggleFaceTracking: () -> Unit,
    onToggleGrid: () -> Unit,
    onIntensityChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.settingsOpen,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(GlassSheetBg)
                .border(0.6.dp, GlassBorder, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val profile = state.deviceProfile
            val hwTags = buildList {
                add(profile.deviceTitle)
                add("${profile.maxMegapixels}MP")
                if (profile.hasOis) add("OIS")
                if (profile.supportsRaw) add("RAW")
            }.joinToString(" · ")
            Text(
                text = hwTags,
                color = AppleMint,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0x2EFFFFFF))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )

            SimpleToggleRow(
                title = "Anti-Shake (Steady)",
                subtitle = "Stabilizes videos & photos even without OIS",
                checked = state.antiShakeEnabled,
                onCheckedChange = { onToggleAntiShake() }
            )

            SimpleToggleRow(
                title = "Live Graded Preview",
                subtitle = "See color grading before taking the photo",
                checked = state.liveGradedPreview,
                onCheckedChange = { onToggleLivePreview() }
            )

            SimpleToggleRow(
                title = "Max Photo Quality (${profile.maxMegapixels}MP)",
                subtitle = "Use device full-quality processing",
                checked = state.highResQuality,
                onCheckedChange = { onToggleHighRes() }
            )

            SimpleToggleRow(
                title = "Save Original Photo Too",
                subtitle = "Keep an unedited copy in your gallery",
                checked = state.keepOriginal,
                onCheckedChange = { onToggleKeepOriginal() }
            )

            SimpleToggleRow(
                title = "Face Tracking",
                subtitle = "Track faces and keep focus on them",
                checked = state.faceTrackingEnabled,
                onCheckedChange = { onToggleFaceTracking() }
            )

            SimpleToggleRow(
                title = "Framing Grid",
                subtitle = "Show subtle rule-of-thirds lines",
                checked = state.showGrid,
                onCheckedChange = { onToggleGrid() }
            )

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Grade Strength",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${(state.gradeIntensity * 100).roundToInt()}%",
                        color = AppleYellow,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = state.gradeIntensity,
                    onValueChange = onIntensityChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = AppleYellow,
                        inactiveTrackColor = Color(0x33FFFFFF)
                    )
                )
            }
        }
    }
}

@Composable
fun FormatSelectorSheet(
    state: CameraUiState,
    onSelectResolution: (VideoResolution) -> Unit,
    onSelectFps: (VideoFps) -> Unit,
    onSelectAspectRatio: (CaptureAspectRatio) -> Unit,
    onToggleHighRes: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.formatMenuOpen && !state.isRecording,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(GlassSheetBg)
                .border(0.6.dp, GlassBorder, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Aspect Ratio",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CaptureAspectRatio.entries) { ratio ->
                    FormatChip(
                        label = ratio.label,
                        selected = state.aspectRatio == ratio,
                        onClick = { onSelectAspectRatio(ratio) }
                    )
                }
            }

            Text(
                text = "Video Resolution",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.deviceProfile.supportedVideoResolutions.forEach { res ->
                    FormatChip(
                        label = res.label,
                        selected = state.videoResolution == res,
                        onClick = { onSelectResolution(res) }
                    )
                }
            }

            Text(
                text = "Video Frame Rate",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.deviceProfile.supportedVideoFps.forEach { fps ->
                    FormatChip(
                        label = fps.label,
                        selected = state.videoFps == fps,
                        onClick = { onSelectFps(fps) }
                    )
                }
            }

            Text(
                text = "Photo Quality",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormatChip(
                    label = "Fast Snap",
                    selected = !state.highResQuality,
                    onClick = { if (state.highResQuality) onToggleHighRes() }
                )
                FormatChip(
                    label = "Max (${state.deviceProfile.maxMegapixels}MP)",
                    selected = state.highResQuality,
                    onClick = { if (!state.highResQuality) onToggleHighRes() }
                )
            }
        }
    }
}

@Composable
private fun FormatChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        color = if (selected) AppleYellow else Color.White.copy(alpha = 0.88f),
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) GlassSelectedFill else Color(0x2EFFFFFF))
            .border(
                width = 0.7.dp,
                color = if (selected) AppleYellow.copy(alpha = 0.75f) else GlassBorder,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp)
    )
}

@Composable
private fun SimpleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCheckedChange),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = { onCheckedChange() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AppleMint,
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedTrackColor = Color(0x38FFFFFF)
            )
        )
    }
}

@Composable
fun SimpleBottomControls(
    state: CameraUiState,
    onZoomSelect: (Float) -> Unit,
    onSelectPhotoMode: (DeviceCameraMode) -> Unit,
    onSelectVideoMode: () -> Unit,
    onSelectAuto: () -> Unit,
    onSelectPreset: (CinemaLutPreset) -> Unit,
    onSelectCubeLut: (CubeLut3D) -> Unit,
    onImportCubeClick: () -> Unit,
    onShutterClick: () -> Unit,
    onSwitchCamera: () -> Unit,
    onOpenViewer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0x45000000), Color(0x88000000))
                )
            )
            .padding(top = 14.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Unified iPhone-style translucent zoom capsule
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(GlassFill)
                .border(0.6.dp, GlassBorder, CircleShape)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.deviceProfile.zoomStops.forEach { z ->
                val clamped = z.coerceIn(state.minZoom, state.maxZoom)
                val selected = abs(state.zoomRatio - clamped) < 0.25f
                val label = when {
                    z < 1f -> "${z}"
                    selected -> "${z.toInt()}×"
                    else -> "${z.toInt()}"
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color(0x3BFFFFFF) else Color.Transparent)
                        .clickable { onZoomSelect(clamped) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) AppleYellow else Color.White.copy(alpha = 0.88f),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Translucent frosted glass Look strip
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            item {
                val isAuto = state.selectedCubeLut == null && state.gradingMode == GradingMode.SMART_AUTO
                LookChip(
                    name = "Auto",
                    dotColor = AppleMint,
                    selected = isAuto,
                    onClick = onSelectAuto
                )
            }
            items(CinemaPresets.ALL) { preset ->
                val isSelected = state.selectedCubeLut == null &&
                    state.gradingMode != GradingMode.SMART_AUTO &&
                    state.selectedPreset.id == preset.id
                LookChip(
                    name = preset.name,
                    dotColor = preset.badgeColor,
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) }
                )
            }
            items(state.importedLuts) { lut ->
                val isSelected = state.selectedCubeLut?.id == lut.id
                LookChip(
                    name = lut.name,
                    dotColor = AppleYellow,
                    selected = isSelected,
                    onClick = { onSelectCubeLut(lut) }
                )
            }
            item {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassFill)
                        .border(0.6.dp, GlassBorder, CircleShape)
                        .clickable(onClick = onImportCubeClick)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Import .cube LUT",
                        tint = AppleYellow,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = ".cube",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Minimalist iPhone-style mode selector row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                val active = !state.isVideoMode && state.activeCameraMode == DeviceCameraMode.PHOTO
                Text(
                    text = "PHOTO",
                    color = if (active) AppleYellow else Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    letterSpacing = 0.8.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clickable(enabled = !state.isRecording) { onSelectPhotoMode(DeviceCameraMode.PHOTO) }
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }
            item {
                val active = state.isVideoMode
                Text(
                    text = "VIDEO",
                    color = if (active) AppleYellow else Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    letterSpacing = 0.8.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clickable(enabled = !state.isRecording) { onSelectVideoMode() }
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }
            items(state.deviceProfile.supportedModes.filter { it != DeviceCameraMode.PHOTO }) { mode ->
                val active = !state.isVideoMode && state.activeCameraMode == mode
                Text(
                    text = mode.label.uppercase(Locale.US),
                    color = if (active) AppleYellow else Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    letterSpacing = 0.8.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clickable(enabled = !state.isRecording) { onSelectPhotoMode(mode) }
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                )
            }
        }

        // Main Shutter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GlassFill)
                    .border(0.8.dp, GlassBorder, CircleShape)
                    .clickable(onClick = onOpenViewer),
                contentAlignment = Alignment.Center
            ) {
                val captured = state.lastCaptured
                if (captured != null) {
                    Image(
                        bitmap = captured.gradedPreviewBitmap.asImageBitmap(),
                        contentDescription = "Last photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Gallery",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Crisp iPhone-style Shutter / Video Record Button
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(3.5.dp, Color.White.copy(alpha = 0.95f), CircleShape)
                    .padding(if (state.isRecording) 21.dp else 5.5.dp)
                    .clip(if (state.isRecording) RoundedCornerShape(7.dp) else CircleShape)
                    .background(
                        when {
                            state.isVideoMode -> AppleRed
                            state.isCapturing -> Color.White.copy(alpha = 0.6f)
                            else -> Color.White
                        }
                    )
                    .clickable(enabled = !state.isCapturing, onClick = onShutterClick),
                contentAlignment = Alignment.Center
            ) {
                if (state.isCapturing) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            IconButton(
                onClick = onSwitchCamera,
                enabled = !state.isRecording && !state.isCapturing,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GlassFill)
                    .border(0.8.dp, GlassBorder, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cameraswitch,
                    contentDescription = "Switch Camera",
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun LookChip(
    name: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) GlassSelectedFill else GlassFill)
            .border(
                width = if (selected) 0.9.dp else 0.6.dp,
                color = if (selected) GlassBorderActive else GlassBorder,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = name,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.82f),
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun CubeLutStoreDialog(
    importedLuts: List<CubeLut3D>,
    downloadingLutId: String?,
    onDownloadLut: (OnlineCubeLut) -> Unit,
    onImportLocalFile: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(GlassSheetBg)
                .border(0.6.dp, GlassBorder, RoundedCornerShape(22.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Open-Source .cube LUTs",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "MIT Film Emulations · Ready to use in-app",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )
                }
                Text(
                    text = "Done",
                    color = AppleYellow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassFill)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OnlineLutCatalog.ITEMS, key = { it.id }) { item ->
                    val itemKey = com.cinegrade.camera.color.LutRepository.normalizeKey(item.name)
                    val isDownloaded = importedLuts.any {
                        it.id == "cube_${item.id}" ||
                            com.cinegrade.camera.color.LutRepository.normalizeKey(it.name) == itemKey
                    }
                    val isDownloading = downloadingLutId == item.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isDownloaded) Color(0x16FFFFFF) else Color(0x26FFFFFF))
                            .border(0.5.dp, GlassBorder, RoundedCornerShape(14.dp))
                            .clickable(enabled = !isDownloaded && downloadingLutId == null) { onDownloadLut(item) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                color = if (isDownloaded) Color.White.copy(alpha = 0.7f) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = item.category,
                                color = Color.White.copy(alpha = 0.58f),
                                fontSize = 11.sp
                            )
                        }
                        if (isDownloading) {
                            CircularProgressIndicator(
                                color = AppleYellow,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                text = if (isDownloaded) "Downloaded" else "Download",
                                color = if (isDownloaded) AppleMint else AppleYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GlassFill)
                                    .border(
                                        0.6.dp,
                                        if (isDownloaded) AppleMint.copy(alpha = 0.6f) else AppleYellow.copy(alpha = 0.6f),
                                        CircleShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(GlassFill)
                    .border(0.6.dp, GlassBorder, CircleShape)
                    .clickable(onClick = onImportLocalFile)
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Import .cube from Device",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
