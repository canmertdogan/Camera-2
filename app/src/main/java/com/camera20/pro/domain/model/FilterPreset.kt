package com.camera20.pro.domain.model

/**
 * Fine-tunable image enhancement & film color grading parameters shared between the live
 * OpenGL ES 3.0 viewfinder shader and the full-resolution offline photo processor.
 */
data class ImageAdjustments(
    val magicEnhance: Float = 0.75f,
    val filterIntensity: Float = 1.0f,
    val clarity: Float = 0.30f,
    val shadows: Float = 0.25f,
    val highlights: Float = -0.25f,
    val contrast: Float = 0.10f,
    val saturation: Float = 0.08f,
    val vibrance: Float = 0.22f,
    val warmth: Float = 0.0f,
    val tint: Float = 0.0f,
    val denoise: Float = 0.45f,
    val sharpen: Float = 0.35f,
    val dehaze: Float = 0.15f,
    val vignette: Float = 0.15f,
    val grain: Float = 0.06f,
    val halation: Float = 0.0f,
    val anamorphicFlare: Float = 0.0f,
    val blackPoint: Float = 0.0f,
    val logProfile: Float = 0.0f,
    val liftR: Float = 0.0f,
    val liftG: Float = 0.0f,
    val liftB: Float = 0.0f,
    val gammaR: Float = 0.0f,
    val gammaG: Float = 0.0f,
    val gammaB: Float = 0.0f,
    val gainR: Float = 0.0f,
    val gainG: Float = 0.0f,
    val gainB: Float = 0.0f,
    val curveBlack: Float = 0.0f,
    val curveShadow: Float = 0.0f,
    val curveMid: Float = 0.0f,
    val curveHighlight: Float = 0.0f,
    val curveWhite: Float = 0.0f,
    val customLutId: String? = null,
    val customLutIntensity: Float = 0.85f
)

enum class FilterCategory(val label: String) {
    PRO_NEUTRAL("Pro"),
    FILM("Film"),
    CINEMA("Cinema"),
    MONO("Mono"),
    NIGHT("Night")
}

data class FilterPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val category: FilterCategory,
    val accentHex: Long,
    val shaderPresetIndex: Int,
    val defaultAdjustments: ImageAdjustments
)

object FilterCatalog {
    val presets: List<FilterPreset> = listOf(
        FilterPreset(
            id = "magic_hdr",
            name = "Magic HDR+",
            subtitle = "Sensor Rescue & Clarity",
            category = FilterCategory.PRO_NEUTRAL,
            accentHex = 0xFFF59E0B,
            shaderPresetIndex = 1,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.55f,
                clarity = 0.20f,
                shadows = 0.20f,
                highlights = -0.22f,
                contrast = 0.06f,
                saturation = 0.02f,
                vibrance = 0.12f,
                denoise = 0.42f,
                sharpen = 0.30f,
                dehaze = 0.10f,
                vignette = 0.06f,
                grain = 0.0f
            )
        ),
        FilterPreset(
            id = "pure_pro",
            name = "Pure Pro",
            subtitle = "True-to-Life Neutral",
            category = FilterCategory.PRO_NEUTRAL,
            accentHex = 0xFFE4E4E7,
            shaderPresetIndex = 0,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.35f,
                clarity = 0.15f,
                shadows = 0.10f,
                highlights = -0.10f,
                contrast = 0.05f,
                saturation = 0.0f,
                vibrance = 0.10f,
                denoise = 0.30f,
                sharpen = 0.25f,
                dehaze = 0.05f,
                vignette = 0.05f,
                grain = 0.0f
            )
        ),
        FilterPreset(
            id = "portra_400",
            name = "Portra 400",
            subtitle = "Creamy Skin & Film Warmth",
            category = FilterCategory.FILM,
            accentHex = 0xFFFB923C,
            shaderPresetIndex = 2,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.72f,
                clarity = 0.18f,
                shadows = 0.28f,
                highlights = -0.30f,
                contrast = 0.08f,
                saturation = -0.05f,
                vibrance = 0.20f,
                warmth = 0.16f,
                tint = 0.05f,
                denoise = 0.45f,
                sharpen = 0.28f,
                vignette = 0.18f,
                grain = 0.14f,
                halation = 0.12f
            )
        ),
        FilterPreset(
            id = "cine_teal",
            name = "CineTeal",
            subtitle = "Anamorphic Blockbuster",
            category = FilterCategory.CINEMA,
            accentHex = 0xFF22D3EE,
            shaderPresetIndex = 3,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.78f,
                clarity = 0.35f,
                shadows = 0.18f,
                highlights = -0.32f,
                contrast = 0.22f,
                saturation = 0.05f,
                vibrance = 0.25f,
                denoise = 0.48f,
                sharpen = 0.38f,
                dehaze = 0.20f,
                vignette = 0.28f,
                grain = 0.10f,
                halation = 0.18f
            )
        ),
        FilterPreset(
            id = "velvia_50",
            name = "Velvia 50",
            subtitle = "Rich Landscape Punch",
            category = FilterCategory.FILM,
            accentHex = 0xFF10B981,
            shaderPresetIndex = 4,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.80f,
                clarity = 0.42f,
                shadows = 0.15f,
                highlights = -0.25f,
                contrast = 0.24f,
                saturation = 0.22f,
                vibrance = 0.36f,
                denoise = 0.45f,
                sharpen = 0.45f,
                dehaze = 0.30f,
                vignette = 0.16f,
                grain = 0.06f
            )
        ),
        FilterPreset(
            id = "leica_mono",
            name = "Leica Mono",
            subtitle = "Silver Halide B&W",
            category = FilterCategory.MONO,
            accentHex = 0xFFA1A1AA,
            shaderPresetIndex = 5,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.82f,
                clarity = 0.50f,
                shadows = 0.12f,
                highlights = -0.22f,
                contrast = 0.32f,
                saturation = -1.0f,
                vibrance = 0.0f,
                denoise = 0.40f,
                sharpen = 0.48f,
                dehaze = 0.25f,
                vignette = 0.30f,
                grain = 0.22f
            )
        ),
        FilterPreset(
            id = "cyber_night",
            name = "Cyber Night",
            subtitle = "Low-Light Neon Rescue",
            category = FilterCategory.NIGHT,
            accentHex = 0xFFA855F7,
            shaderPresetIndex = 6,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.90f,
                clarity = 0.34f,
                shadows = 0.45f,
                highlights = -0.40f,
                contrast = 0.20f,
                saturation = 0.12f,
                vibrance = 0.34f,
                denoise = 0.72f,
                sharpen = 0.36f,
                dehaze = 0.26f,
                vignette = 0.25f,
                grain = 0.06f,
                halation = 0.35f
            )
        ),
        FilterPreset(
            id = "golden_hour",
            name = "Golden Hour",
            subtitle = "Amber Sunlit Glow",
            category = FilterCategory.FILM,
            accentHex = 0xFFFBBF24,
            shaderPresetIndex = 7,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.75f,
                clarity = 0.24f,
                shadows = 0.30f,
                highlights = -0.28f,
                contrast = 0.12f,
                saturation = 0.10f,
                vibrance = 0.28f,
                warmth = 0.32f,
                denoise = 0.45f,
                sharpen = 0.30f,
                vignette = 0.20f,
                grain = 0.08f,
                halation = 0.25f
            )
        ),
        FilterPreset(
            id = "matte_vintage",
            name = "Matte 1978",
            subtitle = "Faded Kodak Archive",
            category = FilterCategory.FILM,
            accentHex = 0xFFD97706,
            shaderPresetIndex = 8,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.65f,
                clarity = 0.14f,
                shadows = 0.32f,
                highlights = -0.35f,
                contrast = -0.05f,
                saturation = -0.14f,
                vibrance = 0.15f,
                warmth = 0.22f,
                denoise = 0.42f,
                sharpen = 0.24f,
                vignette = 0.32f,
                grain = 0.26f,
                halation = 0.16f
            )
        ),
        FilterPreset(
            id = "tokyo_neon",
            name = "Tokyo 800T",
            subtitle = "Cinestill Halation Look",
            category = FilterCategory.NIGHT,
            accentHex = 0xFFF43F5E,
            shaderPresetIndex = 9,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.84f,
                clarity = 0.32f,
                shadows = 0.36f,
                highlights = -0.38f,
                contrast = 0.18f,
                saturation = 0.14f,
                vibrance = 0.30f,
                warmth = -0.12f,
                denoise = 0.65f,
                sharpen = 0.34f,
                dehaze = 0.20f,
                vignette = 0.24f,
                grain = 0.16f,
                halation = 0.45f
            )
        ),
        FilterPreset(
            id = "gold_200",
            name = "Gold 200",
            subtitle = "Sunny Kodak Nostalgia",
            category = FilterCategory.FILM,
            accentHex = 0xFFEAB308,
            shaderPresetIndex = 10,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.76f,
                clarity = 0.20f,
                shadows = 0.26f,
                highlights = -0.26f,
                contrast = 0.10f,
                saturation = 0.12f,
                vibrance = 0.26f,
                warmth = 0.26f,
                denoise = 0.44f,
                sharpen = 0.30f,
                vignette = 0.16f,
                grain = 0.14f,
                halation = 0.14f
            )
        ),
        FilterPreset(
            id = "classic_chrome",
            name = "Classic Chrome",
            subtitle = "Documentary Film Contrast",
            category = FilterCategory.FILM,
            accentHex = 0xFF64748B,
            shaderPresetIndex = 11,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.78f,
                clarity = 0.34f,
                shadows = 0.18f,
                highlights = -0.32f,
                contrast = 0.24f,
                saturation = -0.14f,
                vibrance = 0.14f,
                denoise = 0.42f,
                sharpen = 0.38f,
                dehaze = 0.20f,
                vignette = 0.22f,
                grain = 0.12f,
                blackPoint = 0.05f
            )
        ),
        FilterPreset(
            id = "hasselblad_hn",
            name = "Hasselblad HN",
            subtitle = "Medium Format Natural Color",
            category = FilterCategory.PRO_NEUTRAL,
            accentHex = 0xFFFB7185,
            shaderPresetIndex = 12,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.74f,
                clarity = 0.28f,
                shadows = 0.28f,
                highlights = -0.34f,
                contrast = 0.12f,
                saturation = 0.04f,
                vibrance = 0.24f,
                denoise = 0.40f,
                sharpen = 0.34f,
                dehaze = 0.14f,
                vignette = 0.12f,
                grain = 0.03f
            )
        ),
        FilterPreset(
            id = "anamorphic_scifi",
            name = "Anamorphic 2.39",
            subtitle = "Cinema Streak & Cobalt",
            category = FilterCategory.CINEMA,
            accentHex = 0xFF38BDF8,
            shaderPresetIndex = 13,
            defaultAdjustments = ImageAdjustments(
                magicEnhance = 0.82f,
                clarity = 0.36f,
                shadows = 0.24f,
                highlights = -0.36f,
                contrast = 0.26f,
                saturation = 0.08f,
                vibrance = 0.26f,
                warmth = -0.10f,
                denoise = 0.50f,
                sharpen = 0.38f,
                dehaze = 0.22f,
                vignette = 0.30f,
                grain = 0.10f,
                halation = 0.14f,
                anamorphicFlare = 0.65f,
                blackPoint = 0.04f
            )
        )
    )

    fun byId(id: String): FilterPreset =
        presets.firstOrNull { it.id == id } ?: presets.first()
}
