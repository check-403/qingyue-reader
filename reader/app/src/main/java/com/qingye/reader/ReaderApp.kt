package com.qingye.reader

import android.app.Application
import com.qingye.reader.data.AppPrefs
import com.qingye.reader.data.LibraryStore
import com.qingye.reader.data.SampleBooks
import com.qingye.reader.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReaderApp : Application() {
    lateinit var library: LibraryStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var prefs: AppPrefs
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        library = LibraryStore(this)
        settings = SettingsStore(this)
        prefs = AppPrefs(this)
        if (!prefs.samplesSeeded) {
            prefs.markSamplesSeeded(true)
            scope.launch {
                SampleBooks.seedIfNeeded(this@ReaderApp, library)
            }
        }
    }
}
