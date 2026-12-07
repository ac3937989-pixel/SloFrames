package com.cinegrade.camera.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CapturedPhotoResult(
    val gradedUri: Uri?,
    val originalUri: Uri?,
    val gradedPreviewBitmap: Bitmap,
    val originalPreviewBitmap: Bitmap,
    val presetName: String,
    val sceneLabel: String,
    val processingMs: Long,
    val timestampLabel: String
)

object PhotoStorage {

    private const val GALLERY_FOLDER = "CineGrade"

    fun imageProxyToBitmap(
        imageProxy: ImageProxy,
        mirrorHorizontally: Boolean,
        maxLongEdge: Int = 4096
    ): Bitmap {
        val decoded: Bitmap = if (imageProxy.format == android.graphics.ImageFormat.YUV_420_888 ||
            imageProxy.planes.size >= 3
        ) {
            yuvImageProxyToBitmap(imageProxy, maxLongEdge)
        } else {
            val buffer = imageProxy.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            decodeJpegSafely(bytes, maxLongEdge)
        }

        val rotation = imageProxy.imageInfo.rotationDegrees
        val needsScale = maxOf(decoded.width, decoded.height) > maxLongEdge
        if (rotation == 0 && !mirrorHorizontally && !needsScale) {
            return decoded
        }

        val matrix = Matrix().apply {
            if (rotation != 0) postRotate(rotation.toFloat())
            if (mirrorHorizontally) postScale(-1f, 1f)
            if (needsScale) {
                val ratio = maxLongEdge.toFloat() / maxOf(decoded.width, decoded.height)
                postScale(ratio, ratio)
            }
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun decodeJpegSafely(bytes: ByteArray, maxLongEdge: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge)

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: throw IllegalStateException("Failed to decode captured JPEG")
        } catch (_: OutOfMemoryError) {
            val downsampled = BitmapFactory.Options().apply {
                inSampleSize = (sampleSize * 2).coerceAtLeast(2)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, downsampled)
                ?: throw IllegalStateException("Out of memory decoding captured photo")
        }
    }

    private fun computeSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        val longEdge = maxOf(width, height)
        if (longEdge <= maxLongEdge || maxLongEdge <= 0) return 1
        var sample = 1
        while ((longEdge / (sample * 2)) >= maxLongEdge) {
            sample *= 2
        }
        return sample
    }

    private fun yuvImageProxyToBitmap(imageProxy: ImageProxy, maxLongEdge: Int): Bitmap {
        val yuvBytes = yuvToNv21(imageProxy)
        val yuvImage = android.graphics.YuvImage(
            yuvBytes,
            android.graphics.ImageFormat.NV21,
            imageProxy.width,
            imageProxy.height,
            null
        )
        val out = java.io.ByteArrayOutputStream()
        yuvImage.compressToJpeg(android.graphics.Rect(0, 0, imageProxy.width, imageProxy.height), 95, out)
        return decodeJpegSafely(out.toByteArray(), maxLongEdge)
    }

    private fun yuvToNv21(image: ImageProxy): ByteArray {
        val w = image.width
        val h = image.height
        val ySize = w * h
        val nv21 = ByteArray(ySize + ySize / 2)
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        var dst = 0
        for (row in 0 until h) {
            val rowStart = row * yPlane.rowStride
            for (col in 0 until w) {
                val idx = rowStart + col * yPlane.pixelStride
                nv21[dst++] = if (idx < yBuf.limit()) yBuf.get(idx) else 0
            }
        }

        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val chromaH = h / 2
        val chromaW = w / 2
        for (row in 0 until chromaH) {
            val uRow = row * uPlane.rowStride
            val vRow = row * vPlane.rowStride
            for (col in 0 until chromaW) {
                val vIdx = vRow + col * vPlane.pixelStride
                val uIdx = uRow + col * uPlane.pixelStride
                nv21[dst++] = if (vIdx < vBuf.limit()) vBuf.get(vIdx) else 128.toByte()
                nv21[dst++] = if (uIdx < uBuf.limit()) uBuf.get(uIdx) else 128.toByte()
            }
        }
        return nv21
    }

    suspend fun saveBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        suffix: String
    ): Uri? = withContext(Dispatchers.IO) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val displayName = "CINE_${timestamp}_${suffix}.jpg"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$GALLERY_FOLDER"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null

            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                GALLERY_FOLDER
            ).apply { mkdirs() }
            val file = File(dir, displayName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DATA, file.absolutePath)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }
    }

    fun createInspectorThumbnail(source: Bitmap, maxEdge: Int = 1440): Bitmap {
        val w = source.width
        val h = source.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return source.copy(Bitmap.Config.ARGB_8888, false)
        val scale = maxEdge.toFloat() / longest
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}
