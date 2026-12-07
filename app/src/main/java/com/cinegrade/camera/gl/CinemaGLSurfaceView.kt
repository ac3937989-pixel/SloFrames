package com.cinegrade.camera.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig as Egl14Config
import android.opengl.EGLContext as Egl14Context
import android.opengl.EGLDisplay as Egl14Display
import android.opengl.EGLExt
import android.opengl.EGLSurface as Egl14Surface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Size
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import com.cinegrade.camera.color.CubeLut3D
import com.cinegrade.camera.color.CubeLutParser
import com.cinegrade.camera.color.ResolvedGradeParams
import com.cinegrade.camera.device.AntiShakeStabilizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

class CinemaGLSurfaceView(
    context: Context,
    private val stabilizer: AntiShakeStabilizer? = null
) : GLSurfaceView(context), Preview.SurfaceProvider {

    private val renderer: CinemaRenderer
    private val glExecutor = Executors.newSingleThreadExecutor()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(RecordableEglConfigChooser())
        preserveEGLContextOnPause = true
        renderer = CinemaRenderer(stabilizer) { requestRender() }
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updateGradeParams(params: ResolvedGradeParams) {
        renderer.gradeParamsRef.set(params)
        requestRender()
    }

    fun startRecordingSurface(surface: Surface, width: Int, height: Int) {
        queueEvent { renderer.attachRecordingSurface(surface, width, height) }
    }

    fun stopRecordingSurface() {
        val latch = CountDownLatch(1)
        queueEvent {
            runCatching { renderer.detachRecordingSurface() }
            latch.countDown()
        }
        latch.await(600, TimeUnit.MILLISECONDS)
    }

    override fun onSurfaceRequested(request: SurfaceRequest) {
        renderer.attachSurfaceRequest(request, glExecutor)
    }

    fun release() {
        val latch = CountDownLatch(1)
        queueEvent {
            runCatching { renderer.release() }
            latch.countDown()
        }
        latch.await(400, TimeUnit.MILLISECONDS)
        glExecutor.shutdown()
    }

    private class RecordableEglConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val attribsRecordable = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, 4,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            if (egl.eglChooseConfig(display, attribsRecordable, configs, 1, numConfig) &&
                numConfig[0] > 0 && configs[0] != null
            ) {
                return configs[0]!!
            }

            val fallback = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_NONE
            )
            if (egl.eglChooseConfig(display, fallback, configs, 1, numConfig) &&
                numConfig[0] > 0 && configs[0] != null
            ) {
                return configs[0]!!
            }

            val rgb565Fallback = intArrayOf(
                EGL10.EGL_RED_SIZE, 5,
                EGL10.EGL_GREEN_SIZE, 6,
                EGL10.EGL_BLUE_SIZE, 5,
                EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_NONE
            )
            egl.eglChooseConfig(display, rgb565Fallback, configs, 1, numConfig)
            return configs[0] ?: throw IllegalStateException("No matching EGLConfig found")
        }
    }

    private class CinemaRenderer(
        private val stabilizer: AntiShakeStabilizer?,
        private val onFrameAvailableCallback: () -> Unit
    ) : Renderer {

        val gradeParamsRef = AtomicReference(ResolvedGradeParams())

        private var programId = 0
        private var oesTextureId = 0
        private var lutTextureId = 0
        private var uploadedLutId: String? = null
        private var uploadedLutSize: Int = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var cameraSurface: Surface? = null

        private var eglDisplay14: Egl14Display = EGL14.EGL_NO_DISPLAY
        private var eglContext14: Egl14Context = EGL14.EGL_NO_CONTEXT
        private var eglConfig14: Egl14Config? = null
        private var recordEglSurface: Egl14Surface = EGL14.EGL_NO_SURFACE
        private var recordWidth = 1080
        private var recordHeight = 1920

        @Volatile
        private var pendingRequest: SurfaceRequest? = null
        private var pendingExecutor = Executors.newSingleThreadExecutor()
        private val surfaceLock = Any()

        @Volatile
        private var frameAvailable = false

        @Volatile
        private var bufferSize = Size(1440, 1080)

        @Volatile
        private var rotationDegrees = 90

        private var viewWidth = 1
        private var viewHeight = 1
        private val stMatrix = FloatArray(16)

        private var aPositionLoc = -1
        private var aTexCoordLoc = -1
        private var uTexMatrixLoc = -1
        private var uAspectScaleLoc = -1
        private var uStabilizeShiftLoc = -1
        private var uStabilizeZoomLoc = -1
        private var uStabilizeCosLoc = -1
        private var uStabilizeSinLoc = -1
        private var sTextureLoc = -1
        private var sLutTextureLoc = -1
        private var uExpGainRgbLoc = -1
        private var uContrastLoc = -1
        private var uShadowsLoc = -1
        private var uHighlightsLoc = -1
        private var uSaturationLoc = -1
        private var uVibranceLoc = -1
        private var uFilmFadeLoc = -1
        private var uSharpnessLoc = -1
        private var uSkyFoliagePopLoc = -1
        private var uShadowTintLoc = -1
        private var uMidTintLoc = -1
        private var uHighlightTintLoc = -1
        private var uMonochromeLoc = -1
        private var uIntensityLoc = -1
        private var uHasLutLoc = -1
        private var uLutSizeLoc = -1
        private var uTexelSizeLoc = -1

        private val vertexBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD_VERTICES.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_VERTICES)
                position(0)
            }

        private val texCoordBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(TEX_COORDS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(TEX_COORDS)
                position(0)
            }

        fun attachSurfaceRequest(request: SurfaceRequest, executor: java.util.concurrent.Executor) {
            bufferSize = request.resolution
            request.setTransformationInfoListener(executor) { info ->
                rotationDegrees = info.rotationDegrees
                onFrameAvailableCallback()
            }
            val provided = synchronized(surfaceLock) {
                val currentSurface = cameraSurface
                val currentTexture = surfaceTexture
                if (currentSurface != null && currentTexture != null && currentSurface.isValid) {
                    currentTexture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
                    pendingRequest = null
                    currentSurface
                } else {
                    pendingRequest = request
                    pendingExecutor = executor as? java.util.concurrent.ExecutorService ?: pendingExecutor
                    null
                }
            }
            if (provided != null) {
                request.provideSurface(provided, executor) { }
            }
        }

        fun attachRecordingSurface(surface: Surface, width: Int, height: Int) {
            detachRecordingSurface()
            if (!surface.isValid) return
            if (eglDisplay14 == EGL14.EGL_NO_DISPLAY || eglContext14 == EGL14.EGL_NO_CONTEXT) return
            val cfg = eglConfig14 ?: findRecordableEgl14Config(eglDisplay14) ?: return
            eglConfig14 = cfg
            val eglSurf = runCatching {
                EGL14.eglCreateWindowSurface(
                    eglDisplay14,
                    cfg,
                    surface,
                    intArrayOf(EGL14.EGL_NONE),
                    0
                )
            }.getOrNull()
            if (eglSurf != null && eglSurf != EGL14.EGL_NO_SURFACE) {
                recordEglSurface = eglSurf
                recordWidth = width.coerceAtLeast(1)
                recordHeight = height.coerceAtLeast(1)
            }
        }

        fun detachRecordingSurface() {
            val surf = recordEglSurface
            recordEglSurface = EGL14.EGL_NO_SURFACE
            if (surf != EGL14.EGL_NO_SURFACE && eglDisplay14 != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL14.eglDestroySurface(eglDisplay14, surf) }
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.035f, 0.039f, 0.051f, 1f)
            eglDisplay14 = EGL14.eglGetCurrentDisplay()
            eglContext14 = EGL14.eglGetCurrentContext()
            eglConfig14 = findRecordableEgl14Config(eglDisplay14)

            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
            programId = buildProgram(CinemaShaders.VERTEX_SHADER, CinemaShaders.FRAGMENT_SHADER)
            oesTextureId = createOesTexture()
            lutTextureId = createLut2DTexture()
            uploadedLutId = null

            aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
            aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
            uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
            uAspectScaleLoc = GLES20.glGetUniformLocation(programId, "uAspectScale")
            uStabilizeShiftLoc = GLES20.glGetUniformLocation(programId, "uStabilizeShift")
            uStabilizeZoomLoc = GLES20.glGetUniformLocation(programId, "uStabilizeZoom")
            uStabilizeCosLoc = GLES20.glGetUniformLocation(programId, "uStabilizeCos")
            uStabilizeSinLoc = GLES20.glGetUniformLocation(programId, "uStabilizeSin")
            sTextureLoc = GLES20.glGetUniformLocation(programId, "sTexture")
            sLutTextureLoc = GLES20.glGetUniformLocation(programId, "sLutTexture")
            uExpGainRgbLoc = GLES20.glGetUniformLocation(programId, "uExpGainRgb")
            uContrastLoc = GLES20.glGetUniformLocation(programId, "uContrast")
            uShadowsLoc = GLES20.glGetUniformLocation(programId, "uShadows")
            uHighlightsLoc = GLES20.glGetUniformLocation(programId, "uHighlights")
            uSaturationLoc = GLES20.glGetUniformLocation(programId, "uSaturation")
            uVibranceLoc = GLES20.glGetUniformLocation(programId, "uVibrance")
            uFilmFadeLoc = GLES20.glGetUniformLocation(programId, "uFilmFade")
            uSharpnessLoc = GLES20.glGetUniformLocation(programId, "uSharpness")
            uSkyFoliagePopLoc = GLES20.glGetUniformLocation(programId, "uSkyFoliagePop")
            uShadowTintLoc = GLES20.glGetUniformLocation(programId, "uShadowTint")
            uMidTintLoc = GLES20.glGetUniformLocation(programId, "uMidTint")
            uHighlightTintLoc = GLES20.glGetUniformLocation(programId, "uHighlightTint")
            uMonochromeLoc = GLES20.glGetUniformLocation(programId, "uMonochrome")
            uIntensityLoc = GLES20.glGetUniformLocation(programId, "uIntensity")
            uHasLutLoc = GLES20.glGetUniformLocation(programId, "uHasLut")
            uLutSizeLoc = GLES20.glGetUniformLocation(programId, "uLutSize")
            uTexelSizeLoc = GLES20.glGetUniformLocation(programId, "uTexelSize")

            val reqToFulfill: SurfaceRequest?
            val surfaceToProvide: Surface
            synchronized(surfaceLock) {
                val existingSt = surfaceTexture
                val existingSurface = cameraSurface
                if (existingSt != null && existingSurface != null && existingSurface.isValid) {
                    surfaceToProvide = existingSurface
                } else {
                    val st = SurfaceTexture(oesTextureId).apply {
                        setDefaultBufferSize(bufferSize.width, bufferSize.height)
                        setOnFrameAvailableListener {
                            frameAvailable = true
                            onFrameAvailableCallback()
                        }
                    }
                    val surface = Surface(st)
                    surfaceTexture = st
                    cameraSurface = surface
                    surfaceToProvide = surface
                }
                reqToFulfill = pendingRequest
                pendingRequest = null
            }

            reqToFulfill?.let { req ->
                surfaceTexture?.setDefaultBufferSize(req.resolution.width, req.resolution.height)
                req.provideSurface(surfaceToProvide, pendingExecutor) { }
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
        }

        override fun onDrawFrame(gl: GL10?) {
            val st = surfaceTexture ?: return
            var newFrame = false
            if (frameAvailable) {
                try {
                    st.updateTexImage()
                    st.getTransformMatrix(stMatrix)
                    newFrame = true
                } catch (_: RuntimeException) {
                    return
                }
                frameAvailable = false
            } else {
                runCatching { st.getTransformMatrix(stMatrix) }
            }

            // 1. Render to on-screen viewfinder
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
            renderPass(viewWidth, viewHeight)

            // 2. If recording video, also render the same stabilized + color-graded frame to MediaRecorder surface
            val recSurf = recordEglSurface
            if (newFrame && recSurf != EGL14.EGL_NO_SURFACE) {
                val drawSurf = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
                val readSurf = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
                try {
                    if (EGL14.eglMakeCurrent(eglDisplay14, recSurf, recSurf, eglContext14)) {
                        GLES20.glViewport(0, 0, recordWidth, recordHeight)
                        renderPass(recordWidth, recordHeight)
                        EGLExt.eglPresentationTimeANDROID(eglDisplay14, recSurf, System.nanoTime())
                        if (!EGL14.eglSwapBuffers(eglDisplay14, recSurf)) {
                            detachRecordingSurface()
                        }
                    }
                } catch (_: Throwable) {
                    detachRecordingSurface()
                } finally {
                    if (drawSurf != EGL14.EGL_NO_SURFACE) {
                        val safeRead = if (readSurf != EGL14.EGL_NO_SURFACE) readSurf else drawSurf
                        EGL14.eglMakeCurrent(eglDisplay14, drawSurf, safeRead, eglContext14)
                    }
                    GLES20.glViewport(0, 0, viewWidth, viewHeight)
                }
            }
        }

        private fun renderPass(targetW: Int, targetH: Int) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            if (programId == 0) return
            GLES20.glUseProgram(programId)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glUniform1i(sTextureLoc, 0)

            val p = gradeParamsRef.get()
            val cubeLut = p.cubeLut
            if (cubeLut != null && uploadedLutId != cubeLut.id) {
                uploadCubeLutTexture(cubeLut)
            }

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
            GLES20.glUniform1i(sLutTextureLoc, 1)

            val isRotated = (rotationDegrees % 180) != 0
            val imgW = if (isRotated) bufferSize.height else bufferSize.width
            val imgH = if (isRotated) bufferSize.width else bufferSize.height
            val imgAspect = imgW.toFloat() / imgH.coerceAtLeast(1).toFloat()
            val viewAspect = targetW.toFloat() / targetH.coerceAtLeast(1).toFloat()

            val scaleX: Float
            val scaleY: Float
            if (imgAspect > viewAspect) {
                scaleX = imgAspect / viewAspect
                scaleY = 1f
            } else {
                scaleX = 1f
                scaleY = viewAspect / imgAspect
            }

            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, stMatrix, 0)
            GLES20.glUniform2f(uAspectScaleLoc, scaleX, scaleY)

            val stab = stabilizer?.getCurrentOffset()
            if (stab != null) {
                GLES20.glUniform2f(uStabilizeShiftLoc, stab.shiftX, stab.shiftY)
                GLES20.glUniform1f(uStabilizeZoomLoc, stab.zoomScale)
                GLES20.glUniform1f(uStabilizeCosLoc, cos(stab.rollRad))
                GLES20.glUniform1f(uStabilizeSinLoc, sin(stab.rollRad))
            } else {
                GLES20.glUniform2f(uStabilizeShiftLoc, 0f, 0f)
                GLES20.glUniform1f(uStabilizeZoomLoc, 1f)
                GLES20.glUniform1f(uStabilizeCosLoc, 1f)
                GLES20.glUniform1f(uStabilizeSinLoc, 0f)
            }

            GLES20.glUniform3f(
                uExpGainRgbLoc,
                p.exposureGain * p.rGain,
                p.exposureGain * p.gGain,
                p.exposureGain * p.bGain
            )
            GLES20.glUniform1f(uContrastLoc, p.contrast)
            GLES20.glUniform1f(uShadowsLoc, p.shadows)
            GLES20.glUniform1f(uHighlightsLoc, p.highlights)
            GLES20.glUniform1f(uSaturationLoc, p.saturation)
            GLES20.glUniform1f(uVibranceLoc, p.vibrance)
            GLES20.glUniform1f(uFilmFadeLoc, p.filmFade)
            GLES20.glUniform1f(uSharpnessLoc, p.sharpness)
            GLES20.glUniform1f(uSkyFoliagePopLoc, p.skyFoliagePop)
            GLES20.glUniform3f(uShadowTintLoc, p.shadowTint.r, p.shadowTint.g, p.shadowTint.b)
            GLES20.glUniform3f(uMidTintLoc, p.midTint.r, p.midTint.g, p.midTint.b)
            GLES20.glUniform3f(uHighlightTintLoc, p.highlightTint.r, p.highlightTint.g, p.highlightTint.b)
            GLES20.glUniform1f(uMonochromeLoc, if (p.monochrome) 1f else 0f)
            GLES20.glUniform1f(uIntensityLoc, p.intensity)
            GLES20.glUniform1f(uHasLutLoc, if (cubeLut != null && uploadedLutSize > 1) 1f else 0f)
            GLES20.glUniform1f(uLutSizeLoc, uploadedLutSize.coerceAtLeast(2).toFloat())

            GLES20.glUniform2f(
                uTexelSizeLoc,
                1f / bufferSize.width.coerceAtLeast(1),
                1f / bufferSize.height.coerceAtLeast(1)
            )

            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

            texCoordBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(aPositionLoc)
            GLES20.glDisableVertexAttribArray(aTexCoordLoc)
        }

        private fun findRecordableEgl14Config(display: Egl14Display): Egl14Config? {
            if (display == EGL14.EGL_NO_DISPLAY) return null
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<Egl14Config>(1)
            val num = IntArray(1)
            if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
                return configs[0]
            }
            val fallback = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            EGL14.eglChooseConfig(display, fallback, 0, configs, 0, 1, num, 0)
            return configs[0]
        }

        private fun uploadCubeLutTexture(lut: CubeLut3D) {
            val bytes = CubeLutParser.toRgba2DTileBytes(lut)
            val buf = ByteBuffer.allocateDirect(bytes.size).apply {
                put(bytes)
                position(0)
            }
            val n = lut.size
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                n * n,
                n,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                buf
            )
            uploadedLutId = lut.id
            uploadedLutSize = n
        }

        fun release() {
            detachRecordingSurface()
            synchronized(surfaceLock) {
                pendingRequest = null
                cameraSurface?.release()
                cameraSurface = null
                surfaceTexture?.release()
                surfaceTexture = null
            }
            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
        }

        private fun createOesTexture(): Int {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            val id = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id
        }

        private fun createLut2DTexture(): Int {
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            val id = textures[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id
        }

        private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
            if (vs == 0 || fs == 0) {
                if (vs != 0) GLES20.glDeleteShader(vs)
                if (fs != 0) GLES20.glDeleteShader(fs)
                return 0
            }
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (linkStatus[0] == 0) {
                GLES20.glDeleteProgram(prog)
                return 0
            }
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        companion object {
            private val QUAD_VERTICES = floatArrayOf(
                -1f, -1f,
                1f, -1f,
                -1f, 1f,
                1f, 1f
            )

            private val TEX_COORDS = floatArrayOf(
                0f, 0f,
                1f, 0f,
                0f, 1f,
                1f, 1f
            )
        }
    }
}
