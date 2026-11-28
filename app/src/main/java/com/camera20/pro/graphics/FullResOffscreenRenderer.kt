package com.camera20.pro.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.ImageAdjustments
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin CPU fallback tone & color grading processor used automatically when an EGL14
 * OpenGL ES 3.0 offscreen context cannot be created (e.g., headless JVM unit test environments
 * or restricted software drivers).
 */
internal object CpuFallbackProcessor {

    fun processPixels(
        srcPixels: IntArray,
        width: Int,
        height: Int,
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        customLut: CubeLutData? = null
    ): IntArray {
        val out = IntArray(srcPixels.size)
        val presetIdx = preset.shaderPresetIndex.coerceIn(0, 13)
        val intensity = adjustments.filterIntensity.coerceIn(0f, 1f)
        val magic = adjustments.magicEnhance.coerceIn(0f, 1f)
        val shadowLift = adjustments.shadows * 0.26f + magic * 0.08f
        val highRoll = adjustments.highlights * 0.26f - magic * 0.05f
        val contrastFactor = 1f + adjustments.contrast * 0.55f
        val blackPoint = adjustments.blackPoint.coerceIn(-0.4f, 0.4f)
        val logProfile = adjustments.logProfile.coerceIn(0f, 1f)
        val curveActive = abs(adjustments.curveBlack) + abs(adjustments.curveShadow) +
            abs(adjustments.curveMid) + abs(adjustments.curveHighlight) + abs(adjustments.curveWhite) > 0.001f
        val wheelsActive = abs(adjustments.liftR) + abs(adjustments.liftG) + abs(adjustments.liftB) +
            abs(adjustments.gammaR) + abs(adjustments.gammaG) + abs(adjustments.gammaB) +
            abs(adjustments.gainR) + abs(adjustments.gainG) + abs(adjustments.gainB) > 0.001f
        val lutIntensity = adjustments.customLutIntensity.coerceIn(0f, 1f)
        val lutActive = customLut != null && lutIntensity > 0.001f

        val invW = 1f / max(width - 1, 1)
        val invH = 1f / max(height - 1, 1)

        for (y in 0 until height) {
            val ny = y * invH - 0.5f
            val rowOffset = y * width
            for (x in 0 until width) {
                val c = srcPixels[rowOffset + x]
                val a = (c ushr 24) and 0xFF
                var r = ((c ushr 16) and 0xFF) / 255f
                var g = ((c ushr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f

                // Shadow / Highlight tone recovery with shadow chroma protection
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val shMask = (1f - luma).coerceIn(0f, 1f).pow(2.2f)
                val hiMask = luma.coerceIn(0f, 1f).pow(2.0f)
                val newLuma = (luma + shMask * shadowLift + hiMask * highRoll).coerceIn(0f, 1f)
                val deltaL = newLuma - luma
                val lumaRatio = (newLuma / max(luma, 0.04f)).coerceIn(0.35f, 2.05f)
                val chromaMix = if (luma < 0.24f && lumaRatio > 1.1f) 0.45f else 1f
                r = ((r + deltaL) + (r * lumaRatio - (r + deltaL)) * chromaMix).coerceIn(0f, 1f)
                g = ((g + deltaL) + (g * lumaRatio - (g + deltaL)) * chromaMix).coerceIn(0f, 1f)
                b = ((b + deltaL) + (b * lumaRatio - (b + deltaL)) * chromaMix).coerceIn(0f, 1f)

                // Warmth & Tint
                r = (r * (1f + adjustments.warmth * 0.18f + adjustments.tint * 0.07f)).coerceIn(0f, 1f)
                g = (g * (1f + adjustments.warmth * 0.02f - adjustments.tint * 0.14f)).coerceIn(0f, 1f)
                b = (b * (1f - adjustments.warmth * 0.20f + adjustments.tint * 0.07f)).coerceIn(0f, 1f)

                // Contrast & Saturation
                r = ((r - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                g = ((g - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                b = ((b - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)

                val l2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val satScale = (1f + adjustments.saturation + adjustments.vibrance * 0.35f).coerceIn(0f, 2f)
                r = (l2 + (r - l2) * satScale).coerceIn(0f, 1f)
                g = (l2 + (g - l2) * satScale).coerceIn(0f, 1f)
                b = (l2 + (b - l2) * satScale).coerceIn(0f, 1f)

                // Preset grade
                val graded = gradePreset(r, g, b, presetIdx)
                r = r + (graded[0] - r) * intensity
                g = g + (graded[1] - g) * intensity
                b = b + (graded[2] - b) * intensity

                // 5-Band Tone Curve
                if (curveActive) {
                    r = evalToneCurveBand(r, adjustments)
                    g = evalToneCurveBand(g, adjustments)
                    b = evalToneCurveBand(b, adjustments)
                }

                // 3-Way Color Wheels
                if (wheelsActive) {
                    val wl = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    val wLift = (1f - wl).coerceIn(0f, 1f).pow(1.8f)
                    val wGamma = max(0f, 1f - abs(wl * 2f - 1f))
                    val wGain = wl.coerceIn(0f, 1f).pow(1.8f)
                    r = (r + adjustments.liftR * wLift * 0.32f + adjustments.gammaR * wGamma * 0.30f + adjustments.gainR * wGain * 0.32f).coerceIn(0f, 1f)
                    g = (g + adjustments.liftG * wLift * 0.32f + adjustments.gammaG * wGamma * 0.30f + adjustments.gainG * wGain * 0.32f).coerceIn(0f, 1f)
                    b = (b + adjustments.liftB * wLift * 0.32f + adjustments.gammaB * wGamma * 0.30f + adjustments.gainB * wGain * 0.32f).coerceIn(0f, 1f)
                }

                // 3D .cube LUT Grading
                if (lutActive && customLut != null) {
                    val lutRgb = CubeLutParser.sampleLutTrilinear(customLut, r, g, b)
                    r += (lutRgb[0] - r) * lutIntensity
                    g += (lutRgb[1] - g) * lutIntensity
                    b += (lutRgb[2] - b) * lutIntensity
                }

                // Cinema Log Profile compression
                if (logProfile > 0.005f) {
                    val invLog2_16 = 1f / 4f
                    val lr = 0.09f + 0.80f * (ln(1f + r.coerceIn(0f, 1f) * 15f) / ln(2f)) * invLog2_16
                    val lg = 0.09f + 0.80f * (ln(1f + g.coerceIn(0f, 1f) * 15f) / ln(2f)) * invLog2_16
                    val lb = 0.09f + 0.80f * (ln(1f + b.coerceIn(0f, 1f) * 15f) / ln(2f)) * invLog2_16
                    val logLuma = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
                    val flatR = (logLuma + (lr.coerceIn(0f, 1f) - logLuma) * 0.72f)
                    val flatG = (logLuma + (lg.coerceIn(0f, 1f) - logLuma) * 0.72f)
                    val flatB = (logLuma + (lb.coerceIn(0f, 1f) - logLuma) * 0.72f)
                    r = r + (flatR - r) * logProfile
                    g = g + (flatG - g) * logProfile
                    b = b + (flatB - b) * logProfile
                }

                // Black Point / Matte Fade
                if (blackPoint > 0.001f) {
                    val denom = max(1f - blackPoint, 0.5f)
                    r = ((r - blackPoint) / denom).coerceIn(0f, 1f)
                    g = ((g - blackPoint) / denom).coerceIn(0f, 1f)
                    b = ((b - blackPoint) / denom).coerceIn(0f, 1f)
                } else if (blackPoint < -0.001f) {
                    val lift = (-blackPoint).coerceIn(0f, 0.5f)
                    r = (r * (1f - lift) + lift).coerceIn(0f, 1f)
                    g = (g * (1f - lift) + lift).coerceIn(0f, 1f)
                    b = (b * (1f - lift) + lift).coerceIn(0f, 1f)
                }

                // Vignette
                if (adjustments.vignette > 0.005f) {
                    val nx = x * invW - 0.5f
                    val dist = sqrt(nx * nx + ny * ny)
                    val t = ((dist - 0.38f) / (0.92f - 0.38f)).coerceIn(0f, 1f)
                    val vig = t * t * (3f - 2f * t) * adjustments.vignette * 0.68f
                    val mult = (1f - vig).coerceIn(0.15f, 1f)
                    r *= mult
                    g *= mult
                    b *= mult
                }

                val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                out[rowOffset + x] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return out
    }

    private fun gradePreset(r: Float, g: Float, b: Float, idx: Int): FloatArray {
        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val sh = (1f - l).coerceIn(0f, 1f).pow(1.8f)
        val mid = 1f - kotlin.math.abs(l * 2f - 1f)
        val hi = l.coerceIn(0f, 1f).pow(1.8f)
        return when (idx) {
            5 -> {
                val sky = (b - max(r, g)).coerceIn(0f, 1f)
                val m = (0.299f * r + 0.587f * g + 0.114f * b - sky * 0.18f).coerceIn(0f, 1f)
                val bw = m + (m * m * (3f - 2f * m) - m) * 0.62f
                floatArrayOf(bw, bw * 0.995f, bw * 0.985f)
            }
            2 -> floatArrayOf(
                (r + sh * 0.030f).coerceIn(0f, 1f),
                (g + sh * 0.022f).coerceIn(0f, 1f),
                (b * 0.96f + sh * 0.010f).coerceIn(0f, 1f)
            )
            3 -> floatArrayOf(
                (r - sh * 0.045f + hi * 0.075f).coerceIn(0f, 1f),
                (g + sh * 0.024f + hi * 0.024f).coerceIn(0f, 1f),
                (b + sh * 0.068f - hi * 0.055f).coerceIn(0f, 1f)
            )
            7 -> floatArrayOf(
                (r + hi * 0.070f).coerceIn(0f, 1f),
                (g + hi * 0.036f).coerceIn(0f, 1f),
                (b - hi * 0.042f).coerceIn(0f, 1f)
            )
            8 -> floatArrayOf(
                (r * 0.88f + 0.052f).coerceIn(0.04f, 0.94f),
                (g * 0.88f + 0.044f).coerceIn(0.04f, 0.94f),
                (b * 0.88f + 0.038f).coerceIn(0.04f, 0.94f)
            )
            9 -> floatArrayOf(
                (r - sh * 0.042f).coerceIn(0f, 1f),
                (g + sh * 0.014f).coerceIn(0f, 1f),
                (b + sh * 0.072f).coerceIn(0f, 1f)
            )
            10 -> {
                // Gold 200: Kodak sunny golden warmth, lush yellows/greens, gentle shadow rolloff
                val gr = (r + sh * 0.024f + mid * 0.036f + hi * 0.048f) * 1.03f
                val gg = (g + sh * 0.018f + mid * 0.026f + hi * 0.032f) * 1.015f
                val gb = (b + sh * 0.004f - mid * 0.018f - hi * 0.028f) * 0.95f
                floatArrayOf(gr.coerceIn(0f, 1f), gg.coerceIn(0f, 1f), gb.coerceIn(0f, 1f))
            }
            11 -> {
                // Classic Chrome: documentary muted greens, deep rich shadows, restrained saturation
                val baseR = l + (r - l) * 0.82f
                val baseG = l + (g - l) * 0.82f
                val baseB = l + (b - l) * 0.82f
                val greenDom = (baseG - (baseR * 0.5f + baseB * 0.5f)).coerceIn(0f, 1f)
                val gr = ((baseR + greenDom * 0.025f - sh * 0.026f + mid * 0.010f) - 0.5f) * 1.12f + 0.5f
                val gg = ((baseG - greenDom * 0.045f - sh * 0.020f + mid * 0.008f) - 0.5f) * 1.12f + 0.5f
                val gb = ((baseB + greenDom * 0.015f - sh * 0.010f + mid * 0.004f) - 0.5f) * 1.12f + 0.5f
                floatArrayOf(gr.coerceIn(0f, 1f), gg.coerceIn(0f, 1f), gb.coerceIn(0f, 1f))
            }
            12 -> {
                // Hasselblad HN: medium-format natural color science, warm skin tones, gentle highlight rolloff
                val gr = (1.04f * r - 0.02f * g - 0.01f * b).coerceIn(0f, 1f)
                val gg = (-0.01f * r + 1.02f * g - 0.01f * b).coerceIn(0f, 1f)
                val gb = (-0.02f * r + 0.01f * g + 1.02f * b).coerceIn(0f, 1f)
                val skin = (1f - kotlin.math.abs(gr - gg * 1.16f) * 2.8f).coerceIn(0f, 1f) *
                    (((gr - gb) - 0.02f) / 0.18f).coerceIn(0f, 1f)
                floatArrayOf(
                    (gr + skin * 0.022f).coerceIn(0f, 1f),
                    (gg + skin * 0.010f).coerceIn(0f, 1f),
                    (gb - skin * 0.006f).coerceIn(0f, 1f)
                )
            }
            13 -> {
                // Anamorphic 2.39: deep cobalt-indigo shadows, warm tungsten highlights, cinema S-curve
                fun sCurve(v: Float): Float {
                    val c = v.coerceIn(0f, 1f)
                    return c + ((c * c * (3f - 2f * c)) - c) * 0.36f
                }
                val gr = sCurve(r - sh * 0.040f - mid * 0.008f + hi * 0.075f)
                val gg = sCurve(g - sh * 0.005f + mid * 0.004f + hi * 0.032f)
                val gb = sCurve(b + sh * 0.085f + mid * 0.016f - hi * 0.048f)
                floatArrayOf(gr.coerceIn(0f, 1f), gg.coerceIn(0f, 1f), gb.coerceIn(0f, 1f))
            }
            else -> floatArrayOf(r, g, b)
        }
    }

    private fun evalToneCurveBand(x: Float, adj: ImageAdjustments): Float {
        val invTwoSigmaSq = 1f / (2f * 0.14f * 0.14f)
        val d0 = x - 0f
        val d1 = x - 0.25f
        val d2 = x - 0.50f
        val d3 = x - 0.75f
        val d4 = x - 1f

        val w0 = exp(-d0 * d0 * invTwoSigmaSq)
        val w1 = exp(-d1 * d1 * invTwoSigmaSq)
        val w2 = exp(-d2 * d2 * invTwoSigmaSq)
        val w3 = exp(-d3 * d3 * invTwoSigmaSq)
        val w4 = exp(-d4 * d4 * invTwoSigmaSq)

        val wSum = max(w0 + w1 + w2 + w3 + w4, 1e-4f)
        val delta = (w0 * adj.curveBlack + w1 * adj.curveShadow + w2 * adj.curveMid +
            w3 * adj.curveHighlight + w4 * adj.curveWhite) / wSum
        return (x + delta * 0.35f).coerceIn(0f, 1f)
    }
}

/**
 * EGL14 OpenGL ES 3.0 offscreen renderer that applies [GlslShaders.FULL_RES_FRAGMENT_SHADER]
 * to full-resolution captured bitmaps (with automatic seamless overlapping tiling for sensors
 * larger than GPU tile/texture limits) so saved photos match the live viewfinder 100%.
 */
class FullResOffscreenRenderer {

    fun renderFullResolution(
        source: Bitmap,
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        portraitBokehStrength: Float = 0f,
        customLut: CubeLutData? = null
    ): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }

        val argbSource = if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }

        return try {
            renderWithEgl(
                source = argbSource,
                preset = preset,
                adjustments = adjustments,
                portraitBokehStrength = portraitBokehStrength,
                customLut = customLut
            )
        } catch (_: Throwable) {
            renderCpuFallback(argbSource, preset, adjustments, customLut)
        } finally {
            if (argbSource !== source && !argbSource.isRecycled) {
                argbSource.recycle()
            }
        }
    }

    private fun renderWithEgl(
        source: Bitmap,
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        portraitBokehStrength: Float,
        customLut: CubeLutData?
    ): Bitmap {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE

        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "EGL_NO_DISPLAY" }

            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }

            val configAttribs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            check(
                EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) &&
                    numConfigs[0] > 0 && configs[0] != null
            ) { "eglChooseConfig failed" }
            val eglConfig = configs[0]!!

            val pbufferAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 16,
                EGL14.EGL_HEIGHT, 16,
                EGL14.EGL_NONE
            )
            surface = EGL14.eglCreatePbufferSurface(display, eglConfig, pbufferAttribs, 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }

            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
                EGL14.EGL_NONE
            )
            context = EGL14.eglCreateContext(display, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }

            val program = GlShaderProgram(GlslShaders.FULL_RES_FRAGMENT_SHADER)
            try {
                program.uploadLut(customLut)
                val state = ShaderVisualState(
                    preset = preset,
                    adjustments = adjustments,
                    magicEnhanceEnabled = adjustments.magicEnhance > 0.001f,
                    portraitBokehStrength = portraitBokehStrength,
                    splitPosition = 1.0f,
                    peakingEnabled = false,
                    zebraEnabled = false,
                    falseColorEnabled = false
                )

                val maxTexArr = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
                val tileLimit = min(maxTexArr[0].coerceAtLeast(1024), MAX_TILE_EDGE)

                return if (source.width <= tileLimit && source.height <= tileLimit) {
                    renderSinglePass(program, source, state)
                } else {
                    renderTiled(program, source, state, tileLimit)
                }
            } finally {
                program.release()
            }
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }
    }

    private fun renderSinglePass(
        program: GlShaderProgram,
        source: Bitmap,
        state: ShaderVisualState
    ): Bitmap {
        val w = source.width
        val h = source.height
        val srcTex = uploadBitmapTexture(source)
        val fboTex = createRenderTargetTexture(w, h)
        val fbo = createFbo(fboTex)
        val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, w, h)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            program.draw(
                textureTarget = GLES30.GL_TEXTURE_2D,
                textureId = srcTex,
                texMatrix = identity,
                texelWidth = 1f / w.toFloat(),
                texelHeight = 1f / h.toFloat(),
                state = state,
                timeSeconds = 0.5f,
                includeHudOverlays = false
            )

            val readBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, readBuffer)
            readBuffer.position(0)

            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            result.copyPixelsFromBuffer(readBuffer)
            return result
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            GLES30.glDeleteTextures(2, intArrayOf(srcTex, fboTex), 0)
        }
    }

    private fun renderTiled(
        program: GlShaderProgram,
        source: Bitmap,
        state: ShaderVisualState,
        tileLimit: Int
    ): Bitmap {
        val fullW = source.width
        val fullH = source.height
        val innerTileMax = (tileLimit - 2 * TILE_HALO_PX).coerceAtLeast(256)
        val result = Bitmap.createBitmap(fullW, fullH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val copyPaint = Paint().apply {
            isFilterBitmap = false
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
        }
        val tileTexMatrix = FloatArray(16)

        var y0 = 0
        while (y0 < fullH) {
            val tileH = min(innerTileMax, fullH - y0)
            val sy0 = max(0, y0 - TILE_HALO_PX)
            val sy1 = min(fullH, y0 + tileH + TILE_HALO_PX)
            val srcH = sy1 - sy0
            val padTop = y0 - sy0

            var x0 = 0
            while (x0 < fullW) {
                val tileW = min(innerTileMax, fullW - x0)
                val sx0 = max(0, x0 - TILE_HALO_PX)
                val sx1 = min(fullW, x0 + tileW + TILE_HALO_PX)
                val srcW = sx1 - sx0
                val padLeft = x0 - sx0

                val srcPatch = Bitmap.createBitmap(source, sx0, sy0, srcW, srcH)
                val srcTex = uploadBitmapTexture(srcPatch)
                srcPatch.recycle()

                val fboTex = createRenderTargetTexture(tileW, tileH)
                val fbo = createFbo(fboTex)

                try {
                    Matrix.setIdentityM(tileTexMatrix, 0)
                    Matrix.translateM(
                        tileTexMatrix,
                        0,
                        padLeft.toFloat() / srcW.toFloat(),
                        padTop.toFloat() / srcH.toFloat(),
                        0f
                    )
                    Matrix.scaleM(
                        tileTexMatrix,
                        0,
                        tileW.toFloat() / srcW.toFloat(),
                        tileH.toFloat() / srcH.toFloat(),
                        1f
                    )

                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
                    GLES30.glViewport(0, 0, tileW, tileH)
                    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

                    program.draw(
                        textureTarget = GLES30.GL_TEXTURE_2D,
                        textureId = srcTex,
                        texMatrix = tileTexMatrix,
                        texelWidth = 1f / srcW.toFloat(),
                        texelHeight = 1f / srcH.toFloat(),
                        state = state,
                        timeSeconds = 0.5f,
                        includeHudOverlays = false,
                        screenOffsetX = x0.toFloat() / fullW.toFloat(),
                        screenOffsetY = y0.toFloat() / fullH.toFloat(),
                        screenScaleX = tileW.toFloat() / fullW.toFloat(),
                        screenScaleY = tileH.toFloat() / fullH.toFloat()
                    )

                    val tileBuffer = ByteBuffer.allocateDirect(tileW * tileH * 4)
                        .order(ByteOrder.nativeOrder())
                    GLES30.glReadPixels(
                        0,
                        0,
                        tileW,
                        tileH,
                        GLES30.GL_RGBA,
                        GLES30.GL_UNSIGNED_BYTE,
                        tileBuffer
                    )
                    tileBuffer.position(0)

                    val tileOut = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888)
                    tileOut.copyPixelsFromBuffer(tileBuffer)
                    canvas.drawBitmap(tileOut, x0.toFloat(), y0.toFloat(), copyPaint)
                    tileOut.recycle()
                } finally {
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                    GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                    GLES30.glDeleteTextures(2, intArrayOf(srcTex, fboTex), 0)
                }

                x0 += tileW
            }
            y0 += tileH
        }
        return result
    }

    private fun renderCpuFallback(
        source: Bitmap,
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        customLut: CubeLutData?
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val processed = CpuFallbackProcessor.processPixels(pixels, w, h, preset, adjustments, customLut)
        return Bitmap.createBitmap(processed, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun uploadBitmapTexture(bitmap: Bitmap): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return tex[0]
    }

    private fun createRenderTargetTexture(width: Int, height: Int): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            width,
            height,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return tex[0]
    }

    private fun createFbo(colorTextureId: Int): Int {
        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            colorTextureId,
            0
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Incomplete offscreen FBO: $status" }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return fbo[0]
    }

    companion object {
        private const val MAX_TILE_EDGE = 2048
        private const val TILE_HALO_PX = 40
    }
}
