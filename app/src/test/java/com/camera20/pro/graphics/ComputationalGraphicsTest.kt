package com.camera20.pro.graphics

import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LongExposureStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.random.Random

class ComputationalGraphicsTest {

    private fun packArgb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun generateTexturedScene(width: Int, height: Int): IntArray {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                // Rich multi-frequency pattern with sharp landmarks for unambiguous alignment
                val checker = if (((x / 8) + (y / 8)) % 2 == 0) 40 else 0
                val ring = if ((x - width / 2) * (x - width / 2) + (y - height / 2) * (y - height / 2) < 196) 110 else 0
                val r = (50 + checker + ring + (x * 130) / width).coerceIn(0, 255)
                val g = (40 + checker + ring + (y * 120) / height).coerceIn(0, 255)
                val b = (60 + checker + ((x + y) * 70) / (width + height)).coerceIn(0, 255)
                pixels[y * width + x] = packArgb(r, g, b)
            }
        }
        return pixels
    }

    private fun shiftImage(src: IntArray, width: Int, height: Int, shiftX: Int, shiftY: Int): IntArray {
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val sy = (y - shiftY).coerceIn(0, height - 1)
            for (x in 0 until width) {
                val sx = (x - shiftX).coerceIn(0, width - 1)
                out[y * width + x] = src[sy * width + sx]
            }
        }
        return out
    }

    @Test
    fun `estimateTranslation recovers positive and negative handheld shifts within 12px`() {
        val w = 96
        val h = 96
        val ref = generateTexturedScene(w, h)
        val refLuma = IntArray(w * h).also { BurstFusionEngine.argbToLuma(ref, it) }

        // Shift target so features appear +6px right, -5px up
        val tgtPos = shiftImage(ref, w, h, shiftX = 6, shiftY = -5)
        val tgtPosLuma = IntArray(w * h).also { BurstFusionEngine.argbToLuma(tgtPos, it) }
        val offset1 = BurstFusionEngine.estimateTranslation(refLuma, tgtPosLuma, w, h)
        assertEquals(AlignmentOffset(dx = 6, dy = -5), offset1)

        // Shift target so features appear -9px left, +8px down
        val tgtNeg = shiftImage(ref, w, h, shiftX = -9, shiftY = 8)
        val tgtNegLuma = IntArray(w * h).also { BurstFusionEngine.argbToLuma(tgtNeg, it) }
        val offset2 = BurstFusionEngine.estimateTranslation(refLuma, tgtNegLuma, w, h)
        assertEquals(AlignmentOffset(dx = -9, dy = 8), offset2)
    }

    @Test
    fun `fusePixelBuffers reduces sensor noise variance across burst frames`() {
        val w = 64
        val h = 64
        val rng = Random(42)
        val baseVal = 110

        val frames = List(5) {
            IntArray(w * h) {
                val n = rng.nextInt(-18, 19)
                val v = (baseVal + n).coerceIn(0, 255)
                packArgb(v, v, v)
            }
        }

        val fused = BurstFusionEngine.fusePixelBuffers(frames, w, h, CaptureMode.NIGHT)

        fun meanAbsError(buf: IntArray): Double {
            var sum = 0.0
            for (px in buf) {
                val g = (px ushr 8) and 0xFF
                sum += abs(g - baseVal)
            }
            return sum / buf.size
        }

        val singleFrameError = meanAbsError(frames[0])
        val fusedError = meanAbsError(fused)
        assertTrue(
            "Expected fused MAE ($fusedError) to be significantly lower than single frame MAE ($singleFrameError)",
            fusedError < singleFrameError * 0.65
        )
    }

    @Test
    fun `fusePixelBuffers aligns shifted frames and rejects moving ghost outliers`() {
        val w = 80
        val h = 80
        val ref = IntArray(w * h) { packArgb(24, 24, 24) }
        val frame1 = IntArray(w * h) { packArgb(24, 24, 24) }
        val ghostFrame = IntArray(w * h) { packArgb(24, 24, 24) }

        // Inject a bright moving object only in frame 2 at the center
        for (y in 34 until 46) {
            for (x in 34 until 46) {
                ghostFrame[y * w + x] = packArgb(245, 245, 245)
            }
        }

        val fused = BurstFusionEngine.fusePixelBuffers(
            frames = listOf(ref, frame1, ghostFrame),
            width = w,
            height = h,
            mode = CaptureMode.AUTO_PLUS
        )

        val centerPixel = fused[40 * w + 40]
        val centerR = (centerPixel ushr 16) and 0xFF
        assertTrue("Ghost pixel should be rejected, got R=$centerR", centerR < 35)
    }

    @Test
    fun `fusePixelBuffers aligns shifted textured frames cleanly without edge blur`() {
        val w = 96
        val h = 96
        val ref = generateTexturedScene(w, h)
        val shifted1 = shiftImage(ref, w, h, shiftX = 5, shiftY = -4)
        val shifted2 = shiftImage(ref, w, h, shiftX = -6, shiftY = 3)

        val fused = BurstFusionEngine.fusePixelBuffers(
            frames = listOf(ref, shifted1, shifted2),
            width = w,
            height = h,
            mode = CaptureMode.AUTO_PLUS
        )

        // Compare interior region [16..80) which is unaffected by border clamp
        var maxDiff = 0
        for (y in 16 until h - 16) {
            for (x in 16 until w - 16) {
                val p0 = ref[y * w + x]
                val pf = fused[y * w + x]
                val diff = abs(((p0 ushr 16) and 0xFF) - ((pf ushr 16) and 0xFF))
                if (diff > maxDiff) maxDiff = diff
            }
        }
        assertTrue("Aligned interior pixels should match reference sharply, maxDiff=$maxDiff", maxDiff <= 2)
    }

    @Test
    fun `fusePixelBuffers single frame fast path returns exact copy`() {
        val w = 32
        val h = 32
        val src = generateTexturedScene(w, h)
        val out = BurstFusionEngine.fusePixelBuffers(listOf(src), w, h, CaptureMode.AUTO_PLUS)
        assertTrue(src.contentEquals(out))
    }

    @Test
    fun `histogram calculator normalizes bins and computes highlight and shadow clipping ratios`() {
        // 4 pixels:
        // 1 pure red (255, 0, 0) -> luma ~54 (bin 13)
        // 1 clipped white (255, 255, 255) -> luma 255 (bin 63, highlight clipped)
        // 2 crushed black (0, 0, 0) -> luma 0 (bin 0, shadow clipped)
        val rgba = byteArrayOf(
            255.toByte(), 0, 0, 255.toByte(),
            255.toByte(), 255.toByte(), 255.toByte(), 255.toByte(),
            0, 0, 0, 255.toByte(),
            0, 0, 0, 255.toByte()
        )

        val hist = HistogramCalculator.computeFromRgbaBytes(rgba, pixelCount = 4)

        assertEquals(64, hist.red.size)
        assertEquals(64, hist.green.size)
        assertEquals(64, hist.blue.size)
        assertEquals(64, hist.luma.size)

        // Peak RGB bin across channels is bin 0 of G/B (count=3), so red[63]=2/3, green[63]=1/3
        assertEquals(1.0f, hist.green[0], 1e-4f)
        assertEquals(1.0f, hist.blue[0], 1e-4f)
        assertEquals(2f / 3f, hist.red[63], 1e-4f)
        assertEquals(2f / 3f, hist.red[0], 1e-4f)
        assertEquals(1f / 3f, hist.green[63], 1e-4f)
        assertEquals(1.0f, hist.luma[0], 1e-4f)
        assertEquals(0.5f, hist.luma[13], 1e-4f)
        assertEquals(0.5f, hist.luma[63], 1e-4f)

        // Clipping ratios: 1/4 white, 2/4 black
        assertEquals(0.25f, hist.clippingHighlightRatio, 1e-4f)
        assertEquals(0.50f, hist.clippingShadowRatio, 1e-4f)

        // All bins strictly in [0, 1]
        for (i in 0 until 64) {
            assertTrue(hist.red[i] in 0f..1f)
            assertTrue(hist.green[i] in 0f..1f)
            assertTrue(hist.blue[i] in 0f..1f)
            assertTrue(hist.luma[i] in 0f..1f)
        }
    }

    @Test
    fun `histogram calculator handles empty input safely`() {
        val hist = HistogramCalculator.computeFromRgbaBytes(ByteArray(0), pixelCount = 0)
        assertEquals(0f, hist.clippingHighlightRatio, 1e-5f)
        assertEquals(0f, hist.clippingShadowRatio, 1e-5f)
        assertTrue(hist.luma.all { it == 0f })
    }

    @Test
    fun `cpu fallback processor renders Leica Mono as monochrome`() {
        val monoPreset = FilterCatalog.byId("leica_mono")
        val src = intArrayOf(packArgb(220, 80, 40), packArgb(40, 180, 210))
        val out = CpuFallbackProcessor.processPixels(
            srcPixels = src,
            width = 2,
            height = 1,
            preset = monoPreset,
            adjustments = monoPreset.defaultAdjustments
        )

        for (px in out) {
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            assertTrue("Expected near-neutral monochrome, got ($r,$g,$b)", abs(r - g) <= 4 && abs(g - b) <= 6)
        }
    }

    @Test
    fun `aeb exposure fusion recovers clipped highlights from underexposed and shadow detail from overexposed brackets`() {
        val w = 48
        val h = 32

        // Left half (x < 24): bright sky with subtle cloud checker texture (only resolved in -EV frame).
        // Right half (x >= 24): deep shadow with checker texture (only resolved in +EV frame).
        fun makeBracket(evScale: Float): IntArray {
            val buf = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val checker = if ((x + y) % 2 == 0) 20f else -20f
                    val base = if (x < w / 2) {
                        // True scene sky around ~500 in linear units -> clipped in 0EV & +EV, midtone in -EV
                        (260f + checker * 1.5f) * evScale
                    } else {
                        // True scene shadow around ~45 -> crushed in -EV & 0EV, midtone in +EV
                        (32f + checker * 0.8f) * evScale
                    }
                    val v = base.toInt().coerceIn(0, 255)
                    buf[y * w + x] = packArgb(v, v, v)
                }
            }
            return buf
        }

        val midFrame = makeBracket(1.0f)    // 0 EV: sky clipped >=255, shadows crushed ~12..52
        val underFrame = makeBracket(0.45f) // -EV: sky ~103..130 (well-exposed!), shadows crushed ~5..23
        val overFrame = makeBracket(3.5f)   // +EV: sky clipped 255, shadows ~56..168 (well-exposed!)

        val fused = BurstFusionEngine.fusePixelBuffers(
            frames = listOf(midFrame, underFrame, overFrame),
            width = w,
            height = h,
            mode = CaptureMode.AEB
        )

        // Left half sky should retain cloud checker contrast and stay well below clipping (255)
        val skyBright = (fused[16 * w + 10] ushr 16) and 0xFF
        val skyDark = (fused[16 * w + 11] ushr 16) and 0xFF
        assertTrue("Expected unclipped sky detail, got skyBright=$skyBright", skyBright < 210)
        assertTrue(
            "Expected sky cloud contrast preserved, got bright=$skyBright dark=$skyDark",
            abs(skyBright - skyDark) >= 12
        )

        // Right half shadows should be lifted out of darkness with checker contrast intact
        val shBright = (fused[16 * w + 34] ushr 16) and 0xFF
        val shDark = (fused[16 * w + 35] ushr 16) and 0xFF
        assertTrue("Expected lifted shadow detail, got shBright=$shBright", shBright > 80)
        assertTrue(
            "Expected shadow texture contrast preserved, got bright=$shBright dark=$shDark",
            abs(shBright - shDark) >= 20
        )
    }

    @Test
    fun `long exposure light trails preserves moving peak highlights and denoises static background`() {
        val w = 64
        val h = 32
        val rng = Random(123)
        val trailRow = 16
        val trailCols = listOf(10, 20, 30, 40, 50)

        val frames = List(trailCols.size) { frameIdx ->
            IntArray(w * h) { idx ->
                val y = idx / w
                val x = idx % w
                if (y == trailRow && x in trailCols[frameIdx]..(trailCols[frameIdx] + 2)) {
                    // Bright warm amber moving car taillight
                    packArgb(250, 200, 90)
                } else {
                    val noise = rng.nextInt(-10, 11)
                    val bg = (24 + noise).coerceIn(0, 255)
                    packArgb(bg, bg, bg)
                }
            }
        }

        val fused = BurstFusionEngine.fusePixelBuffers(
            frames = frames,
            width = w,
            height = h,
            mode = CaptureMode.LONG_EXP,
            longExposureStyle = LongExposureStyle.LIGHT_TRAILS
        )

        // Every visited taillight position across all 5 frames must remain glowing brightly
        for (col in trailCols) {
            val px = fused[trailRow * w + col]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            assertTrue("Expected light trail preserved at col=$col, got R=$r G=$g", r >= 240 && g >= 190)
        }

        // Static background pixel far from the trail should stay dark and denoised
        var bgErr = 0.0
        var bgCount = 0
        for (y in 0 until 8) {
            for (x in 0 until w) {
                val r = (fused[y * w + x] ushr 16) and 0xFF
                bgErr += abs(r - 24)
                bgCount++
            }
        }
        assertTrue("Expected denoised dark background (MAE=${bgErr / bgCount})", bgErr / bgCount < 4.5)
    }

    @Test
    fun `long exposure silk nd averages moving elements equally across all frames`() {
        val w = 32
        val h = 16
        val frameCount = 4
        val positions = listOf(4, 10, 16, 22)

        val frames = List(frameCount) { frameIdx ->
            IntArray(w * h) { idx ->
                val y = idx / w
                val x = idx % w
                if (y == 8 && x == positions[frameIdx]) {
                    packArgb(220, 220, 220)
                } else {
                    packArgb(20, 20, 20)
                }
            }
        }

        val fused = BurstFusionEngine.fusePixelBuffers(
            frames = frames,
            width = w,
            height = h,
            mode = CaptureMode.LONG_EXP,
            longExposureStyle = LongExposureStyle.SILK_ND
        )

        // Equal-weight temporal average at each visited pixel: (220 + 20 + 20 + 20) / 4 = 70
        for (x in positions) {
            val px = fused[8 * w + x]
            val r = (px ushr 16) and 0xFF
            assertEquals("Expected equal-weight Silk ND motion average at x=$x", 70, r)
        }

        // Unvisited background stays exact 20
        val bgR = (fused[2 * w + 2] ushr 16) and 0xFF
        assertEquals(20, bgR)
    }

    @Test
    fun `cpu fallback processor applies black point crush, matte lift, and presets 10 to 13`() {
        val basePreset = FilterCatalog.byId("pure_pro")
        val src = intArrayOf(packArgb(20, 20, 20), packArgb(220, 220, 220))

        val neutralOut = CpuFallbackProcessor.processPixels(
            srcPixels = src,
            width = 2,
            height = 1,
            preset = basePreset,
            adjustments = basePreset.defaultAdjustments.copy(blackPoint = 0f)
        )
        val crushedOut = CpuFallbackProcessor.processPixels(
            srcPixels = src,
            width = 2,
            height = 1,
            preset = basePreset,
            adjustments = basePreset.defaultAdjustments.copy(blackPoint = 0.20f)
        )
        val matteOut = CpuFallbackProcessor.processPixels(
            srcPixels = src,
            width = 2,
            height = 1,
            preset = basePreset,
            adjustments = basePreset.defaultAdjustments.copy(blackPoint = -0.15f)
        )

        val neutralDark = (neutralOut[0] ushr 16) and 0xFF
        val crushedDark = (crushedOut[0] ushr 16) and 0xFF
        val matteDark = (matteOut[0] ushr 16) and 0xFF

        assertTrue("Positive blackPoint should deepen blacks ($crushedDark < $neutralDark)", crushedDark < neutralDark)
        assertTrue("Negative blackPoint should lift matte floor ($matteDark > $neutralDark)", matteDark > neutralDark)

        // Verify all 4 flagship presets (10..13) process cleanly without clamping errors
        val flagshipIds = listOf("gold_200", "classic_chrome", "hasselblad_hn", "anamorphic_scifi")
        for (id in flagshipIds) {
            val preset = FilterCatalog.byId(id)
            assertTrue(preset.shaderPresetIndex in 10..13)
            val out = CpuFallbackProcessor.processPixels(
                srcPixels = intArrayOf(packArgb(160, 120, 90), packArgb(30, 60, 110)),
                width = 2,
                height = 1,
                preset = preset,
                adjustments = preset.defaultAdjustments
            )
            assertEquals(2, out.size)
        }
    }

    @Test
    fun `glsl shaders expose cinema uniforms and presets 10 to 13`() {
        val frag = GlslShaders.FULL_RES_FRAGMENT_SHADER
        assertTrue(frag.contains("uniform float uAnamorphicFlare;"))
        assertTrue(frag.contains("uniform float uBlackPoint;"))
        assertTrue(frag.contains("uniform int uFalseColorEnabled;"))
        assertTrue(frag.contains("presetIdx == 10"))
        assertTrue(frag.contains("presetIdx == 11"))
        assertTrue(frag.contains("presetIdx == 12"))
        assertTrue(frag.contains("presetIdx == 13"))
        assertTrue(frag.contains("uniform mediump sampler3D uLutTexture;"))
        assertTrue(frag.contains("uniform int uLutEnabled;"))
        assertTrue(frag.contains("uniform float uLutIntensity;"))
        assertTrue(frag.contains("uniform float uLogProfile;"))
        assertTrue(frag.contains("uniform vec3 uLiftRgb;"))
        assertTrue(frag.contains("uniform vec3 uGammaRgb;"))
        assertTrue(frag.contains("uniform vec3 uGainRgb;"))
        assertTrue(frag.contains("uniform float uCurveBlack;"))
        assertTrue(frag.contains("uniform float uCurveShadow;"))
        assertTrue(frag.contains("uniform float uCurveMid;"))
        assertTrue(frag.contains("uniform float uCurveHighlight;"))
        assertTrue(frag.contains("uniform float uCurveWhite;"))
    }

    @Test
    fun `cube lut parser parses 3d cube stream in GL_TEXTURE_3D RGBA8 layout and creates built-in LUTs`() {
        val cubeText = buildString {
            appendLine("# Comment header")
            appendLine("TITLE \"Test 2x2x2 LUT\"")
            appendLine("LUT_3D_SIZE 2")
            appendLine("DOMAIN_MIN 0.0 0.0 0.0")
            appendLine("DOMAIN_MAX 1.0 1.0 1.0")
            // R fastest, then G, then B (8 triplets)
            appendLine("0.0 0.0 0.0") // (0,0,0)
            appendLine("1.0 0.1 0.0") // (1,0,0) -> R=255, G=26, B=0
            appendLine("0.0 1.0 0.0") // (0,1,0)
            appendLine("1.0 1.0 0.0") // (1,1,0)
            appendLine("0.0 0.0 1.0") // (0,0,1)
            appendLine("1.0 0.0 1.0") // (1,0,1)
            appendLine("0.0 1.0 1.0") // (0,1,1)
            appendLine("1.0 1.0 1.0") // (1,1,1)
        }

        val parsed = CubeLutParser.parseCubeStream(
            input = ByteArrayInputStream(cubeText.toByteArray(Charsets.UTF_8)),
            id = "test_lut",
            name = ""
        ).getOrThrow()

        assertEquals("test_lut", parsed.id)
        assertEquals("Test 2x2x2 LUT", parsed.name)
        assertEquals(2, parsed.size)
        assertEquals(2 * 2 * 2 * 4, parsed.rgbaBytes.size)
        // Entry (r=1, g=0, b=0) is at index 1 * 4
        assertEquals(255, parsed.rgbaBytes[4].toInt() and 0xFF)
        assertEquals(26, parsed.rgbaBytes[5].toInt() and 0xFF)
        assertEquals(0, parsed.rgbaBytes[6].toInt() and 0xFF)
        assertEquals(255, parsed.rgbaBytes[7].toInt() and 0xFF)

        val invalidResult = CubeLutParser.parseCubeStream(
            input = ByteArrayInputStream("LUT_3D_SIZE 4\n0.0 0.0 0.0\n".toByteArray()),
            id = "broken",
            name = "Broken"
        )
        assertTrue(invalidResult.isFailure)

        val builtIns = CubeLutParser.createBuiltInLuts()
        assertEquals(3, builtIns.size)
        assertEquals(listOf("lut_kodak_2383", "lut_arri_rec709", "lut_blade_2049"), builtIns.map { it.id })
        for (lut in builtIns) {
            assertEquals(17, lut.size)
            assertEquals(17 * 17 * 17 * 4, lut.rgbaBytes.size)
        }
    }

    @Test
    fun `mfsr super resolution upscales 2x, aligns shifted frames, and reduces noise`() {
        val w = 48
        val h = 48
        val base = generateTexturedScene(w, h)
        val rng = Random(99)

        val frames = List(4) { idx ->
            val dx = when (idx) {
                1 -> 1
                2 -> -1
                else -> 0
            }
            val dy = when (idx) {
                2 -> 1
                3 -> -1
                else -> 0
            }
            val shifted = shiftImage(base, w, h, shiftX = dx, shiftY = dy)
            IntArray(shifted.size) { p ->
                val c = shifted[p]
                val n = rng.nextInt(-8, 9)
                val r = (((c ushr 16) and 0xFF) + n).coerceIn(0, 255)
                val g = (((c ushr 8) and 0xFF) + n).coerceIn(0, 255)
                val b = ((c and 0xFF) + n).coerceIn(0, 255)
                packArgb(r, g, b)
            }
        }

        val superRes = BurstFusionEngine.fuseSuperResBuffers(
            frames = frames,
            width = w,
            height = h,
            mode = CaptureMode.AUTO_PLUS
        )

        assertEquals(w * 2, superRes.width)
        assertEquals(h * 2, superRes.height)
        assertEquals(w * 2 * h * 2, superRes.pixels.size)

        // Compare central interior against ideal 2x bilinear upscale of noise-free base
        val ideal2x = IntArray(superRes.width * superRes.height)
        BurstFusionEngine.bilinearUpscaleRect(
            srcStrip = base,
            srcTotalW = w,
            srcTotalH = h,
            srcStripStartY = 0,
            srcStripRows = h,
            dstTotalW = superRes.width,
            dstTotalH = superRes.height,
            dstXStart = 0,
            dstYStart = 0,
            dstRectW = superRes.width,
            dstRectH = superRes.height,
            outRect = ideal2x
        )

        var errSum = 0.0
        var count = 0
        for (y in 20 until superRes.height - 20) {
            for (x in 20 until superRes.width - 20) {
                val pIdeal = ideal2x[y * superRes.width + x]
                val pSr = superRes.pixels[y * superRes.width + x]
                errSum += abs(((pIdeal ushr 16) and 0xFF) - ((pSr ushr 16) and 0xFF))
                count++
            }
        }
        val mae = errSum / count
        assertTrue("Expected MFSR Super-Res interior MAE ($mae) to stay sharp and clean (< 6.0)", mae < 6.0)
    }

    @Test
    fun `image adjustments log color wheel and tone curve defaults and cpu parity`() {
        val defaults = ImageAdjustments()
        assertEquals(0f, defaults.logProfile, 1e-6f)
        assertEquals(0f, defaults.liftR, 1e-6f)
        assertEquals(0f, defaults.liftG, 1e-6f)
        assertEquals(0f, defaults.liftB, 1e-6f)
        assertEquals(0f, defaults.gammaR, 1e-6f)
        assertEquals(0f, defaults.gammaG, 1e-6f)
        assertEquals(0f, defaults.gammaB, 1e-6f)
        assertEquals(0f, defaults.gainR, 1e-6f)
        assertEquals(0f, defaults.gainG, 1e-6f)
        assertEquals(0f, defaults.gainB, 1e-6f)
        assertEquals(0f, defaults.curveBlack, 1e-6f)
        assertEquals(0f, defaults.curveShadow, 1e-6f)
        assertEquals(0f, defaults.curveMid, 1e-6f)
        assertEquals(0f, defaults.curveHighlight, 1e-6f)
        assertEquals(0f, defaults.curveWhite, 1e-6f)
        assertNull(defaults.customLutId)
        assertEquals(0.85f, defaults.customLutIntensity, 1e-6f)

        val neutralPreset = FilterCatalog.byId("pure_pro")
        val src = intArrayOf(packArgb(10, 10, 10), packArgb(245, 245, 245))
        val logOut = CpuFallbackProcessor.processPixels(
            srcPixels = src,
            width = 2,
            height = 1,
            preset = neutralPreset,
            adjustments = neutralPreset.defaultAdjustments.copy(logProfile = 1.0f)
        )
        val logBlack = (logOut[0] ushr 16) and 0xFF
        val logWhite = (logOut[1] ushr 16) and 0xFF
        assertTrue("Log profile should lift shadows ($logBlack > 20)", logBlack > 20)
        assertTrue("Log profile should compress highlights ($logWhite < 235)", logWhite < 235)

        val lut = CubeLutParser.createBuiltInLuts().first()
        val wheelLutOut = CpuFallbackProcessor.processPixels(
            srcPixels = intArrayOf(packArgb(128, 128, 128)),
            width = 1,
            height = 1,
            preset = neutralPreset,
            adjustments = neutralPreset.defaultAdjustments.copy(
                liftR = 0.4f,
                curveMid = 0.3f,
                customLutId = lut.id,
                customLutIntensity = 0.9f
            ),
            customLut = lut
        )
        assertEquals(1, wheelLutOut.size)
    }
}
