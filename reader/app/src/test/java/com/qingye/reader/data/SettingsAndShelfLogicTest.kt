package com.qingye.reader.data

import com.qingye.reader.ui.screens.computeBulkPinTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAndShelfLogicTest {

    @Test
    fun toggleNightRoundTripsCustomLightTheme() {
        val lightBg = 0xFFF5EEDB.toInt()
        val lightText = 0xFF2B2B2B.toInt()
        val custom = SettingsLogic.applyCustomTheme(ReaderSettings(), bg = lightBg, text = lightText)
        assertEquals("custom", custom.themeId)
        assertEquals("custom", custom.lastLightThemeId)

        val night = SettingsLogic.toggleNight(custom)
        assertEquals("night", night.themeId)
        assertEquals("custom", night.lastLightThemeId)

        val restored = SettingsLogic.toggleNight(night)
        assertEquals("custom", restored.themeId)
        assertEquals(lightBg, restored.customBg)
        assertEquals(lightText, restored.customText)
    }

    @Test
    fun toggleNightPreservesPreviousLightWhenSwitchingFromCustomDark() {
        val s0 = SettingsLogic.applyTheme(ReaderSettings(), "wheat")
        val darkCustom = SettingsLogic.applyCustomTheme(s0, bg = 0xFF101010.toInt(), text = 0xFFD0D0D0.toInt())
        assertEquals("wheat", darkCustom.lastLightThemeId)

        val night = SettingsLogic.toggleNight(darkCustom)
        assertEquals("night", night.themeId)
        assertEquals("wheat", night.lastLightThemeId)

        val restored = SettingsLogic.toggleNight(night)
        assertEquals("wheat", restored.themeId)
    }

    @Test
    fun toggleSystemBrightnessAvoidsNegativeBlackout() {
        val initial = ReaderSettings(systemBrightness = true, brightness = -1f)
        val manual = SettingsLogic.toggleSystemBrightness(initial, useSystem = false)
        assertFalse(manual.systemBrightness)
        assertEquals(0.5f, manual.brightness, 0.001f)

        val adjusted = manual.copy(brightness = 0.72f)
        val backToSys = SettingsLogic.toggleSystemBrightness(adjusted, useSystem = true)
        assertTrue(backToSys.systemBrightness)
        assertEquals(0.72f, backToSys.brightness, 0.001f)
    }

    @Test
    fun computeBulkPinTargetHandlesMixedAllPinnedAndAllUnpinned() {
        fun sample(id: String, pinned: Boolean) = Book(
            id = id, title = id, author = "a", format = "TXT", textFile = "$id.txt",
            coverFile = null, hash = id, sizeBytes = 1L, addedAt = 0L, lastReadAt = 0L,
            chapterCount = 1, charCount = 1, pinned = pinned
        )
        assertTrue(computeBulkPinTarget(listOf(sample("1", false), sample("2", false))))
        assertTrue(computeBulkPinTarget(listOf(sample("1", true), sample("2", false))))
        assertFalse(computeBulkPinTarget(listOf(sample("1", true), sample("2", true))))
    }
}
