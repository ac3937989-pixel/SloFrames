package com.cinegrade.camera.device

import android.graphics.Rect
import android.media.Image
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs

/**
 * Normalized (0..1) face rectangle already adjusted for rotation & front-camera mirroring,
 * plus source image aspect ratio for exact FILL_CENTER viewfinder mapping.
 */
data class TrackedFaceBox(
    val trackingId: Int?,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val imageAspect: Float,
    val isPrimary: Boolean
) {
    val centerXNorm: Float get() = (leftNorm + rightNorm) * 0.5f
    val centerYNorm: Float get() = (topNorm + bottomNorm) * 0.5f
}

class FaceTrackerHelper {

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.15f)
            .enableTracking()
            .build()
    )

    // Require 2 consecutive frames to confirm a face and eliminate 1-frame pattern false positives
    private var previousCandidates: List<TrackedFaceBox> = emptyList()

    fun processImage(
        mediaImage: Image,
        rotationDegrees: Int,
        isFrontCamera: Boolean,
        onFacesDetected: (List<TrackedFaceBox>) -> Unit,
        onComplete: () -> Unit
    ) {
        val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)
        val rotated = (rotationDegrees % 180) != 0
        val imgW = (if (rotated) mediaImage.height else mediaImage.width).coerceAtLeast(1).toFloat()
        val imgH = (if (rotated) mediaImage.width else mediaImage.height).coerceAtLeast(1).toFloat()
        val imgAspect = imgW / imgH

        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                if (faces.isEmpty()) {
                    previousCandidates = emptyList()
                    onFacesDetected(emptyList())
                    return@addOnSuccessListener
                }

                // Filter out tiny/edge noise boxes and pick largest as primary
                val candidates = faces.mapNotNull { face ->
                    val b = face.boundingBox
                    val areaNorm = (b.width().toFloat() * b.height().toFloat()) / (imgW * imgH)
                    if (areaNorm < 0.015f) return@mapNotNull null
                    mapRectToNormalized(
                        rect = b,
                        imgW = imgW,
                        imgH = imgH,
                        imgAspect = imgAspect,
                        mirrorX = isFrontCamera,
                        trackingId = face.trackingId,
                        isPrimary = false
                    )
                }

                val confirmed = filterConfirmedFaces(previousCandidates, candidates)
                previousCandidates = candidates
                onFacesDetected(confirmed)
            }
            .addOnFailureListener {
                previousCandidates = emptyList()
                onFacesDetected(emptyList())
            }
            .addOnCompleteListener {
                onComplete()
            }
    }

    fun close() {
        runCatching { detector.close() }
    }

    companion object {
        fun filterConfirmedFaces(
            prev: List<TrackedFaceBox>,
            current: List<TrackedFaceBox>
        ): List<TrackedFaceBox> {
            if (prev.isEmpty() || current.isEmpty()) return emptyList()
            val matched = current.filter { cur ->
                prev.any { old ->
                    (cur.trackingId != null && cur.trackingId == old.trackingId) ||
                        (abs(cur.centerXNorm - old.centerXNorm) < 0.14f &&
                            abs(cur.centerYNorm - old.centerYNorm) < 0.14f)
                }
            }
            if (matched.isEmpty()) return emptyList()
            val primaryIdx = matched.indices.maxByOrNull { i ->
                val f = matched[i]
                (f.rightNorm - f.leftNorm) * (f.bottomNorm - f.topNorm)
            } ?: 0
            return matched.mapIndexed { i, f -> f.copy(isPrimary = i == primaryIdx) }
        }

        fun mapRectToNormalized(
            rect: Rect,
            imgW: Float,
            imgH: Float,
            imgAspect: Float,
            mirrorX: Boolean,
            trackingId: Int?,
            isPrimary: Boolean
        ): TrackedFaceBox {
            val rawLeft = (rect.left / imgW).coerceIn(0f, 1f)
            val rawRight = (rect.right / imgW).coerceIn(0f, 1f)
            val top = (rect.top / imgH).coerceIn(0f, 1f)
            val bottom = (rect.bottom / imgH).coerceIn(0f, 1f)

            val left = if (mirrorX) (1f - rawRight).coerceIn(0f, 1f) else rawLeft
            val right = if (mirrorX) (1f - rawLeft).coerceIn(0f, 1f) else rawRight

            return TrackedFaceBox(
                trackingId = trackingId,
                leftNorm = left,
                topNorm = top,
                rightNorm = right,
                bottomNorm = bottom,
                imageAspect = imgAspect,
                isPrimary = isPrimary
            )
        }

        fun mapNormToScreen(
            nx: Float,
            ny: Float,
            imageAspect: Float,
            viewW: Float,
            viewH: Float
        ): Pair<Float, Float> {
            val viewAspect = viewW / viewH.coerceAtLeast(1f)
            val displayedW: Float
            val displayedH: Float
            if (imageAspect > viewAspect) {
                displayedH = viewH
                displayedW = viewH * imageAspect
            } else {
                displayedW = viewW
                displayedH = viewW / imageAspect.coerceAtLeast(0.1f)
            }
            val offsetX = (displayedW - viewW) * 0.5f
            val offsetY = (displayedH - viewH) * 0.5f
            return Pair(nx * displayedW - offsetX, ny * displayedH - offsetY)
        }
    }
}
