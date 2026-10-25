package com.qingye.reader.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.qingye.reader.data.AppPrefs
import com.qingye.reader.data.LibraryStore
import com.qingye.reader.data.SettingsStore

val LocalLibrary = staticCompositionLocalOf<LibraryStore> { error("LibraryStore not provided") }
val LocalSettings = staticCompositionLocalOf<SettingsStore> { error("SettingsStore not provided") }
val LocalPrefs = staticCompositionLocalOf<AppPrefs> { error("AppPrefs not provided") }
