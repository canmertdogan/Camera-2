package com.camera20.pro.ui.state

import android.content.Context
import android.content.SharedPreferences
import com.camera20.pro.domain.model.AspectRatioOption
import com.camera20.pro.domain.model.CaptureMode
import com.camera20.pro.domain.model.CinemaGuide
import com.camera20.pro.domain.model.CustomCameraBank
import com.camera20.pro.domain.model.FilterCatalog
import com.camera20.pro.domain.model.FlashMode
import com.camera20.pro.domain.model.FocusPeakingColor
import com.camera20.pro.domain.model.GridOverlay
import com.camera20.pro.domain.model.HistogramViewMode
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.LongExposureStyle
import com.camera20.pro.domain.model.ProSettings
import com.camera20.pro.domain.model.UserFilmRecipe
import com.camera20.pro.domain.model.VideoFps
import com.camera20.pro.domain.model.VideoResolution
import com.camera20.pro.domain.model.WhiteBalancePreset
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists and restores the 3 custom flagship camera memory banks (C1, C2, C3)
 * and user-created [UserFilmRecipe] grades using [SharedPreferences] and [JSONObject].
 */
class ProPresetStorage(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadBanks(): List<CustomCameraBank> =
        (1..BANK_COUNT).map { slot ->
            val raw = prefs.getString(bankKey(slot), null)
            if (raw.isNullOrBlank()) {
                defaultBank(slot)
            } else {
                runCatching { deserializeBank(slot, raw) }
                    .getOrElse { defaultBank(slot) }
            }
        }

    fun saveBank(
        slotIndex: Int,
        settings: ProSettings,
        presetId: String,
        adjustments: ImageAdjustments,
        name: String = "C$slotIndex"
    ): List<CustomCameraBank> {
        val validSlot = slotIndex.coerceIn(1, BANK_COUNT)
        val bank = CustomCameraBank(
            slotIndex = validSlot,
            name = name.ifBlank { "C$validSlot" },
            isSaved = true,
            settings = settings,
            presetId = presetId,
            adjustments = adjustments
        )
        prefs.edit().putString(bankKey(validSlot), serializeBank(bank)).apply()
        return loadBanks()
    }

    fun clearBank(slotIndex: Int): List<CustomCameraBank> {
        val validSlot = slotIndex.coerceIn(1, BANK_COUNT)
        prefs.edit().remove(bankKey(validSlot)).apply()
        return loadBanks()
    }

    fun loadRecipes(): List<UserFilmRecipe> {
        val raw = prefs.getString(RECIPES_KEY, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val itemJson = array.optJSONObject(i)?.toString() ?: continue
                    importRecipeJson(itemJson)?.let(::add)
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrElse { emptyList() }
    }

    fun saveRecipe(recipe: UserFilmRecipe): List<UserFilmRecipe> {
        val current = loadRecipes().filterNot { it.id == recipe.id }
        val updated = (listOf(recipe) + current).sortedByDescending { it.createdAtMs }
        persistRecipes(updated)
        return updated
    }

    fun deleteRecipe(id: String): List<UserFilmRecipe> {
        val updated = loadRecipes().filterNot { it.id == id }
        persistRecipes(updated)
        return updated
    }

    fun exportRecipeJson(recipe: UserFilmRecipe): String =
        Companion.exportRecipeJson(recipe)

    fun importRecipeJson(json: String): UserFilmRecipe? =
        Companion.importRecipeJson(json)

    private fun persistRecipes(recipes: List<UserFilmRecipe>) {
        val array = JSONArray()
        recipes.forEach { recipe ->
            runCatching { JSONObject(exportRecipeJson(recipe)) }
                .getOrNull()
                ?.let { array.put(it) }
        }
        prefs.edit().putString(RECIPES_KEY, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "camera20_pro_memory_banks"
        private const val RECIPES_KEY = "user_film_recipes"
        const val BANK_COUNT = 3

        fun defaultBank(slotIndex: Int): CustomCameraBank = CustomCameraBank(
            slotIndex = slotIndex,
            name = "C$slotIndex",
            isSaved = false,
            settings = ProSettings(),
            presetId = FilterCatalog.presets.first().id,
            adjustments = FilterCatalog.presets.first().defaultAdjustments
        )

        fun defaultBanks(): List<CustomCameraBank> = (1..BANK_COUNT).map { defaultBank(it) }

        private fun bankKey(slotIndex: Int): String = "custom_bank_$slotIndex"

        fun serializeBank(bank: CustomCameraBank): String {
            val root = JSONObject()
            root.put("slotIndex", bank.slotIndex)
            root.put("name", bank.name)
            root.put("isSaved", bank.isSaved)
            root.put("presetId", bank.presetId)
            root.put("settings", serializeSettings(bank.settings))
            root.put("adjustments", serializeAdjustments(bank.adjustments))
            return root.toString().orEmpty()
        }

        fun deserializeBank(slotIndex: Int, jsonString: String): CustomCameraBank {
            val root = JSONObject(jsonString)
            val defaults = defaultBank(slotIndex)
            val resolvedSlot = root.optInt("slotIndex", slotIndex).coerceIn(1, BANK_COUNT)
            val name = root.optString("name", "C$resolvedSlot").orEmpty().ifBlank { "C$resolvedSlot" }
            val isSaved = root.optBoolean("isSaved", true)
            val presetId = root.optString("presetId", defaults.presetId)
                .orEmpty()
                .takeIf { it.isNotBlank() } ?: defaults.presetId
            val settingsObj = root.optJSONObject("settings")
            val adjObj = root.optJSONObject("adjustments")

            val settings = if (settingsObj != null) {
                deserializeSettings(settingsObj)
            } else {
                defaults.settings
            }
            val adjustments = if (adjObj != null) {
                deserializeAdjustments(adjObj)
            } else {
                FilterCatalog.byId(presetId).defaultAdjustments
            }

            return CustomCameraBank(
                slotIndex = resolvedSlot,
                name = name,
                isSaved = isSaved,
                settings = settings,
                presetId = presetId,
                adjustments = adjustments
            )
        }

        fun exportRecipeJson(recipe: UserFilmRecipe): String {
            val root = JSONObject()
            root.put("id", recipe.id)
            root.put("name", recipe.name)
            root.put("basePresetId", recipe.basePresetId)
            root.put("createdAtMs", recipe.createdAtMs)
            root.put("adjustments", serializeAdjustments(recipe.adjustments))
            return root.toString().orEmpty()
        }

        fun importRecipeJson(json: String): UserFilmRecipe? = runCatching {
            if (json.isBlank()) return@runCatching null
            val root = JSONObject(json)
            val id = root.optString("id", "").trim()
            val name = root.optString("name", "").trim()
            if (id.isEmpty() || name.isEmpty()) return@runCatching null
            val basePresetId = root.optString("basePresetId", FilterCatalog.presets.first().id)
                .takeIf { it.isNotBlank() } ?: FilterCatalog.presets.first().id
            val createdAtMs = root.optLong("createdAtMs", System.currentTimeMillis())
            val adjObj = root.optJSONObject("adjustments")
            val adjustments = if (adjObj != null) {
                deserializeAdjustments(adjObj)
            } else {
                FilterCatalog.byId(basePresetId).defaultAdjustments
            }
            UserFilmRecipe(
                id = id,
                name = name,
                basePresetId = basePresetId,
                adjustments = adjustments,
                createdAtMs = createdAtMs
            )
        }.getOrNull()

        private fun serializeSettings(s: ProSettings): JSONObject = JSONObject().apply {
            put("captureMode", s.captureMode.name)
            put("isoAuto", s.isoAuto)
            put("iso", s.iso)
            put("shutterAuto", s.shutterAuto)
            put("exposureTimeNs", s.exposureTimeNs)
            put("focusAuto", s.focusAuto)
            put("focusDistanceNormalized", s.focusDistanceNormalized.toDouble())
            put("whiteBalancePreset", s.whiteBalancePreset.name)
            put("kelvin", s.kelvin)
            put("wbTint", s.wbTint.toDouble())
            put("evCompensation", s.evCompensation)
            put("zoomRatio", s.zoomRatio.toDouble())
            put("flashMode", s.flashMode.name)
            put("aeAfLocked", s.aeAfLocked)
            put("timerSeconds", s.timerSeconds)
            put("aspectRatio", s.aspectRatio.name)
            put("gridOverlay", s.gridOverlay.name)
            put("levelerEnabled", s.levelerEnabled)
            put("histogramEnabled", s.histogramEnabled)
            put("focusPeakingEnabled", s.focusPeakingEnabled)
            put("focusPeakingColor", s.focusPeakingColor.name)
            put("zebraEnabled", s.zebraEnabled)
            put("falseColorEnabled", s.falseColorEnabled)
            put("magicEnhanceEnabled", s.magicEnhanceEnabled)
            put("rawSaveEnabled", s.rawSaveEnabled)
            put("portraitBokehStrength", s.portraitBokehStrength.toDouble())
            put("longExposureStyle", s.longExposureStyle.name)
            put("longExposureFrames", s.longExposureFrames)
            put("aebEvStep", s.aebEvStep)
            put("splitAeAfEnabled", s.splitAeAfEnabled)
            put("stabilizationEnabled", s.stabilizationEnabled)
            put("screenFlashSelfieEnabled", s.screenFlashSelfieEnabled)
            put("volumeShutterEnabled", s.volumeShutterEnabled)
            put("histogramViewMode", s.histogramViewMode.name)
            put("videoFps", s.videoFps.name)
            put("videoResolution", s.videoResolution.name)
            put("shutter180RuleEnabled", s.shutter180RuleEnabled)
            put("logProfileEnabled", s.logProfileEnabled)
            put("cinemaGuide", s.cinemaGuide.name)
            put("recordAudioEnabled", s.recordAudioEnabled)
            put("superResZoomEnabled", s.superResZoomEnabled)
            put("highRes108MpEnabled", s.highRes108MpEnabled)
            put("intervalSeconds", s.intervalSeconds)
            put("intervalMaxShots", s.intervalMaxShots)
        }

        private fun deserializeSettings(obj: JSONObject): ProSettings {
            val d = ProSettings()
            return ProSettings(
                captureMode = enumOrDefault(obj.optString("captureMode"), d.captureMode),
                isoAuto = obj.optBoolean("isoAuto", d.isoAuto),
                iso = obj.optInt("iso", d.iso),
                shutterAuto = obj.optBoolean("shutterAuto", d.shutterAuto),
                exposureTimeNs = obj.optLong("exposureTimeNs", d.exposureTimeNs),
                focusAuto = obj.optBoolean("focusAuto", d.focusAuto),
                focusDistanceNormalized = obj.optDouble("focusDistanceNormalized", d.focusDistanceNormalized.toDouble()).toFloat(),
                whiteBalancePreset = enumOrDefault(obj.optString("whiteBalancePreset"), d.whiteBalancePreset),
                kelvin = obj.optInt("kelvin", d.kelvin),
                wbTint = obj.optDouble("wbTint", d.wbTint.toDouble()).toFloat(),
                evCompensation = obj.optInt("evCompensation", d.evCompensation),
                zoomRatio = obj.optDouble("zoomRatio", d.zoomRatio.toDouble()).toFloat(),
                flashMode = enumOrDefault(obj.optString("flashMode"), d.flashMode),
                aeAfLocked = obj.optBoolean("aeAfLocked", d.aeAfLocked),
                timerSeconds = obj.optInt("timerSeconds", d.timerSeconds),
                aspectRatio = enumOrDefault(obj.optString("aspectRatio"), d.aspectRatio),
                gridOverlay = enumOrDefault(obj.optString("gridOverlay"), d.gridOverlay),
                levelerEnabled = obj.optBoolean("levelerEnabled", d.levelerEnabled),
                histogramEnabled = obj.optBoolean("histogramEnabled", d.histogramEnabled),
                focusPeakingEnabled = obj.optBoolean("focusPeakingEnabled", d.focusPeakingEnabled),
                focusPeakingColor = enumOrDefault(obj.optString("focusPeakingColor"), d.focusPeakingColor),
                zebraEnabled = obj.optBoolean("zebraEnabled", d.zebraEnabled),
                falseColorEnabled = obj.optBoolean("falseColorEnabled", d.falseColorEnabled),
                magicEnhanceEnabled = obj.optBoolean("magicEnhanceEnabled", d.magicEnhanceEnabled),
                rawSaveEnabled = obj.optBoolean("rawSaveEnabled", d.rawSaveEnabled),
                portraitBokehStrength = obj.optDouble("portraitBokehStrength", d.portraitBokehStrength.toDouble()).toFloat(),
                longExposureStyle = enumOrDefault(obj.optString("longExposureStyle"), d.longExposureStyle),
                longExposureFrames = obj.optInt("longExposureFrames", d.longExposureFrames).coerceIn(2, 10),
                aebEvStep = obj.optInt("aebEvStep", d.aebEvStep).coerceIn(1, 3),
                splitAeAfEnabled = obj.optBoolean("splitAeAfEnabled", d.splitAeAfEnabled),
                stabilizationEnabled = obj.optBoolean("stabilizationEnabled", d.stabilizationEnabled),
                screenFlashSelfieEnabled = obj.optBoolean("screenFlashSelfieEnabled", d.screenFlashSelfieEnabled),
                volumeShutterEnabled = obj.optBoolean("volumeShutterEnabled", d.volumeShutterEnabled),
                histogramViewMode = enumOrDefault(obj.optString("histogramViewMode"), d.histogramViewMode),
                videoFps = enumOrDefault(obj.optString("videoFps"), d.videoFps),
                videoResolution = enumOrDefault(obj.optString("videoResolution"), d.videoResolution),
                shutter180RuleEnabled = obj.optBoolean("shutter180RuleEnabled", d.shutter180RuleEnabled),
                logProfileEnabled = obj.optBoolean("logProfileEnabled", d.logProfileEnabled),
                cinemaGuide = enumOrDefault(obj.optString("cinemaGuide"), d.cinemaGuide),
                recordAudioEnabled = obj.optBoolean("recordAudioEnabled", d.recordAudioEnabled),
                superResZoomEnabled = obj.optBoolean("superResZoomEnabled", d.superResZoomEnabled),
                highRes108MpEnabled = obj.optBoolean("highRes108MpEnabled", d.highRes108MpEnabled),
                intervalSeconds = obj.optInt("intervalSeconds", d.intervalSeconds).coerceAtLeast(0),
                intervalMaxShots = obj.optInt("intervalMaxShots", d.intervalMaxShots).coerceAtLeast(0)
            )
        }

        private fun serializeAdjustments(a: ImageAdjustments): JSONObject = JSONObject().apply {
            put("magicEnhance", a.magicEnhance.toDouble())
            put("filterIntensity", a.filterIntensity.toDouble())
            put("clarity", a.clarity.toDouble())
            put("shadows", a.shadows.toDouble())
            put("highlights", a.highlights.toDouble())
            put("contrast", a.contrast.toDouble())
            put("saturation", a.saturation.toDouble())
            put("vibrance", a.vibrance.toDouble())
            put("warmth", a.warmth.toDouble())
            put("tint", a.tint.toDouble())
            put("denoise", a.denoise.toDouble())
            put("sharpen", a.sharpen.toDouble())
            put("dehaze", a.dehaze.toDouble())
            put("vignette", a.vignette.toDouble())
            put("grain", a.grain.toDouble())
            put("halation", a.halation.toDouble())
            put("anamorphicFlare", a.anamorphicFlare.toDouble())
            put("blackPoint", a.blackPoint.toDouble())
            put("logProfile", a.logProfile.toDouble())
            put("liftR", a.liftR.toDouble())
            put("liftG", a.liftG.toDouble())
            put("liftB", a.liftB.toDouble())
            put("gammaR", a.gammaR.toDouble())
            put("gammaG", a.gammaG.toDouble())
            put("gammaB", a.gammaB.toDouble())
            put("gainR", a.gainR.toDouble())
            put("gainG", a.gainG.toDouble())
            put("gainB", a.gainB.toDouble())
            put("curveBlack", a.curveBlack.toDouble())
            put("curveShadow", a.curveShadow.toDouble())
            put("curveMid", a.curveMid.toDouble())
            put("curveHighlight", a.curveHighlight.toDouble())
            put("curveWhite", a.curveWhite.toDouble())
            put("customLutId", a.customLutId ?: JSONObject.NULL)
            put("customLutIntensity", a.customLutIntensity.toDouble())
        }

        private fun deserializeAdjustments(obj: JSONObject): ImageAdjustments {
            val d = ImageAdjustments()
            val customLutId = if (obj.has("customLutId") && !obj.isNull("customLutId")) {
                obj.optString("customLutId", "").takeIf { it.isNotBlank() && it != "null" }
            } else {
                null
            }
            return ImageAdjustments(
                magicEnhance = obj.optDouble("magicEnhance", d.magicEnhance.toDouble()).toFloat(),
                filterIntensity = obj.optDouble("filterIntensity", d.filterIntensity.toDouble()).toFloat(),
                clarity = obj.optDouble("clarity", d.clarity.toDouble()).toFloat(),
                shadows = obj.optDouble("shadows", d.shadows.toDouble()).toFloat(),
                highlights = obj.optDouble("highlights", d.highlights.toDouble()).toFloat(),
                contrast = obj.optDouble("contrast", d.contrast.toDouble()).toFloat(),
                saturation = obj.optDouble("saturation", d.saturation.toDouble()).toFloat(),
                vibrance = obj.optDouble("vibrance", d.vibrance.toDouble()).toFloat(),
                warmth = obj.optDouble("warmth", d.warmth.toDouble()).toFloat(),
                tint = obj.optDouble("tint", d.tint.toDouble()).toFloat(),
                denoise = obj.optDouble("denoise", d.denoise.toDouble()).toFloat(),
                sharpen = obj.optDouble("sharpen", d.sharpen.toDouble()).toFloat(),
                dehaze = obj.optDouble("dehaze", d.dehaze.toDouble()).toFloat(),
                vignette = obj.optDouble("vignette", d.vignette.toDouble()).toFloat(),
                grain = obj.optDouble("grain", d.grain.toDouble()).toFloat(),
                halation = obj.optDouble("halation", d.halation.toDouble()).toFloat(),
                anamorphicFlare = obj.optDouble("anamorphicFlare", d.anamorphicFlare.toDouble()).toFloat(),
                blackPoint = obj.optDouble("blackPoint", d.blackPoint.toDouble()).toFloat(),
                logProfile = obj.optDouble("logProfile", d.logProfile.toDouble()).toFloat(),
                liftR = obj.optDouble("liftR", d.liftR.toDouble()).toFloat(),
                liftG = obj.optDouble("liftG", d.liftG.toDouble()).toFloat(),
                liftB = obj.optDouble("liftB", d.liftB.toDouble()).toFloat(),
                gammaR = obj.optDouble("gammaR", d.gammaR.toDouble()).toFloat(),
                gammaG = obj.optDouble("gammaG", d.gammaG.toDouble()).toFloat(),
                gammaB = obj.optDouble("gammaB", d.gammaB.toDouble()).toFloat(),
                gainR = obj.optDouble("gainR", d.gainR.toDouble()).toFloat(),
                gainG = obj.optDouble("gainG", d.gainG.toDouble()).toFloat(),
                gainB = obj.optDouble("gainB", d.gainB.toDouble()).toFloat(),
                curveBlack = obj.optDouble("curveBlack", d.curveBlack.toDouble()).toFloat(),
                curveShadow = obj.optDouble("curveShadow", d.curveShadow.toDouble()).toFloat(),
                curveMid = obj.optDouble("curveMid", d.curveMid.toDouble()).toFloat(),
                curveHighlight = obj.optDouble("curveHighlight", d.curveHighlight.toDouble()).toFloat(),
                curveWhite = obj.optDouble("curveWhite", d.curveWhite.toDouble()).toFloat(),
                customLutId = customLutId,
                customLutIntensity = obj.optDouble("customLutIntensity", d.customLutIntensity.toDouble()).toFloat()
            )
        }

        private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
            if (raw.isNullOrBlank()) return default
            return enumValues<T>().firstOrNull { it.name == raw } ?: default
        }
    }
}
