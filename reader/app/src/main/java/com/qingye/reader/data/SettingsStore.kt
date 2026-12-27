package com.qingye.reader.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

object SettingsLogic {
    fun toggleNight(s: ReaderSettings): ReaderSettings {
        return if (s.themeId == "night") {
            s.copy(themeId = s.lastLightThemeId.takeIf { it != "night" } ?: "green")
        } else {
            val keepLight = if (Themes.resolve(s).isDark) s.lastLightThemeId else s.themeId
            s.copy(lastLightThemeId = keepLight, themeId = "night")
        }
    }

    fun applyTheme(s: ReaderSettings, themeId: String): ReaderSettings {
        return if (themeId == "night") {
            val keepLight = if (Themes.resolve(s).isDark) s.lastLightThemeId else s.themeId
            s.copy(lastLightThemeId = keepLight.takeIf { it != "night" } ?: "green", themeId = "night")
        } else {
            s.copy(themeId = themeId, lastLightThemeId = themeId)
        }
    }

    fun applyCustomTheme(s: ReaderSettings, bg: Int, text: Int): ReaderSettings {
        val nextLastLight = if (!Themes.isColorDark(bg)) "custom" else s.lastLightThemeId
        return s.copy(themeId = "custom", customBg = bg, customText = text, lastLightThemeId = nextLastLight)
    }

    fun toggleSystemBrightness(s: ReaderSettings, useSystem: Boolean, fallbackBrightness: Float = 0.5f): ReaderSettings {
        val nextBrightness = if (!useSystem && s.brightness < 0f) fallbackBrightness.coerceIn(0.03f, 1f) else s.brightness
        return s.copy(systemBrightness = useSystem, brightness = nextBrightness)
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)

    var settings by mutableStateOf(load())
        private set

    fun update(block: (ReaderSettings) -> ReaderSettings) {
        val next = block(settings)
        if (next != settings) {
            settings = next
            prefs.edit().putString("json", toJson(next).toString()).apply()
        }
    }

    fun toggleNight() {
        update { SettingsLogic.toggleNight(it) }
    }

    fun applyTheme(themeId: String) {
        update { SettingsLogic.applyTheme(it, themeId) }
    }

    fun applyCustomTheme(bg: Int, text: Int) {
        update { SettingsLogic.applyCustomTheme(it, bg, text) }
    }

    private fun load(): ReaderSettings {
        val raw = prefs.getString("json", null) ?: return ReaderSettings()
        return runCatching { fromJson(JSONObject(raw)) }.getOrDefault(ReaderSettings())
    }

    private fun toJson(s: ReaderSettings): JSONObject = JSONObject().apply {
        put("fontSize", s.fontSize.toDouble()); put("lineSpacing", s.lineSpacing.toDouble())
        put("paragraphSpacing", s.paragraphSpacing.toDouble()); put("fontFamily", s.fontFamily)
        put("themeId", s.themeId); put("lastLightThemeId", s.lastLightThemeId)
        put("customBg", s.customBg ?: JSONObject.NULL); put("customText", s.customText ?: JSONObject.NULL)
        put("pageTurn", s.pageTurn); put("direction", s.direction)
        put("marginHorizontal", s.marginHorizontal.toDouble()); put("marginTop", s.marginTop.toDouble())
        put("marginBottom", s.marginBottom.toDouble()); put("indent", s.indent)
        put("showHeader", s.showHeader); put("showFooter", s.showFooter); put("progressMode", s.progressMode)
        put("pageEdgeShadow", s.pageEdgeShadow); put("leftTapNext", s.leftTapNext); put("fullscreen", s.fullscreen)
        put("screenOffMinutes", s.screenOffMinutes); put("volumeKeys", s.volumeKeys)
        put("autoSpeed", s.autoSpeed); put("restMinutes", s.restMinutes)
        put("brightness", s.brightness.toDouble()); put("systemBrightness", s.systemBrightness)
        put("eyeProtection", s.eyeProtection); put("ttsSpeed", s.ttsSpeed.toDouble())
        put("ttsEngine", s.ttsEngine)
        put("autoRead", s.autoRead)
    }

    private fun fromJson(o: JSONObject): ReaderSettings = ReaderSettings(
        fontSize = o.optDouble("fontSize", 21.0).toFloat(),
        lineSpacing = o.optDouble("lineSpacing", 1.55).toFloat(),
        paragraphSpacing = o.optDouble("paragraphSpacing", 6.0).toFloat(),
        fontFamily = o.optString("fontFamily", "sans"),
        themeId = o.optString("themeId", "green"),
        lastLightThemeId = o.optString("lastLightThemeId", "green"),
        customBg = if (o.isNull("customBg")) null else o.optInt("customBg"),
        customText = if (o.isNull("customText")) null else o.optInt("customText"),
        pageTurn = o.optString("pageTurn", "simulate"),
        direction = o.optString("direction", "horizontal"),
        marginHorizontal = o.optDouble("marginHorizontal", 22.0).toFloat(),
        marginTop = o.optDouble("marginTop", 10.0).toFloat(),
        marginBottom = o.optDouble("marginBottom", 6.0).toFloat(),
        indent = o.optBoolean("indent", true),
        showHeader = o.optBoolean("showHeader", true),
        showFooter = o.optBoolean("showFooter", true),
        pageEdgeShadow = o.optBoolean("pageEdgeShadow", false),
        leftTapNext = o.optBoolean("leftTapNext", false),
        fullscreen = o.optBoolean("fullscreen", true),
        progressMode = o.optString("progressMode", "book"),
        screenOffMinutes = o.optInt("screenOffMinutes", 0),
        volumeKeys = o.optBoolean("volumeKeys", true),
        autoSpeed = o.optInt("autoSpeed", 30),
        restMinutes = o.optInt("restMinutes", 0),
        brightness = o.optDouble("brightness", -1.0).toFloat(),
        systemBrightness = o.optBoolean("systemBrightness", true),
        eyeProtection = o.optBoolean("eyeProtection", false),
        ttsSpeed = o.optDouble("ttsSpeed", 1.0).toFloat(),
        ttsEngine = o.optString("ttsEngine", "builtin"),
        autoRead = o.optBoolean("autoRead", false)
    )
}

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var shelfView by mutableStateOf(prefs.getString("shelf_view", "grid") ?: "grid")
        private set
    var sort by mutableStateOf(prefs.getString("sort", "recent") ?: "recent")
        private set
    var samplesSeeded by mutableStateOf(prefs.getBoolean("samples_seeded", false))
        private set
    var lastBookId by mutableStateOf(prefs.getString("last_book", null))
        private set

    fun saveShelfView(v: String) {
        shelfView = v
        prefs.edit().putString("shelf_view", v).apply()
    }

    fun saveSort(v: String) {
        sort = v
        prefs.edit().putString("sort", v).apply()
    }

    fun markSamplesSeeded(v: Boolean) {
        samplesSeeded = v
        prefs.edit().putBoolean("samples_seeded", v).apply()
    }

    fun saveLastBook(id: String?) {
        lastBookId = id
        prefs.edit().putString("last_book", id).apply()
    }
}
