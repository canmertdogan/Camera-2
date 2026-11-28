package com.camera20.pro.graphics

/**
 * Shared OpenGL ES 3.0 vertex and fragment shaders used identically by both the live
 * SurfaceTexture viewfinder ([ProCameraGLRenderer]) and the full-resolution offscreen
 * photo exporter ([FullResOffscreenRenderer]) for 100% WYSIWYG computational rendering.
 */
object GlslShaders {

    const val U_TEXTURE = "uTexture"
    const val U_TEX_MATRIX = "uTexMatrix"
    const val U_SCREEN_OFFSET = "uScreenOffset"
    const val U_SCREEN_SCALE = "uScreenScale"
    const val U_TEXEL_SIZE = "uTexelSize"
    const val U_MAGIC_ENHANCE = "uMagicEnhance"
    const val U_CLARITY = "uClarity"
    const val U_SHADOWS = "uShadows"
    const val U_HIGHLIGHTS = "uHighlights"
    const val U_CONTRAST = "uContrast"
    const val U_SATURATION = "uSaturation"
    const val U_VIBRANCE = "uVibrance"
    const val U_WARMTH = "uWarmth"
    const val U_TINT = "uTint"
    const val U_DENOISE = "uDenoise"
    const val U_SHARPEN = "uSharpen"
    const val U_DEHAZE = "uDehaze"
    const val U_VIGNETTE = "uVignette"
    const val U_GRAIN = "uGrain"
    const val U_HALATION = "uHalation"
    const val U_ANAMORPHIC_FLARE = "uAnamorphicFlare"
    const val U_BLACK_POINT = "uBlackPoint"
    const val U_LOG_PROFILE = "uLogProfile"
    const val U_LIFT_RGB = "uLiftRgb"
    const val U_GAMMA_RGB = "uGammaRgb"
    const val U_GAIN_RGB = "uGainRgb"
    const val U_CURVE_BLACK = "uCurveBlack"
    const val U_CURVE_SHADOW = "uCurveShadow"
    const val U_CURVE_MID = "uCurveMid"
    const val U_CURVE_HIGHLIGHT = "uCurveHighlight"
    const val U_CURVE_WHITE = "uCurveWhite"
    const val U_LUT_TEXTURE = "uLutTexture"
    const val U_LUT_ENABLED = "uLutEnabled"
    const val U_LUT_INTENSITY = "uLutIntensity"
    const val U_PRESET_INDEX = "uPresetIndex"
    const val U_FILTER_INTENSITY = "uFilterIntensity"
    const val U_PORTRAIT_BOKEH = "uPortraitBokeh"
    const val U_TIME = "uTime"
    const val U_SPLIT_POSITION = "uSplitPosition"
    const val U_PEAKING_ENABLED = "uPeakingEnabled"
    const val U_PEAKING_COLOR = "uPeakingColor"
    const val U_ZEBRA_ENABLED = "uZebraEnabled"
    const val U_FALSE_COLOR_ENABLED = "uFalseColorEnabled"

    val VERTEX_SHADER: String = """#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec2 aTexCoord;

uniform mat4 uTexMatrix;
uniform vec2 uScreenOffset;
uniform vec2 uScreenScale;

out vec2 vTexCoord;
out vec2 vScreenCoord;

void main() {
    gl_Position = aPosition;
    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
    vScreenCoord = uScreenOffset + aTexCoord * uScreenScale;
}
""".trimStart()

    private val SHARED_FRAGMENT_BODY: String = """
in vec2 vTexCoord;
in vec2 vScreenCoord;

uniform vec2 uTexelSize;

uniform float uMagicEnhance;
uniform float uClarity;
uniform float uShadows;
uniform float uHighlights;
uniform float uContrast;
uniform float uSaturation;
uniform float uVibrance;
uniform float uWarmth;
uniform float uTint;
uniform float uDenoise;
uniform float uSharpen;
uniform float uDehaze;
uniform float uVignette;
uniform float uGrain;
uniform float uHalation;
uniform float uAnamorphicFlare;
uniform float uBlackPoint;
uniform float uLogProfile;
uniform vec3 uLiftRgb;
uniform vec3 uGammaRgb;
uniform vec3 uGainRgb;
uniform float uCurveBlack;
uniform float uCurveShadow;
uniform float uCurveMid;
uniform float uCurveHighlight;
uniform float uCurveWhite;
uniform mediump sampler3D uLutTexture;
uniform int uLutEnabled;
uniform float uLutIntensity;

uniform int uPresetIndex;
uniform float uFilterIntensity;
uniform float uPortraitBokeh;
uniform float uTime;

uniform float uSplitPosition;
uniform int uPeakingEnabled;
uniform vec3 uPeakingColor;
uniform int uZebraEnabled;
uniform int uFalseColorEnabled;

out vec4 fragColor;

float calcLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float evalToneCurveBand(float x) {
    float invTwoSigmaSq = 1.0 / (2.0 * 0.14 * 0.14);
    float d0 = x - 0.0;
    float d1 = x - 0.25;
    float d2 = x - 0.50;
    float d3 = x - 0.75;
    float d4 = x - 1.0;

    float w0 = exp(-d0 * d0 * invTwoSigmaSq);
    float w1 = exp(-d1 * d1 * invTwoSigmaSq);
    float w2 = exp(-d2 * d2 * invTwoSigmaSq);
    float w3 = exp(-d3 * d3 * invTwoSigmaSq);
    float w4 = exp(-d4 * d4 * invTwoSigmaSq);

    float wSum = max(w0 + w1 + w2 + w3 + w4, 1e-4);
    float delta = (w0 * uCurveBlack + w1 * uCurveShadow + w2 * uCurveMid +
                   w3 * uCurveHighlight + w4 * uCurveWhite) / wSum;
    return clamp(x + delta * 0.35, 0.0, 1.0);
}

vec3 applyToneCurve(vec3 c) {
    float curveSum = abs(uCurveBlack) + abs(uCurveShadow) + abs(uCurveMid) +
                     abs(uCurveHighlight) + abs(uCurveWhite);
    if (curveSum <= 0.001) return c;
    return vec3(
        evalToneCurveBand(c.r),
        evalToneCurveBand(c.g),
        evalToneCurveBand(c.b)
    );
}

vec3 applyColorWheels(vec3 c) {
    float wheelSum = dot(abs(uLiftRgb), vec3(1.0)) +
                     dot(abs(uGammaRgb), vec3(1.0)) +
                     dot(abs(uGainRgb), vec3(1.0));
    if (wheelSum <= 0.001) return c;
    float l = calcLuma(c);
    float wLift = pow(clamp(1.0 - l, 0.0, 1.0), 1.8);
    float wGamma = max(0.0, 1.0 - abs(l * 2.0 - 1.0));
    float wGain = pow(clamp(l, 0.0, 1.0), 1.8);
    vec3 res = c + uLiftRgb * wLift * 0.32 + uGammaRgb * wGamma * 0.30 + uGainRgb * wGain * 0.32;
    return clamp(res, 0.0, 1.0);
}

vec3 applyLogProfile(vec3 c, float strength) {
    if (strength <= 0.005) return c;
    vec3 safeC = clamp(c, 0.0, 1.0);
    // Log-C-like toe + highlight compression mapping [0, 1] -> [0.09, 0.89]
    vec3 logEncoded = vec3(0.09) + 0.80 * (log2(vec3(1.0) + safeC * 15.0) / 4.0);
    float logLuma = calcLuma(logEncoded);
    vec3 flatLog = mix(vec3(logLuma), clamp(logEncoded, 0.0, 1.0), 0.72);
    return mix(c, flatLog, clamp(strength, 0.0, 1.0));
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 acesFilmic(vec3 x) {
    float a = 2.51;
    float b = 0.03;
    float c = 2.43;
    float d = 0.59;
    float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

vec3 preserveChromaLuma(vec3 rgb, float targetLuma) {
    float curLuma = calcLuma(rgb);
    float safeLuma = max(curLuma, 0.04);
    float delta = targetLuma - curLuma;
    float ratio = clamp(targetLuma / safeLuma, 0.35, 2.05);
    vec3 multScaled = rgb * ratio;
    vec3 lumaShift = clamp(rgb + vec3(delta), 0.0, 1.0);
    // Keep true hue on moderate adjustments, and blend toward neutral fill in deep shadows
    // so dark scenes/monitors never blow out into oversaturated blue, orange halos, or green specks.
    float shadowFade = smoothstep(0.03, 0.24, curLuma);
    float ratioDamp = 1.0 - smoothstep(1.12, 1.95, ratio) * 0.68;
    float chromaMix = clamp(shadowFade * ratioDamp, 0.22, 1.0);
    vec3 scaled = mix(lumaShift, multScaled, chromaMix);
    float residual = targetLuma - calcLuma(scaled);
    scaled = mix(scaled, scaled + vec3(residual), 0.65);
    float maxComp = max(max(scaled.r, scaled.g), scaled.b);
    if (maxComp > 1.0) {
        scaled = mix(scaled, vec3(clamp(targetLuma, 0.0, 1.0)), clamp((maxComp - 1.0) * 0.72, 0.0, 1.0));
    }
    return clamp(scaled, 0.0, 1.0);
}

vec3 applySmartVibrance(vec3 c, float vibrance, float saturation) {
    float luma = calcLuma(c);
    float maxC = max(max(c.r, c.g), c.b);
    float minC = min(min(c.r, c.g), c.b);
    float sat = maxC - minC;

    // Protect warm orange/peach skin-tone hues and already vivid blues/greens from oversaturation
    float skinMask = clamp(1.0 - abs(c.r - c.g * 1.18) * 3.0, 0.0, 1.0) *
                     smoothstep(0.02, 0.22, c.r - c.b);
    float vibWeight = (1.0 - sat) * (1.0 - 0.55 * skinMask);
    float satFactor = clamp(1.0 + saturation + vibrance * vibWeight, 0.0, 1.85);
    return clamp(mix(vec3(luma), c, satFactor), 0.0, 1.0);
}

vec3 applyPresetGrading(vec3 c, int presetIdx) {
    float l = calcLuma(c);
    float shadowW = pow(clamp(1.0 - l, 0.0, 1.0), 1.8);
    float midW = 1.0 - abs(l * 2.0 - 1.0);
    float highW = pow(clamp(l, 0.0, 1.0), 1.8);

    if (presetIdx == 0) {
        // 0: Pure Pro - clean neutral ACES rolloff
        vec3 film = acesFilmic(c * 1.03);
        return mix(c, film, 0.28);
    } else if (presetIdx == 1) {
        // 1: Magic HDR+ - clean natural dynamic range & crisp balanced punch without hue distortion
        vec3 lifted = c + shadowW * vec3(0.008, 0.009, 0.010);
        vec3 rolled = mix(lifted, acesFilmic(lifted * 1.05), 0.36);
        return clamp(mix(vec3(calcLuma(rolled)), rolled, 1.02), 0.0, 1.0);
    } else if (presetIdx == 2) {
        // 2: Portra 400 - creamy highlights, warm peach skin, lifted warm shadows
        vec3 g = c;
        g += shadowW * vec3(0.030, 0.022, 0.010);
        g += midW * vec3(0.032, 0.014, -0.012);
        g = mix(g, vec3(0.97, 0.94, 0.89), highW * 0.14);
        g = clamp(g * vec3(1.02, 1.00, 0.96), 0.0, 1.0);
        return smoothstep(vec3(-0.02), vec3(1.01), g);
    } else if (presetIdx == 3) {
        // 3: CineTeal & Orange - cool teal shadows, warm amber highlights
        vec3 g = c;
        g += shadowW * vec3(-0.045, 0.024, 0.068);
        g += highW * vec3(0.075, 0.024, -0.055);
        g = (g - 0.5) * 1.14 + 0.5;
        return clamp(acesFilmic(max(g, 0.0) * 1.06), 0.0, 1.0);
    } else if (presetIdx == 4) {
        // 4: Velvia 50 - deep slide-film saturation & punchy blacks
        mat3 velviaMat = mat3(
            1.16, -0.07, -0.04,
            -0.06, 1.18, -0.06,
            -0.05, -0.04, 1.16
        );
        vec3 g = clamp(velviaMat * c, 0.0, 1.0);
        g = pow(max(g, 1e-4), vec3(1.07));
        g -= shadowW * vec3(0.018);
        return clamp(g, 0.0, 1.0);
    } else if (presetIdx == 5) {
        // 5: Leica Mono - silver-halide B&W with subtle red-filter sky drama
        float skyBoost = clamp(c.b - max(c.r, c.g), 0.0, 1.0);
        float mono = dot(c, vec3(0.299, 0.587, 0.114)) - skyBoost * 0.18;
        mono = clamp(mono, 0.0, 1.0);
        // Silver-halide S-curve
        float sCurve = mono * mono * (3.0 - 2.0 * mono);
        float bw = mix(mono, sCurve, 0.62);
        return clamp(vec3(bw) * vec3(1.00, 0.995, 0.985), 0.0, 1.0);
    } else if (presetIdx == 6) {
        // 6: Cyber Night - cool shadow tint, magenta/cyan neon lift, clean blacks
        vec3 g = c;
        g += shadowW * vec3(-0.025, 0.012, 0.062);
        g += midW * vec3(0.032, -0.015, 0.045);
        g += highW * vec3(0.02, 0.045, 0.055);
        g = pow(max(g, 1e-4), vec3(1.04));
        return clamp(g, 0.0, 1.0);
    } else if (presetIdx == 7) {
        // 7: Golden Hour - warm sunlit midtones/highlights, soft amber glow
        vec3 g = c;
        g += shadowW * vec3(0.028, 0.014, -0.010);
        g += midW * vec3(0.055, 0.028, -0.035);
        g += highW * vec3(0.070, 0.036, -0.042);
        return clamp(g, 0.0, 1.0);
    } else if (presetIdx == 8) {
        // 8: Matte 1978 - lifted matte blacks, warm faded Kodak archive curve
        vec3 g = mix(vec3(calcLuma(c)), c, 0.84);
        g = g * 0.88 + vec3(0.052, 0.044, 0.038);
        g += midW * vec3(0.022, 0.012, -0.015);
        return clamp(g, 0.04, 0.94);
    } else if (presetIdx == 9) {
        // 9: Tokyo 800T - tungsten cool shadows, vibrant neon reds & cyans
        vec3 g = c;
        g += shadowW * vec3(-0.042, 0.014, 0.072);
        float redNeon = smoothstep(0.45, 0.9, c.r - c.g);
        float cyanNeon = smoothstep(0.35, 0.85, min(c.g, c.b) - c.r);
        g += redNeon * vec3(0.08, -0.01, 0.02) + cyanNeon * vec3(-0.02, 0.05, 0.08);
        return clamp(acesFilmic(max(g, 0.0) * 1.08), 0.0, 1.0);
    } else if (presetIdx == 10) {
        // 10: Gold 200 - Kodak sunny golden warmth, lush yellows/greens, gentle shadow rolloff
        vec3 g = c;
        g += shadowW * vec3(0.024, 0.018, 0.004);
        g += midW * vec3(0.036, 0.026, -0.018);
        g += highW * vec3(0.048, 0.032, -0.028);
        float greenMask = smoothstep(0.02, 0.25, g.g - max(g.r, g.b) * 0.88);
        g += greenMask * vec3(0.012, 0.030, -0.014);
        g = clamp(g * vec3(1.03, 1.015, 0.95), 0.0, 1.0);
        return mix(g, acesFilmic(g * 1.05), 0.28);
    } else if (presetIdx == 11) {
        // 11: Classic Chrome - documentary muted greens, deep rich shadows, restrained saturation, crisp midtones
        float clLuma = calcLuma(c);
        vec3 g = mix(vec3(clLuma), c, 0.82);
        float greenDom = clamp(g.g - (g.r * 0.5 + g.b * 0.5), 0.0, 1.0);
        g += greenDom * vec3(0.025, -0.045, 0.015);
        g -= shadowW * vec3(0.026, 0.020, 0.010);
        g += midW * vec3(0.010, 0.008, 0.004);
        g = (g - 0.5) * 1.12 + 0.5;
        return clamp(acesFilmic(max(g, 0.0) * 1.04), 0.0, 1.0);
    } else if (presetIdx == 12) {
        // 12: Hasselblad HN - medium-format natural color science, creamy highlight rolloff, accurate warm skin tones
        vec3 g = c;
        mat3 hnss = mat3(
            1.04, -0.02, -0.01,
            -0.01, 1.02, -0.01,
            -0.02, 0.01, 1.02
        );
        g = clamp(hnss * g, 0.0, 1.0);
        float skin = clamp(1.0 - abs(g.r - g.g * 1.16) * 2.8, 0.0, 1.0) *
                     smoothstep(0.02, 0.20, g.r - g.b);
        g += skin * vec3(0.022, 0.010, -0.006);
        vec3 rolled = mix(g, acesFilmic(g * 1.06), 0.42 + highW * 0.28);
        return clamp(rolled, 0.0, 1.0);
    } else if (presetIdx == 13) {
        // 13: Anamorphic 2.39 - deep cobalt-indigo shadows, warm tungsten highlights, cinema S-curve
        vec3 g = c;
        g += shadowW * vec3(-0.040, -0.005, 0.085);
        g += midW * vec3(-0.008, 0.004, 0.016);
        g += highW * vec3(0.075, 0.032, -0.048);
        vec3 clampedG = clamp(g, 0.0, 1.0);
        vec3 sCurve = clampedG * clampedG * (3.0 - 2.0 * clampedG);
        g = mix(clampedG, sCurve, 0.36);
        return clamp(acesFilmic(max(g, 0.0) * 1.08), 0.0, 1.0);
    } else {
        return c;
    }
}

void main() {
    vec2 px = uTexelSize;

    // Sample center + 3x3 neighborhood
    vec3 c0 = texture(uTexture, vTexCoord).rgb;
    vec3 cN  = texture(uTexture, vTexCoord + vec2(0.0, -px.y)).rgb;
    vec3 cS  = texture(uTexture, vTexCoord + vec2(0.0,  px.y)).rgb;
    vec3 cW  = texture(uTexture, vTexCoord + vec2(-px.x, 0.0)).rgb;
    vec3 cE  = texture(uTexture, vTexCoord + vec2( px.x, 0.0)).rgb;
    vec3 cNW = texture(uTexture, vTexCoord + vec2(-px.x, -px.y)).rgb;
    vec3 cNE = texture(uTexture, vTexCoord + vec2( px.x, -px.y)).rgb;
    vec3 cSW = texture(uTexture, vTexCoord + vec2(-px.x,  px.y)).rgb;
    vec3 cSE = texture(uTexture, vTexCoord + vec2( px.x,  px.y)).rgb;

    // Portrait soft radial edge bokeh
    vec3 baseSample = c0;
    if (uPortraitBokeh > 0.005) {
        float distCenter = length((vScreenCoord - vec2(0.5)) * vec2(1.0, 1.15));
        float bokehMask = smoothstep(0.20, 0.72, distCenter) * uPortraitBokeh;
        if (bokehMask > 0.01) {
            float rad = bokehMask * 7.5;
            vec3 bSum = c0;
            bSum += texture(uTexture, vTexCoord + px * vec2( 1.0,  0.0) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2(-1.0,  0.0) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2( 0.0,  1.0) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2( 0.0, -1.0) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2( 0.707,  0.707) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2(-0.707,  0.707) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2( 0.707, -0.707) * rad).rgb;
            bSum += texture(uTexture, vTexCoord + px * vec2(-0.707, -0.707) * rad).rgb;
            vec3 blurred = bSum / 9.0;
            baseSample = mix(c0, blurred, clamp(bokehMask * 1.15, 0.0, 1.0));
        }
    }

    // 1. Edge-aware bilateral smoothing (cleans shadow/midtone noise, preserves crisp edges)
    float baseLuma = calcLuma(baseSample);
    float rangeSigma = mix(0.012, 0.095, clamp(uDenoise, 0.0, 1.0)) * (1.25 - 0.55 * baseLuma);
    float invTwoSigmaSq = 1.0 / max(2.0 * rangeSigma * rangeSigma, 1e-5);

    vec3 denoiseAccum = baseSample;
    float weightAccum = 1.0;

    vec3 nSamples[8];
    nSamples[0] = cN; nSamples[1] = cS; nSamples[2] = cW; nSamples[3] = cE;
    nSamples[4] = cNW; nSamples[5] = cNE; nSamples[6] = cSW; nSamples[7] = cSE;

    for (int i = 0; i < 8; i++) {
        vec3 d = nSamples[i] - baseSample;
        float distSq = dot(d, d);
        float w = exp(-distSq * invTwoSigmaSq);
        denoiseAccum += nSamples[i] * w;
        weightAccum += w;
    }
    vec3 clean = mix(baseSample, denoiseAccum / weightAccum, clamp(uDenoise * 0.92, 0.0, 1.0));

    // 2. Multi-scale Local Contrast / Micro-Contrast (pseudo-CLAHE Magic Enhance + Clarity)
    vec3 w1 = texture(uTexture, vTexCoord + vec2(-3.5 * px.x, -3.5 * px.y)).rgb;
    vec3 w2 = texture(uTexture, vTexCoord + vec2( 3.5 * px.x, -3.5 * px.y)).rgb;
    vec3 w3 = texture(uTexture, vTexCoord + vec2(-3.5 * px.x,  3.5 * px.y)).rgb;
    vec3 w4 = texture(uTexture, vTexCoord + vec2( 3.5 * px.x,  3.5 * px.y)).rgb;
    vec3 w5 = texture(uTexture, vTexCoord + vec2( 0.0, -7.5 * px.y)).rgb;
    vec3 w6 = texture(uTexture, vTexCoord + vec2( 0.0,  7.5 * px.y)).rgb;
    vec3 w7 = texture(uTexture, vTexCoord + vec2(-7.5 * px.x,  0.0)).rgb;
    vec3 w8 = texture(uTexture, vTexCoord + vec2( 7.5 * px.x,  0.0)).rgb;

    float localLuma = (
        calcLuma(cN + cS + cW + cE) * 0.25 +
        calcLuma(w1 + w2 + w3 + w4) * 0.25 +
        calcLuma(w5 + w6 + w7 + w8) * 0.25
    ) / 3.0;

    float cleanLuma = calcLuma(clean);
    float rawMicro = cleanLuma - localLuma;
    // Softly compress large luminance jumps & roll off at extreme contrast borders to prevent halos
    float edgeDamp = 1.0 - smoothstep(0.12, 0.34, abs(rawMicro)) * 0.65;
    float microDetail = (rawMicro / (1.0 + abs(rawMicro) * 6.5)) * edgeDamp;
    float microStrength = clamp(uMagicEnhance * 0.36 + uClarity * 0.38, -0.35, 0.72);
    float midProtect = 1.0 - pow(abs(cleanLuma * 2.0 - 1.0), 2.0) * 0.45;
    float enhancedLuma = clamp(cleanLuma + microDetail * microStrength * midProtect, 0.0, 1.0);

    // 3. Dark-channel-safe Dehaze + Natural Filmic Shadow Lift & Highlight Rolloff
    float dehazeAmt = clamp(uDehaze, 0.0, 1.0) * 0.08;
    float minChan = min(min(clean.r, clean.g), clean.b);
    vec3 dehazed = clamp(
        (clean - vec3(minChan * dehazeAmt * 0.65)) / max(1.0 - dehazeAmt * 0.50, 0.5),
        0.0,
        1.0
    );
    float dhLuma = calcLuma(dehazed);
    float combinedLuma = mix(enhancedLuma, clamp(enhancedLuma + (dhLuma - cleanLuma), 0.0, 1.0), 0.85);

    float shadowLift = uShadows * 0.26 + uMagicEnhance * 0.08;
    float highRoll = uHighlights * 0.26 - uMagicEnhance * 0.05;
    float shMask = pow(clamp(1.0 - combinedLuma, 0.0, 1.0), 2.2);
    float hiMask = pow(clamp(combinedLuma, 0.0, 1.0), 2.0);
    float tonedLuma = clamp(combinedLuma + shMask * shadowLift + hiMask * highRoll, 0.0, 1.0);

    vec3 color = preserveChromaLuma(dehazed, tonedLuma);

    // 4. Luminance-masked & dynamic-range-gated edge sharpening (prevents dark shadow/clipped edge artifacts)
    float lN = calcLuma(cN);
    float lS = calcLuma(cS);
    float lW = calcLuma(cW);
    float lE = calcLuma(cE);
    float lNW = calcLuma(cNW);
    float lNE = calcLuma(cNE);
    float lSW = calcLuma(cSW);
    float lSE = calcLuma(cSE);

    float gx = (lNE + 2.0 * lE + lSE) - (lNW + 2.0 * lW + lSW);
    float gy = (lSW + 2.0 * lS + lSE) - (lNW + 2.0 * lN + lNE);
    float edgeMag = sqrt(gx * gx + gy * gy);

    float avgNeighborLuma = (lN + lS + lW + lE) * 0.25;
    float sharpHighPass = clamp(baseLuma - avgNeighborLuma, -0.09, 0.09);
    float sharpLumaGate = smoothstep(0.05, 0.16, baseLuma) * (1.0 - smoothstep(0.84, 0.97, baseLuma));
    float sharpMask = smoothstep(0.04, 0.20, edgeMag) * sharpLumaGate;
    color = clamp(color + vec3(sharpHighPass * sharpMask * uSharpen * 0.85), 0.0, 1.0);

    // 5. Warmth, Tint, Contrast & Smart Vibrance
    vec3 wbMult = vec3(
        1.0 + uWarmth * 0.18 + uTint * 0.07,
        1.0 + uWarmth * 0.02 - uTint * 0.14,
        1.0 - uWarmth * 0.20 + uTint * 0.07
    );
    color = clamp(color * wbMult, 0.0, 1.0);

    float contrastFactor = 1.0 + uContrast * 0.55;
    color = clamp((color - 0.5) * contrastFactor + 0.5, 0.0, 1.0);
    color = applySmartVibrance(color, uVibrance + uMagicEnhance * 0.05, uSaturation);

    // 6. Preset Color Grading (14 flagship presets)
    vec3 graded = applyPresetGrading(color, uPresetIndex);
    color = mix(color, graded, clamp(uFilterIntensity, 0.0, 1.0));

    // 6a. 5-Band Tone Curve & 3-Way Color Wheels
    color = applyToneCurve(color);
    color = applyColorWheels(color);

    // 6b. 3D .cube LUT Grading
    if (uLutEnabled > 0 && uLutIntensity > 0.001) {
        vec3 lutSize = vec3(textureSize(uLutTexture, 0));
        vec3 lutCoord = (clamp(color, 0.0, 1.0) * (lutSize - 1.0) + 0.5) / max(lutSize, vec3(1.0));
        vec3 lutColor = texture(uLutTexture, lutCoord).rgb;
        color = mix(color, lutColor, clamp(uLutIntensity, 0.0, 1.0));
    }

    // 6c. Cinema Log Profile compression
    color = applyLogProfile(color, uLogProfile);

    // 6d. Black Point / Matte Fade
    if (uBlackPoint > 0.001) {
        color = clamp((color - uBlackPoint) / max(1.0 - uBlackPoint, 0.5), 0.0, 1.0);
    } else if (uBlackPoint < -0.001) {
        float lift = clamp(-uBlackPoint, 0.0, 0.5);
        color = clamp(color * (1.0 - lift) + lift, 0.0, 1.0);
    }

    // 7. Halation (warm red-orange optical bloom around specular highlights)
    if (uHalation > 0.005) {
        float hGlow = 0.0;
        hGlow += max(calcLuma(w1) - 0.78, 0.0);
        hGlow += max(calcLuma(w2) - 0.78, 0.0);
        hGlow += max(calcLuma(w3) - 0.78, 0.0);
        hGlow += max(calcLuma(w4) - 0.78, 0.0);
        hGlow += max(calcLuma(w5) - 0.78, 0.0);
        hGlow += max(calcLuma(w6) - 0.78, 0.0);
        hGlow += max(calcLuma(w7) - 0.78, 0.0);
        hGlow += max(calcLuma(w8) - 0.78, 0.0);
        float bloom = hGlow * 0.25 * uHalation;
        color = clamp(color + vec3(1.0, 0.34, 0.11) * bloom, 0.0, 1.0);
    }

    // 7b. Anamorphic Streak Flare (horizontal cyan-blue / amber streak around specular highlights)
    if (uAnamorphicFlare > 0.005) {
        float streakOffsets[4];
        streakOffsets[0] = 6.0;
        streakOffsets[1] = 14.0;
        streakOffsets[2] = 24.0;
        streakOffsets[3] = 38.0;

        float streakWeights[4];
        streakWeights[0] = 0.42;
        streakWeights[1] = 0.28;
        streakWeights[2] = 0.18;
        streakWeights[3] = 0.12;

        vec3 streakAccum = vec3(0.0);
        for (int i = 0; i < 4; i++) {
            float dx = streakOffsets[i] * px.x;
            vec3 sL = texture(uTexture, vTexCoord - vec2(dx, 0.0)).rgb;
            vec3 sR = texture(uTexture, vTexCoord + vec2(dx, 0.0)).rgb;
            float lL = max(calcLuma(sL) - 0.82, 0.0) / 0.18;
            float lR = max(calcLuma(sR) - 0.82, 0.0) / 0.18;
            vec3 tintL = mix(vec3(0.20, 0.72, 1.00), vec3(1.00, 0.68, 0.28), clamp(sL.r - sL.b, 0.0, 0.45));
            vec3 tintR = mix(vec3(0.20, 0.72, 1.00), vec3(1.00, 0.68, 0.28), clamp(sR.r - sR.b, 0.0, 0.45));
            streakAccum += (lL * tintL + lR * tintR) * streakWeights[i];
        }
        color = clamp(color + streakAccum * uAnamorphicFlare * 0.55, 0.0, 1.0);
    }

    // 8. Luminance-weighted organic film grain
    if (uGrain > 0.005) {
        vec2 grainCoord = floor(vScreenCoord * vec2(1280.0, 960.0));
        float n = hash12(grainCoord + fract(uTime * 17.31) * 100.0) - 0.5;
        float curL = calcLuma(color);
        float grainWeight = (1.0 - abs(curL * 2.0 - 1.0) * 0.48) * uGrain * 0.18;
        color = clamp(color + vec3(n * grainWeight), 0.0, 1.0);
    }

    // 9. Optical Vignette
    if (uVignette > 0.005) {
        float d = length(vScreenCoord - vec2(0.5));
        float vig = smoothstep(0.38, 0.92, d) * uVignette * 0.68;
        color *= clamp(1.0 - vig, 0.15, 1.0);
    }

    // 10. Before/After Split Compare
    if (vScreenCoord.x > uSplitPosition) {
        color = c0;
    }
    if (uSplitPosition < 0.998 && abs(vScreenCoord.x - uSplitPosition) < 0.0022) {
        color = mix(color, vec3(0.98, 0.88, 0.68), 0.90);
    }

    // 11. Pro HUD Overlays: Cinema IRE False Color, Focus Peaking & Highlight Zebras
    if (uFalseColorEnabled > 0) {
        float fcLuma = calcLuma(color);
        if (fcLuma < 0.04) {
            color = vec3(0.36, 0.04, 0.56);       // Deep Purple (crushed blacks)
        } else if (fcLuma < 0.14) {
            color = vec3(0.10, 0.28, 0.92);       // Royal Blue (deep shadows)
        } else if (fcLuma < 0.34) {
            color = vec3(0.06, 0.72, 0.82);       // Teal/Cyan (dark midtones)
        } else if (fcLuma < 0.42) {
            color = vec3(fcLuma);                 // Neutral Gray
        } else if (fcLuma < 0.52) {
            color = vec3(0.10, 0.82, 0.38);       // Emerald Green (18% middle gray)
        } else if (fcLuma < 0.64) {
            color = vec3(0.98, 0.50, 0.68);       // Warm Pink (skin tone zone)
        } else if (fcLuma < 0.84) {
            color = vec3(fcLuma);                 // Neutral Light Gray
        } else if (fcLuma < 0.95) {
            color = vec3(0.98, 0.78, 0.08);       // Amber/Yellow (highlight warning)
        } else {
            color = vec3(0.96, 0.10, 0.14);       // Bright Crimson Red (clipped highlights)
        }
    }

    if (uPeakingEnabled > 0) {
        float peakMask = smoothstep(0.22, 0.42, edgeMag);
        color = mix(color, uPeakingColor, peakMask * 0.85);
    }

    if (uZebraEnabled > 0) {
        float outLuma = calcLuma(color);
        if (outLuma > 0.96) {
            float stripe = step(0.0, sin((vScreenCoord.x + vScreenCoord.y) * 150.0 + uTime * 8.0));
            color = mix(color, vec3(0.08, 0.08, 0.10), stripe * 0.65);
        }
    }

    fragColor = vec4(color, 1.0);
}
""".trimStart()

    val PREVIEW_OES_FRAGMENT_SHADER: String = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
precision highp int;
precision mediump samplerExternalOES;

uniform samplerExternalOES uTexture;
$SHARED_FRAGMENT_BODY
""".trimStart()

    val FULL_RES_FRAGMENT_SHADER: String = """#version 300 es
precision highp float;
precision highp int;
precision mediump sampler2D;

uniform sampler2D uTexture;
$SHARED_FRAGMENT_BODY
""".trimStart()
}
