package com.camera20.pro.graphics

import android.opengl.GLES30
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.FocusPeakingColor
import com.camera20.pro.domain.model.ImageAdjustments
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Snapshot of all visual, computational, and HUD parameters passed to [GlShaderProgram].
 */
internal data class ShaderVisualState(
    val preset: FilterPreset = FilterCatalog.presets.first(),
    val adjustments: ImageAdjustments = FilterCatalog.presets.first().defaultAdjustments,
    val magicEnhanceEnabled: Boolean = true,
    val logProfileOverride: Float = 0f,
    val portraitBokehStrength: Float = 0f,
    val splitPosition: Float = 1.0f,
    val peakingEnabled: Boolean = false,
    val peakingColor: FocusPeakingColor = FocusPeakingColor.AMBER,
    val zebraEnabled: Boolean = false,
    val falseColorEnabled: Boolean = false
)

/**
 * Shared OpenGL ES 3.0 shader program, fullscreen quad geometry, and uniform uploader used by
 * both [ProCameraGLRenderer] and [FullResOffscreenRenderer] to prevent code duplication and
 * guarantee identical uniform mapping.
 */
internal class GlShaderProgram(fragmentSource: String) {

    val programId: Int

    private val vertexBuffer: FloatBuffer
    private val texCoordBuffer: FloatBuffer

    private val uTextureLoc: Int
    private val uTexMatrixLoc: Int
    private val uScreenOffsetLoc: Int
    private val uScreenScaleLoc: Int
    private val uTexelSizeLoc: Int
    private val uMagicEnhanceLoc: Int
    private val uClarityLoc: Int
    private val uShadowsLoc: Int
    private val uHighlightsLoc: Int
    private val uContrastLoc: Int
    private val uSaturationLoc: Int
    private val uVibranceLoc: Int
    private val uWarmthLoc: Int
    private val uTintLoc: Int
    private val uDenoiseLoc: Int
    private val uSharpenLoc: Int
    private val uDehazeLoc: Int
    private val uVignetteLoc: Int
    private val uGrainLoc: Int
    private val uHalationLoc: Int
    private val uAnamorphicFlareLoc: Int
    private val uBlackPointLoc: Int
    private val uLogProfileLoc: Int
    private val uLiftRgbLoc: Int
    private val uGammaRgbLoc: Int
    private val uGainRgbLoc: Int
    private val uCurveBlackLoc: Int
    private val uCurveShadowLoc: Int
    private val uCurveMidLoc: Int
    private val uCurveHighlightLoc: Int
    private val uCurveWhiteLoc: Int
    private val uLutTextureLoc: Int
    private val uLutEnabledLoc: Int
    private val uLutIntensityLoc: Int
    private val uPresetIndexLoc: Int
    private val uFilterIntensityLoc: Int
    private val uPortraitBokehLoc: Int
    private val uTimeLoc: Int
    private val uSplitPositionLoc: Int
    private val uPeakingEnabledLoc: Int
    private val uPeakingColorLoc: Int
    private val uZebraEnabledLoc: Int
    private val uFalseColorEnabledLoc: Int

    private var lutTextureId: Int = 0
    private var dummyLutTextureId: Int = 0
    private var currentLutId: String? = null
    private var hasLutUploaded: Boolean = false

    init {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, GlslShaders.VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        programId = linkProgram(vs, fs)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        uTextureLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_TEXTURE)
        uTexMatrixLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_TEX_MATRIX)
        uScreenOffsetLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SCREEN_OFFSET)
        uScreenScaleLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SCREEN_SCALE)
        uTexelSizeLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_TEXEL_SIZE)
        uMagicEnhanceLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_MAGIC_ENHANCE)
        uClarityLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CLARITY)
        uShadowsLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SHADOWS)
        uHighlightsLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_HIGHLIGHTS)
        uContrastLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CONTRAST)
        uSaturationLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SATURATION)
        uVibranceLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_VIBRANCE)
        uWarmthLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_WARMTH)
        uTintLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_TINT)
        uDenoiseLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_DENOISE)
        uSharpenLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SHARPEN)
        uDehazeLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_DEHAZE)
        uVignetteLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_VIGNETTE)
        uGrainLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_GRAIN)
        uHalationLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_HALATION)
        uAnamorphicFlareLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_ANAMORPHIC_FLARE)
        uBlackPointLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_BLACK_POINT)
        uLogProfileLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_LOG_PROFILE)
        uLiftRgbLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_LIFT_RGB)
        uGammaRgbLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_GAMMA_RGB)
        uGainRgbLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_GAIN_RGB)
        uCurveBlackLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CURVE_BLACK)
        uCurveShadowLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CURVE_SHADOW)
        uCurveMidLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CURVE_MID)
        uCurveHighlightLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CURVE_HIGHLIGHT)
        uCurveWhiteLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_CURVE_WHITE)
        uLutTextureLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_LUT_TEXTURE)
        uLutEnabledLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_LUT_ENABLED)
        uLutIntensityLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_LUT_INTENSITY)
        uPresetIndexLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_PRESET_INDEX)
        uFilterIntensityLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_FILTER_INTENSITY)
        uPortraitBokehLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_PORTRAIT_BOKEH)
        uTimeLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_TIME)
        uSplitPositionLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_SPLIT_POSITION)
        uPeakingEnabledLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_PEAKING_ENABLED)
        uPeakingColorLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_PEAKING_COLOR)
        uZebraEnabledLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_ZEBRA_ENABLED)
        uFalseColorEnabledLoc = GLES30.glGetUniformLocation(programId, GlslShaders.U_FALSE_COLOR_ENABLED)

        dummyLutTextureId = createDummy3DLutTexture()
        vertexBuffer = createFloatBuffer(QUAD_VERTICES)
        texCoordBuffer = createFloatBuffer(QUAD_TEX_COORDS)
    }

    fun uploadLut(lut: CubeLutData?) {
        if (lut == null) {
            hasLutUploaded = false
            currentLutId = null
            return
        }
        val expectedBytes = lut.size * lut.size * lut.size * 4
        if (lut.size < 2 || lut.rgbaBytes.size < expectedBytes) {
            hasLutUploaded = false
            currentLutId = null
            return
        }
        if (hasLutUploaded && currentLutId == lut.id && lutTextureId != 0) {
            return
        }

        if (lutTextureId == 0) {
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            lutTextureId = tex[0]
        }

        val buffer = ByteBuffer.allocateDirect(expectedBytes)
            .order(ByteOrder.nativeOrder())
            .apply {
                put(lut.rgbaBytes, 0, expectedBytes)
                position(0)
            }

        val prevAlignment = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_UNPACK_ALIGNMENT, prevAlignment, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA8,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buffer
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, prevAlignment[0].coerceAtLeast(1))

        currentLutId = lut.id
        hasLutUploaded = true
    }

    fun draw(
        textureTarget: Int,
        textureId: Int,
        texMatrix: FloatArray,
        texelWidth: Float,
        texelHeight: Float,
        state: ShaderVisualState,
        timeSeconds: Float,
        includeHudOverlays: Boolean,
        screenOffsetX: Float = 0f,
        screenOffsetY: Float = 0f,
        screenScaleX: Float = 1f,
        screenScaleY: Float = 1f
    ) {
        GLES30.glUseProgram(programId)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(textureTarget, textureId)
        GLES30.glUniform1i(uTextureLoc, 0)

        val activeLutTex = if (hasLutUploaded && lutTextureId != 0) lutTextureId else dummyLutTextureId
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, activeLutTex)
        GLES30.glUniform1i(uLutTextureLoc, 1)

        GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
        GLES30.glUniform2f(uScreenOffsetLoc, screenOffsetX, screenOffsetY)
        GLES30.glUniform2f(uScreenScaleLoc, screenScaleX, screenScaleY)
        GLES30.glUniform2f(uTexelSizeLoc, texelWidth, texelHeight)

        val adj = state.adjustments
        val magic = if (state.magicEnhanceEnabled) adj.magicEnhance else 0f
        GLES30.glUniform1f(uMagicEnhanceLoc, magic)
        GLES30.glUniform1f(uClarityLoc, adj.clarity)
        GLES30.glUniform1f(uShadowsLoc, adj.shadows)
        GLES30.glUniform1f(uHighlightsLoc, adj.highlights)
        GLES30.glUniform1f(uContrastLoc, adj.contrast)
        GLES30.glUniform1f(uSaturationLoc, adj.saturation)
        GLES30.glUniform1f(uVibranceLoc, adj.vibrance)
        GLES30.glUniform1f(uWarmthLoc, adj.warmth)
        GLES30.glUniform1f(uTintLoc, adj.tint)
        GLES30.glUniform1f(uDenoiseLoc, adj.denoise)
        GLES30.glUniform1f(uSharpenLoc, adj.sharpen)
        GLES30.glUniform1f(uDehazeLoc, adj.dehaze)
        GLES30.glUniform1f(uVignetteLoc, adj.vignette)
        GLES30.glUniform1f(uGrainLoc, adj.grain)
        GLES30.glUniform1f(uHalationLoc, adj.halation)
        GLES30.glUniform1f(uAnamorphicFlareLoc, adj.anamorphicFlare.coerceIn(0f, 1.5f))
        GLES30.glUniform1f(uBlackPointLoc, adj.blackPoint.coerceIn(-0.4f, 0.4f))
        val effectiveLogProfile = kotlin.math.max(adj.logProfile, state.logProfileOverride).coerceIn(0f, 1f)
        GLES30.glUniform1f(uLogProfileLoc, effectiveLogProfile)
        GLES30.glUniform3f(uLiftRgbLoc, adj.liftR.coerceIn(-1f, 1f), adj.liftG.coerceIn(-1f, 1f), adj.liftB.coerceIn(-1f, 1f))
        GLES30.glUniform3f(uGammaRgbLoc, adj.gammaR.coerceIn(-1f, 1f), adj.gammaG.coerceIn(-1f, 1f), adj.gammaB.coerceIn(-1f, 1f))
        GLES30.glUniform3f(uGainRgbLoc, adj.gainR.coerceIn(-1f, 1f), adj.gainG.coerceIn(-1f, 1f), adj.gainB.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uCurveBlackLoc, adj.curveBlack.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uCurveShadowLoc, adj.curveShadow.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uCurveMidLoc, adj.curveMid.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uCurveHighlightLoc, adj.curveHighlight.coerceIn(-1f, 1f))
        GLES30.glUniform1f(uCurveWhiteLoc, adj.curveWhite.coerceIn(-1f, 1f))
        val lutEnabled = hasLutUploaded && lutTextureId != 0 && adj.customLutIntensity > 0.001f
        GLES30.glUniform1i(uLutEnabledLoc, if (lutEnabled) 1 else 0)
        GLES30.glUniform1f(uLutIntensityLoc, adj.customLutIntensity.coerceIn(0f, 1f))

        GLES30.glUniform1i(uPresetIndexLoc, state.preset.shaderPresetIndex.coerceIn(0, 13))
        GLES30.glUniform1f(uFilterIntensityLoc, adj.filterIntensity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uPortraitBokehLoc, state.portraitBokehStrength.coerceIn(0f, 1f))
        GLES30.glUniform1f(uTimeLoc, timeSeconds)

        if (includeHudOverlays) {
            GLES30.glUniform1f(uSplitPositionLoc, state.splitPosition.coerceIn(0f, 1f))
            GLES30.glUniform1i(uPeakingEnabledLoc, if (state.peakingEnabled) 1 else 0)
            val hex = state.peakingColor.hexColor
            val pr = ((hex shr 16) and 0xFF) / 255f
            val pg = ((hex shr 8) and 0xFF) / 255f
            val pb = (hex and 0xFF) / 255f
            GLES30.glUniform3f(uPeakingColorLoc, pr, pg, pb)
            GLES30.glUniform1i(uZebraEnabledLoc, if (state.zebraEnabled) 1 else 0)
            GLES30.glUniform1i(uFalseColorEnabledLoc, if (state.falseColorEnabled) 1 else 0)
        } else {
            GLES30.glUniform1f(uSplitPositionLoc, 1.0f)
            GLES30.glUniform1i(uPeakingEnabledLoc, 0)
            GLES30.glUniform3f(uPeakingColorLoc, 1f, 0.62f, 0.04f)
            GLES30.glUniform1i(uZebraEnabledLoc, 0)
            GLES30.glUniform1i(uFalseColorEnabledLoc, 0)
        }

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, vertexBuffer)

        texCoordBuffer.position(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, texCoordBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(textureTarget, 0)
    }

    fun release() {
        if (lutTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
            lutTextureId = 0
        }
        if (dummyLutTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(dummyLutTextureId), 0)
            dummyLutTextureId = 0
        }
        hasLutUploaded = false
        currentLutId = null
        GLES30.glDeleteProgram(programId)
    }

    private fun createDummy3DLutTexture(): Int {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        val dummyBytes = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
            put(0.toByte())
            put(0.toByte())
            put(0.toByte())
            put(0xFF.toByte())
            position(0)
        }
        val prevAlignment = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_UNPACK_ALIGNMENT, prevAlignment, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, tex[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA8,
            1,
            1,
            1,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            dummyBytes
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, prevAlignment[0].coerceAtLeast(1))
        return tex[0]
    }

    private fun createFloatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        require(shader != 0) { "Failed to create GL shader of type $type" }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Shader compile error (type=$type): $log")
        }
        return shader
    }

    private fun linkProgram(vertexShader: Int, fragmentShader: Int): Int {
        val program = GLES30.glCreateProgram()
        require(program != 0) { "Failed to create GL program" }
        GLES30.glAttachShader(program, vertexShader)
        GLES30.glAttachShader(program, fragmentShader)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw IllegalStateException("Program link error: $log")
        }
        return program
    }

    companion object {
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )

        private val QUAD_TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
    }
}
