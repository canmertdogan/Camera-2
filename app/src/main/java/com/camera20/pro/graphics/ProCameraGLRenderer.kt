package com.camera20.pro.graphics

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.ProSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin 64-bin RGB + Luma histogram analyzer operating on RGBA_8888 pixel bytes.
 * Kept independent of Android GL classes so it can be unit-tested directly on the JVM.
 */
internal object HistogramCalculator {

    private const val BINS = 64

    fun computeFromRgbaBytes(rgbaBytes: ByteArray, pixelCount: Int): HistogramData {
        if (pixelCount <= 0 || rgbaBytes.size < pixelCount * 4) {
            return HistogramData()
        }
        val redCounts = IntArray(BINS)
        val greenCounts = IntArray(BINS)
        val blueCounts = IntArray(BINS)
        val lumaCounts = IntArray(BINS)

        var highlightClipped = 0
        var shadowClipped = 0

        var offset = 0
        for (i in 0 until pixelCount) {
            val r = rgbaBytes[offset].toInt() and 0xFF
            val g = rgbaBytes[offset + 1].toInt() and 0xFF
            val b = rgbaBytes[offset + 2].toInt() and 0xFF
            offset += 4

            val luma = ((2126 * r + 7152 * g + 722 * b) / 10_000).coerceIn(0, 255)

            redCounts[r ushr 2]++
            greenCounts[g ushr 2]++
            blueCounts[b ushr 2]++
            lumaCounts[luma ushr 2]++

            if (luma >= 248) highlightClipped++
            if (luma <= 6) shadowClipped++
        }

        var maxRgb = 1
        var maxLuma = 1
        for (bin in 0 until BINS) {
            maxRgb = max(maxRgb, max(redCounts[bin], max(greenCounts[bin], blueCounts[bin])))
            maxLuma = max(maxLuma, lumaCounts[bin])
        }

        val redNorm = FloatArray(BINS)
        val greenNorm = FloatArray(BINS)
        val blueNorm = FloatArray(BINS)
        val lumaNorm = FloatArray(BINS)

        val invMaxRgb = 1f / maxRgb.toFloat()
        val invMaxLuma = 1f / maxLuma.toFloat()
        for (bin in 0 until BINS) {
            redNorm[bin] = redCounts[bin] * invMaxRgb
            greenNorm[bin] = greenCounts[bin] * invMaxRgb
            blueNorm[bin] = blueCounts[bin] * invMaxRgb
            lumaNorm[bin] = lumaCounts[bin] * invMaxLuma
        }

        return HistogramData(
            red = redNorm,
            green = greenNorm,
            blue = blueNorm,
            luma = lumaNorm,
            clippingHighlightRatio = highlightClipped.toFloat() / pixelCount.toFloat(),
            clippingShadowRatio = shadowClipped.toFloat() / pixelCount.toFloat()
        )
    }
}

private data class PreviewGeometry(
    val bufferWidth: Int = 1440,
    val bufferHeight: Int = 1080,
    val sensorOrientation: Int = 90,
    val isFrontFacing: Boolean = false
)

/**
 * OpenGL ES 3.0 viewfinder renderer driving real-time computational enhancement, 14 film/cinema
 * grading presets, Pro HUD overlays (split compare, focus peaking, zebras, IRE false color), and
 * 64-bin live histogram readback from a downsampled 64x48 FBO.
 */
class ProCameraGLRenderer(
    private val onHistogramUpdated: (HistogramData) -> Unit
) : GLSurfaceView.Renderer {

    private val _previewSurfaceTexture = MutableStateFlow<SurfaceTexture?>(null)
    val previewSurfaceTexture: StateFlow<SurfaceTexture?> = _previewSurfaceTexture.asStateFlow()

    internal var onFrameAvailable: (() -> Unit)? = null

    @Volatile
    private var visualState: ShaderVisualState = ShaderVisualState()

    @Volatile
    private var previewGeometry: PreviewGeometry = PreviewGeometry()

    private val frameAvailable = AtomicBoolean(false)
    private var hasReceivedFrame = false

    private var shaderProgram: GlShaderProgram? = null
    private var oesTextureId: Int = 0
    private var surfaceTexture: SurfaceTexture? = null

    private var histFboId: Int = 0
    private var histTextureId: Int = 0
    private val histDirectBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(HIST_WIDTH * HIST_HEIGHT * 4)
        .order(ByteOrder.nativeOrder())
    private val histByteArray = ByteArray(HIST_WIDTH * HIST_HEIGHT * 4)

    private var viewWidth: Int = 1
    private var viewHeight: Int = 1
    private var frameCounter: Int = 0
    private var startTimeNs: Long = System.nanoTime()

    private val stMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val cropMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val finalTexMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val videoTexMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    @Volatile
    private var pendingLut: CubeLutData? = null
    private val lutDirty = AtomicBoolean(false)

    private val videoLock = Any()
    private var pendingVideoSurface: Surface? = null
    private var pendingVideoWidth: Int = 0
    private var pendingVideoHeight: Int = 0
    private var videoSurfaceDirty: Boolean = false

    private var videoEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var videoEglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var activeVideoWidth: Int = 0
    private var activeVideoHeight: Int = 0

    fun setCustomLut(lut: CubeLutData?) {
        pendingLut = lut
        lutDirty.set(true)
    }

    fun attachVideoRecordingSurface(surface: Surface?, width: Int, height: Int) {
        synchronized(videoLock) {
            pendingVideoSurface = surface
            pendingVideoWidth = width.coerceAtLeast(0)
            pendingVideoHeight = height.coerceAtLeast(0)
            videoSurfaceDirty = true
        }
    }

    fun setPreviewBufferSize(
        width: Int,
        height: Int,
        sensorOrientation: Int,
        isFrontFacing: Boolean
    ) {
        if (width <= 0 || height <= 0) return
        previewGeometry = PreviewGeometry(
            bufferWidth = width,
            bufferHeight = height,
            sensorOrientation = sensorOrientation,
            isFrontFacing = isFrontFacing
        )
        surfaceTexture?.setDefaultBufferSize(width, height)
    }

    fun updateVisualParams(
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        settings: ProSettings,
        splitComparePosition: Float
    ) {
        val portraitStrength = if (settings.captureMode == CaptureMode.PORTRAIT) {
            settings.portraitBokehStrength
        } else {
            0f
        }
        visualState = ShaderVisualState(
            preset = preset,
            adjustments = adjustments,
            magicEnhanceEnabled = settings.magicEnhanceEnabled,
            logProfileOverride = if (settings.logProfileEnabled) 1f else 0f,
            portraitBokehStrength = portraitStrength,
            splitPosition = splitComparePosition.coerceIn(0f, 1f),
            peakingEnabled = settings.focusPeakingEnabled,
            peakingColor = settings.focusPeakingColor,
            zebraEnabled = settings.zebraEnabled,
            falseColorEnabled = settings.falseColorEnabled
        )
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        startTimeNs = System.nanoTime()
        frameCounter = 0
        hasReceivedFrame = false

        destroyVideoEglSurface()
        shaderProgram?.release()
        shaderProgram = GlShaderProgram(GlslShaders.PREVIEW_OES_FRAGMENT_SHADER)
        if (pendingLut != null) {
            lutDirty.set(true)
        }
        synchronized(videoLock) {
            if (pendingVideoSurface != null) {
                videoSurfaceDirty = true
            }
        }

        createOesTextureAndSurface()
        createHistogramFbo()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = max(width, 1)
        viewHeight = max(height, 1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        val program = shaderProgram ?: return

        if (lutDirty.compareAndSet(true, false)) {
            program.uploadLut(pendingLut)
        }
        syncVideoRecordingSurface()

        if (frameAvailable.compareAndSet(true, false)) {
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            hasReceivedFrame = true
        }

        if (!hasReceivedFrame) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val geom = previewGeometry
        computeAspectCenterCropMatrix(geom, viewWidth, viewHeight, finalTexMatrix)

        val texelW = 1f / geom.bufferWidth.coerceAtLeast(1).toFloat()
        val texelH = 1f / geom.bufferHeight.coerceAtLeast(1).toFloat()
        val timeSeconds = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).toFloat()
        val state = visualState

        frameCounter++
        if (frameCounter % HISTOGRAM_INTERVAL_FRAMES == 0 && histFboId != 0) {
            renderAndReadHistogram(program, texelW, texelH, state, timeSeconds)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        program.draw(
            textureTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            textureId = oesTextureId,
            texMatrix = finalTexMatrix,
            texelWidth = texelW,
            texelHeight = texelH,
            state = state,
            timeSeconds = timeSeconds,
            includeHudOverlays = true
        )

        if (videoEglSurface != EGL14.EGL_NO_SURFACE && activeVideoWidth > 0 && activeVideoHeight > 0) {
            renderFrameToVideoSurface(program, geom, texelW, texelH, state, timeSeconds)
        }
    }

    fun release() {
        destroyVideoEglSurface()
        surfaceTexture?.setOnFrameAvailableListener(null)
        surfaceTexture?.release()
        surfaceTexture = null
        _previewSurfaceTexture.value = null

        shaderProgram?.release()
        shaderProgram = null

        if (oesTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
            oesTextureId = 0
        }
        if (histTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(histTextureId), 0)
            histTextureId = 0
        }
        if (histFboId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(histFboId), 0)
            histFboId = 0
        }
    }

    private fun createOesTextureAndSurface() {
        if (oesTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
        }
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        oesTextureId = textures[0]

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MAG_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_S,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_T,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        surfaceTexture?.release()
        val geom = previewGeometry
        val st = SurfaceTexture(oesTextureId).apply {
            setDefaultBufferSize(geom.bufferWidth, geom.bufferHeight)
            setOnFrameAvailableListener {
                frameAvailable.set(true)
                onFrameAvailable?.invoke()
            }
        }
        surfaceTexture = st
        _previewSurfaceTexture.value = st
    }

    private fun createHistogramFbo() {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        histFboId = fbos[0]
        histTextureId = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, histTextureId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            HIST_WIDTH,
            HIST_HEIGHT,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, histFboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            histTextureId,
            0
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun renderAndReadHistogram(
        program: GlShaderProgram,
        texelW: Float,
        texelH: Float,
        state: ShaderVisualState,
        timeSeconds: Float
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, histFboId)
        GLES30.glViewport(0, 0, HIST_WIDTH, HIST_HEIGHT)

        program.draw(
            textureTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            textureId = oesTextureId,
            texMatrix = finalTexMatrix,
            texelWidth = texelW,
            texelHeight = texelH,
            state = state,
            timeSeconds = timeSeconds,
            includeHudOverlays = false
        )

        histDirectBuffer.position(0)
        GLES30.glReadPixels(
            0,
            0,
            HIST_WIDTH,
            HIST_HEIGHT,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            histDirectBuffer
        )
        histDirectBuffer.position(0)
        histDirectBuffer.get(histByteArray, 0, histByteArray.size)

        val histogram = HistogramCalculator.computeFromRgbaBytes(
            rgbaBytes = histByteArray,
            pixelCount = HIST_WIDTH * HIST_HEIGHT
        )
        onHistogramUpdated(histogram)
    }

    private fun syncVideoRecordingSurface() {
        val surface: Surface?
        val w: Int
        val h: Int
        synchronized(videoLock) {
            if (!videoSurfaceDirty) return
            videoSurfaceDirty = false
            surface = pendingVideoSurface
            w = pendingVideoWidth
            h = pendingVideoHeight
        }

        destroyVideoEglSurface()

        if (surface == null || !surface.isValid || w <= 0 || h <= 0) {
            return
        }

        val display = EGL14.eglGetCurrentDisplay()
        val context = EGL14.eglGetCurrentContext()
        if (display == EGL14.EGL_NO_DISPLAY || context == EGL14.EGL_NO_CONTEXT) {
            return
        }

        val config = resolveRecordableEglConfig(display, context) ?: return
        val windowAttribs = intArrayOf(EGL14.EGL_NONE)
        val eglSurface = runCatching {
            EGL14.eglCreateWindowSurface(display, config, surface, windowAttribs, 0)
        }.getOrDefault(EGL14.EGL_NO_SURFACE)

        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            videoEglDisplay = display
            videoEglSurface = eglSurface
            activeVideoWidth = w
            activeVideoHeight = h
        }
    }

    private fun resolveRecordableEglConfig(
        display: EGLDisplay,
        context: android.opengl.EGLContext
    ): android.opengl.EGLConfig? {
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numConfigs = IntArray(1)

        val recordableAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        if (EGL14.eglChooseConfig(display, recordableAttribs, 0, configs, 0, 1, numConfigs, 0) &&
            numConfigs[0] > 0 && configs[0] != null
        ) {
            return configs[0]
        }

        val configIdArr = IntArray(1)
        if (EGL14.eglQueryContext(display, context, EGL14.EGL_CONFIG_ID, configIdArr, 0)) {
            val idAttribs = intArrayOf(
                EGL14.EGL_CONFIG_ID, configIdArr[0],
                EGL14.EGL_NONE
            )
            if (EGL14.eglChooseConfig(display, idAttribs, 0, configs, 0, 1, numConfigs, 0) &&
                numConfigs[0] > 0 && configs[0] != null
            ) {
                return configs[0]
            }
        }
        return null
    }

    private fun renderFrameToVideoSurface(
        program: GlShaderProgram,
        geom: PreviewGeometry,
        texelW: Float,
        texelH: Float,
        state: ShaderVisualState,
        timeSeconds: Float
    ) {
        val display = EGL14.eglGetCurrentDisplay()
        val context = EGL14.eglGetCurrentContext()
        val screenDrawSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val screenReadSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        if (display == EGL14.EGL_NO_DISPLAY || context == EGL14.EGL_NO_CONTEXT) return

        computeAspectCenterCropMatrix(geom, activeVideoWidth, activeVideoHeight, videoTexMatrix)

        try {
            if (!EGL14.eglMakeCurrent(display, videoEglSurface, videoEglSurface, context)) {
                return
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, activeVideoWidth, activeVideoHeight)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            program.draw(
                textureTarget = GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                textureId = oesTextureId,
                texMatrix = videoTexMatrix,
                texelWidth = texelW,
                texelHeight = texelH,
                state = state,
                timeSeconds = timeSeconds,
                includeHudOverlays = false
            )

            EGLExt.eglPresentationTimeANDROID(display, videoEglSurface, System.nanoTime())
            EGL14.eglSwapBuffers(display, videoEglSurface)
        } finally {
            EGL14.eglMakeCurrent(display, screenDrawSurface, screenReadSurface, context)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
        }
    }

    private fun destroyVideoEglSurface() {
        if (videoEglSurface != EGL14.EGL_NO_SURFACE) {
            val display = if (videoEglDisplay != EGL14.EGL_NO_DISPLAY) {
                videoEglDisplay
            } else {
                EGL14.eglGetCurrentDisplay()
            }
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglDestroySurface(display, videoEglSurface)
            }
            videoEglSurface = EGL14.EGL_NO_SURFACE
        }
        videoEglDisplay = EGL14.EGL_NO_DISPLAY
        activeVideoWidth = 0
        activeVideoHeight = 0
    }

    private fun computeAspectCenterCropMatrix(
        geom: PreviewGeometry,
        targetW: Int,
        targetH: Int,
        outMatrix: FloatArray
    ) {
        val safeW = targetW.coerceAtLeast(1)
        val safeH = targetH.coerceAtLeast(1)
        val viewAspect = safeW.toFloat() / safeH.toFloat()
        val isPortraitView = safeH >= safeW
        val uprightW: Float
        val uprightH: Float
        if (isPortraitView) {
            uprightW = min(geom.bufferWidth, geom.bufferHeight).toFloat()
            uprightH = max(geom.bufferWidth, geom.bufferHeight).toFloat()
        } else {
            uprightW = max(geom.bufferWidth, geom.bufferHeight).toFloat()
            uprightH = min(geom.bufferWidth, geom.bufferHeight).toFloat()
        }
        val bufferAspect = uprightW / uprightH.coerceAtLeast(1f)

        var scaleX = 1f
        var scaleY = 1f
        if (viewAspect > bufferAspect) {
            // Target is wider than camera buffer: crop top/bottom
            scaleY = (bufferAspect / viewAspect).coerceIn(0.1f, 1f)
        } else if (viewAspect < bufferAspect) {
            // Target is taller/narrower than camera buffer: crop left/right
            scaleX = (viewAspect / bufferAspect).coerceIn(0.1f, 1f)
        }

        Matrix.setIdentityM(cropMatrix, 0)
        Matrix.translateM(cropMatrix, 0, 0.5f, 0.5f, 0f)
        Matrix.scaleM(cropMatrix, 0, scaleX, scaleY, 1f)
        Matrix.translateM(cropMatrix, 0, -0.5f, -0.5f, 0f)

        Matrix.multiplyMM(outMatrix, 0, stMatrix, 0, cropMatrix, 0)
    }

    companion object {
        private const val HIST_WIDTH = 64
        private const val HIST_HEIGHT = 48
        private const val HISTOGRAM_INTERVAL_FRAMES = 4
        private const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
