package com.camera20.pro.graphics

import com.camera20.pro.domain.model.CubeLutData
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Parser for Adobe `.cube` 3D LUT streams and procedural generator for built-in cinema 3D LUTs.
 *
 * Output layout is `N * N * N * 4` RGBA8 bytes ordered with Red varying fastest, then Green,
 * then Blue — matching OpenGL ES 3.0 `GL_TEXTURE_3D` memory layout directly.
 */
object CubeLutParser {

    private const val BUILT_IN_LUT_SIZE = 17
    private const val MIN_LUT_SIZE = 2
    private const val MAX_LUT_SIZE = 65

    fun parseCubeStream(input: InputStream, id: String, name: String): Result<CubeLutData> = runCatching {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))

        var title: String? = null
        var lutSize = -1
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val entries = ArrayList<Float>(17 * 17 * 17 * 3)

        reader.forEachLine { rawLine ->
            val commentIdx = rawLine.indexOf('#')
            val line = (if (commentIdx >= 0) rawLine.substring(0, commentIdx) else rawLine).trim()
            if (line.isEmpty()) return@forEachLine

            val tokens = line.split(WHITESPACE_REGEX)
            if (tokens.isEmpty()) return@forEachLine

            when (tokens[0].uppercase()) {
                "TITLE" -> {
                    val rawTitle = line.substringAfter("TITLE", "").trim()
                    title = rawTitle.trim('"').ifBlank { null }
                }
                "LUT_3D_SIZE" -> {
                    require(tokens.size >= 2) { "Missing LUT_3D_SIZE value" }
                    val parsedSize = tokens[1].toIntOrNull()
                        ?: error("Invalid LUT_3D_SIZE value: ${tokens[1]}")
                    require(parsedSize in MIN_LUT_SIZE..MAX_LUT_SIZE) {
                        "LUT_3D_SIZE $parsedSize out of supported range $MIN_LUT_SIZE..$MAX_LUT_SIZE"
                    }
                    lutSize = parsedSize
                }
                "LUT_1D_SIZE" -> {
                    error("1D LUTs are not supported; expected LUT_3D_SIZE")
                }
                "DOMAIN_MIN" -> {
                    require(tokens.size >= 4) { "Invalid DOMAIN_MIN line: $line" }
                    domainMin = floatArrayOf(
                        tokens[1].toFloat(),
                        tokens[2].toFloat(),
                        tokens[3].toFloat()
                    )
                }
                "DOMAIN_MAX" -> {
                    require(tokens.size >= 4) { "Invalid DOMAIN_MAX line: $line" }
                    domainMax = floatArrayOf(
                        tokens[1].toFloat(),
                        tokens[2].toFloat(),
                        tokens[3].toFloat()
                    )
                }
                else -> {
                    // RGB float triplet
                    if (tokens.size >= 3) {
                        val r = tokens[0].toFloatOrNull()
                        val g = tokens[1].toFloatOrNull()
                        val b = tokens[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            entries.add(r)
                            entries.add(g)
                            entries.add(b)
                        }
                    }
                }
            }
        }

        require(lutSize in MIN_LUT_SIZE..MAX_LUT_SIZE) {
            "Missing or invalid LUT_3D_SIZE header in .cube stream"
        }

        val expectedTriplets = lutSize * lutSize * lutSize
        val actualTriplets = entries.size / 3
        require(actualTriplets == expectedTriplets) {
            "Expected $expectedTriplets RGB entries for ${lutSize}^3 LUT, found $actualTriplets"
        }

        val rangeR = (domainMax[0] - domainMin[0]).takeIf { abs(it) > 1e-5f } ?: 1f
        val rangeG = (domainMax[1] - domainMin[1]).takeIf { abs(it) > 1e-5f } ?: 1f
        val rangeB = (domainMax[2] - domainMin[2]).takeIf { abs(it) > 1e-5f } ?: 1f

        val rgba = ByteArray(expectedTriplets * 4)
        var srcIdx = 0
        var dstIdx = 0
        for (i in 0 until expectedTriplets) {
            val nr = ((entries[srcIdx++] - domainMin[0]) / rangeR).coerceIn(0f, 1f)
            val ng = ((entries[srcIdx++] - domainMin[1]) / rangeG).coerceIn(0f, 1f)
            val nb = ((entries[srcIdx++] - domainMin[2]) / rangeB).coerceIn(0f, 1f)

            rgba[dstIdx++] = (nr * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            rgba[dstIdx++] = (ng * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            rgba[dstIdx++] = (nb * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            rgba[dstIdx++] = 0xFF.toByte()
        }

        CubeLutData(
            id = id,
            name = name.ifBlank { title ?: id },
            size = lutSize,
            rgbaBytes = rgba
        )
    }

    fun createBuiltInLuts(): List<CubeLutData> = listOf(
        createKodak2383Lut(),
        createArriRec709Lut(),
        createBlade2049Lut()
    )

    /**
     * Pure-Kotlin trilinear 3D LUT sampler matching OpenGL `GL_LINEAR` + `GL_CLAMP_TO_EDGE`
     * for [CpuFallbackProcessor] parity.
     */
    internal fun sampleLutTrilinear(lut: CubeLutData, r: Float, g: Float, b: Float): FloatArray {
        val n = lut.size
        if (n < 2 || lut.rgbaBytes.size < n * n * n * 4) {
            return floatArrayOf(r, g, b)
        }
        val maxIdx = (n - 1).toFloat()
        val fx = r.coerceIn(0f, 1f) * maxIdx
        val fy = g.coerceIn(0f, 1f) * maxIdx
        val fz = b.coerceIn(0f, 1f) * maxIdx

        val x0 = floor(fx).toInt().coerceIn(0, n - 1)
        val y0 = floor(fy).toInt().coerceIn(0, n - 1)
        val z0 = floor(fz).toInt().coerceIn(0, n - 1)
        val x1 = min(x0 + 1, n - 1)
        val y1 = min(y0 + 1, n - 1)
        val z1 = min(z0 + 1, n - 1)

        val tx = fx - x0
        val ty = fy - y0
        val tz = fz - z0

        val bytes = lut.rgbaBytes
        fun fetch(ix: Int, iy: Int, iz: Int, ch: Int): Float {
            val idx = ((iz * n + iy) * n + ix) * 4 + ch
            return (bytes[idx].toInt() and 0xFF) / 255f
        }

        val out = FloatArray(3)
        for (ch in 0..2) {
            val c000 = fetch(x0, y0, z0, ch)
            val c100 = fetch(x1, y0, z0, ch)
            val c010 = fetch(x0, y1, z0, ch)
            val c110 = fetch(x1, y1, z0, ch)
            val c001 = fetch(x0, y0, z1, ch)
            val c101 = fetch(x1, y0, z1, ch)
            val c011 = fetch(x0, y1, z1, ch)
            val c111 = fetch(x1, y1, z1, ch)

            val c00 = c000 + (c100 - c000) * tx
            val c10 = c010 + (c110 - c010) * tx
            val c01 = c001 + (c101 - c001) * tx
            val c11 = c011 + (c111 - c011) * tx

            val c0 = c00 + (c10 - c00) * ty
            val c1 = c01 + (c11 - c01) * ty

            out[ch] = (c0 + (c1 - c0) * tz).coerceIn(0f, 1f)
        }
        return out
    }

    private fun createKodak2383Lut(): CubeLutData = generate3DLut(
        id = "lut_kodak_2383",
        name = "Kodak 2383 Print",
        size = BUILT_IN_LUT_SIZE
    ) { r, g, b ->
        // Print film density curve: deep blacks, warm highlight rolloff, subtle cool shadow toe
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val sh = (1f - luma).coerceIn(0f, 1f).pow(2.0f)
        val hi = luma.coerceIn(0f, 1f).pow(1.8f)

        // Slight color crosstalk characteristic of 2383 print stock
        var ro = (1.06f * r - 0.03f * g - 0.02f * b).coerceIn(0f, 1f)
        var go = (-0.02f * r + 1.03f * g - 0.01f * b).coerceIn(0f, 1f)
        var bo = (-0.02f * r + 0.01f * g + 0.99f * b).coerceIn(0f, 1f)

        ro = (ro - sh * 0.024f + hi * 0.048f).coerceIn(0f, 1f)
        go = (go + sh * 0.006f + hi * 0.022f).coerceIn(0f, 1f)
        bo = (bo + sh * 0.032f - hi * 0.045f).coerceIn(0f, 1f)

        // Print S-curve contrast
        Triple(
            filmSCurve(ro, 0.55f),
            filmSCurve(go, 0.55f),
            filmSCurve(bo, 0.55f)
        )
    }

    private fun createArriRec709Lut(): CubeLutData = generate3DLut(
        id = "lut_arri_rec709",
        name = "ARRI LogC -> 709",
        size = BUILT_IN_LUT_SIZE
    ) { r, g, b ->
        // Clean cinema Rec.709 tone expansion with smooth highlight shoulder and natural skin tones
        fun expandLogTo709(v: Float): Float {
            val normalized = ((v - 0.07f) / 0.84f).coerceIn(0f, 1f)
            val s = normalized * normalized * (3f - 2f * normalized)
            val base = normalized * 0.42f + s * 0.58f
            // Soft shoulder rolloff above 0.82
            return if (base > 0.82f) {
                0.82f + (base - 0.82f) * 0.88f
            } else {
                base
            }.coerceIn(0f, 1f)
        }

        val ro = expandLogTo709(r)
        val go = expandLogTo709(g)
        val bo = expandLogTo709(b)

        val l = 0.2126f * ro + 0.7152f * go + 0.0722f * bo
        val sat = 1.12f
        val sr = (l + (ro - l) * sat).coerceIn(0f, 1f)
        val sg = (l + (go - l) * sat).coerceIn(0f, 1f)
        val sb = (l + (bo - l) * sat).coerceIn(0f, 1f)
        Triple(sr, sg, sb)
    }

    private fun createBlade2049Lut(): CubeLutData = generate3DLut(
        id = "lut_blade_2049",
        name = "Neo-Noir Teal/Amber",
        size = BUILT_IN_LUT_SIZE
    ) { r, g, b ->
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val sh = (1f - luma).coerceIn(0f, 1f).pow(1.7f)
        val mid = 1f - abs(luma * 2f - 1f)
        val hi = luma.coerceIn(0f, 1f).pow(1.6f)

        // Deep cyan/teal shadow bath + sodium-vapor amber highlights
        val ro = (r - sh * 0.068f - mid * 0.015f + hi * 0.095f).coerceIn(0f, 1f)
        val go = (g + sh * 0.022f + mid * 0.010f + hi * 0.036f).coerceIn(0f, 1f)
        val bo = (b + sh * 0.088f + mid * 0.022f - hi * 0.072f).coerceIn(0f, 1f)

        Triple(
            filmSCurve(ro, 0.45f),
            filmSCurve(go, 0.45f),
            filmSCurve(bo, 0.45f)
        )
    }

    private fun filmSCurve(v: Float, strength: Float): Float {
        val c = v.coerceIn(0f, 1f)
        val s = c * c * (3f - 2f * c)
        return (c + (s - c) * strength).coerceIn(0f, 1f)
    }

    private inline fun generate3DLut(
        id: String,
        name: String,
        size: Int,
        transform: (Float, Float, Float) -> Triple<Float, Float, Float>
    ): CubeLutData {
        val rgba = ByteArray(size * size * size * 4)
        val denom = max(size - 1, 1).toFloat()
        var idx = 0
        for (bi in 0 until size) {
            val b = bi / denom
            for (gi in 0 until size) {
                val g = gi / denom
                for (ri in 0 until size) {
                    val r = ri / denom
                    val (or, og, ob) = transform(r, g, b)
                    rgba[idx++] = (or.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = (og.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = (ob.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = 0xFF.toByte()
                }
            }
        }
        return CubeLutData(id = id, name = name, size = size, rgbaBytes = rgba)
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
