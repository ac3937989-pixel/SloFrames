package com.cinegrade.camera.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VideoRecorderHelper(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var tempFile: File? = null
    var inputSurface: Surface? = null
        private set

    fun start(width: Int, height: Int, fps: Int, includeAudio: Boolean): Surface {
        stopAndReleaseInternal()

        val (cappedW, cappedH) = clampEncoderDimensions(width, height, maxLongEdge = 3840)
        val bitrate = when {
            minOf(cappedW, cappedH) >= 2160 -> if (fps >= 60) 45_000_000 else 32_000_000
            minOf(cappedW, cappedH) >= 1080 -> if (fps >= 60) 22_000_000 else 14_000_000
            else -> if (fps >= 60) 12_000_000 else 8_000_000
        }

        val preferHevc = minOf(cappedW, cappedH) >= 2160
        return try {
            startWithEncoder(
                width = cappedW,
                height = cappedH,
                fps = fps,
                bitrate = bitrate,
                useHevc = preferHevc,
                includeAudio = includeAudio
            )
        } catch (_: Throwable) {
            // Fallback 1: switch HEVC <-> H264 at same resolution
            stopAndReleaseInternal()
            runCatching {
                startWithEncoder(
                    width = cappedW,
                    height = cappedH,
                    fps = fps,
                    bitrate = bitrate,
                    useHevc = !preferHevc,
                    includeAudio = includeAudio
                )
            }.recoverCatching {
                // Fallback 2: 1080p 30fps H264
                stopAndReleaseInternal()
                val scale = if (minOf(cappedW, cappedH) > 1080) 1080f / minOf(cappedW, cappedH) else 1f
                val safeW = (((cappedW * scale).toInt() + 4) / 8) * 8
                val safeH = (((cappedH * scale).toInt() + 4) / 8) * 8
                startWithEncoder(
                    width = safeW.coerceAtLeast(320),
                    height = safeH.coerceAtLeast(320),
                    fps = fps.coerceAtMost(30),
                    bitrate = 14_000_000,
                    useHevc = false,
                    includeAudio = includeAudio
                )
            }.getOrElse {
                // Final safe fallback: 720p 30fps H264 (works on every Android encoder)
                stopAndReleaseInternal()
                val (safeW, safeH) = clampEncoderDimensions(cappedW, cappedH, maxLongEdge = 1280)
                startWithEncoder(
                    width = safeW,
                    height = safeH,
                    fps = 30,
                    bitrate = 8_000_000,
                    useHevc = false,
                    includeAudio = includeAudio
                )
            }
        }
    }

    private fun clampEncoderDimensions(width: Int, height: Int, maxLongEdge: Int): Pair<Int, Int> {
        val longEdge = maxOf(width, height).coerceAtLeast(1)
        val scale = if (longEdge > maxLongEdge) maxLongEdge.toFloat() / longEdge else 1f
        val w = ((((width * scale).toInt() + 4) / 8) * 8).coerceAtLeast(320)
        val h = ((((height * scale).toInt() + 4) / 8) * 8).coerceAtLeast(320)
        return Pair(w, h)
    }

    private fun startWithEncoder(
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        useHevc: Boolean,
        includeAudio: Boolean
    ): Surface {
        val outFile = File(context.cacheDir, "cine_rec_${System.currentTimeMillis()}.mp4")
        tempFile = outFile

        @Suppress("DEPRECATION")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }

        if (includeAudio) {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        }
        mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setOutputFile(outFile.absolutePath)
        val encoder = if (useHevc && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            MediaRecorder.VideoEncoder.HEVC
        } else {
            MediaRecorder.VideoEncoder.H264
        }
        mr.setVideoEncoder(encoder)
        mr.setVideoEncodingBitRate(bitrate)
        mr.setVideoFrameRate(fps)
        mr.setVideoSize(width, height)
        if (includeAudio) {
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(128_000)
            mr.setAudioSamplingRate(44_100)
        }
        mr.prepare()
        val surf = mr.surface
        mr.start()

        recorder = mr
        inputSurface = surf
        return surf
    }

    suspend fun stopAndSaveToGallery(): Uri? = withContext(Dispatchers.IO) {
        val file = tempFile
        runCatching { recorder?.stop() }
        stopAndReleaseInternal()

        if (file == null || !file.exists() || file.length() < 1024L) {
            file?.delete()
            return@withContext null
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "CINE_VID_${timestamp}.mp4"
        val resolver = context.contentResolver

        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineGrade")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val inserted = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                resolver.openOutputStream(inserted)?.use { out ->
                    file.inputStream().use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
            }
            inserted
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "CineGrade"
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            file.copyTo(dest, overwrite = true)
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DATA, dest.absolutePath)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            }
            resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        }

        file.delete()
        uri
    }

    private fun stopAndReleaseInternal() {
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        inputSurface = null
    }
}
