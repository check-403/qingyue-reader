package com.qingye.reader

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.core.view.WindowCompat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

import com.qingye.reader.data.AppPrefs
import com.qingye.reader.data.LibraryStore
import com.qingye.reader.data.SettingsStore
import com.qingye.reader.data.Themes
import com.qingye.reader.ui.C
import com.qingye.reader.ui.Divider
import com.qingye.reader.ui.LocalLibrary
import com.qingye.reader.ui.LocalPrefs
import com.qingye.reader.ui.LocalSettings
import com.qingye.reader.ui.QingYueTheme
import com.qingye.reader.ui.SystemBars
import com.qingye.reader.ui.screens.LocalImportScreen
import com.qingye.reader.ui.screens.ProfileScreen
import com.qingye.reader.ui.screens.ReaderScreen
import com.qingye.reader.ui.screens.ReadingSettingsScreen
import com.qingye.reader.ui.screens.ShelfScreen
import com.qingye.reader.ui.screens.StatsScreen

class MainActivity : ComponentActivity() {
    var volumeKeyHandler: ((Int) -> Boolean)? = null
    private var handledVolumeKey: Int? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (volumeKeyHandler?.invoke(event.keyCode) == true) {
                    handledVolumeKey = event.keyCode
                    return true
                }
            } else if (event.action == KeyEvent.ACTION_UP && handledVolumeKey == event.keyCode) {
                handledVolumeKey = null
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 内容自绘到系统栏与挖孔安全区：隐藏系统栏后底图仍可铺满整屏
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val app = application as ReaderApp
        val library: LibraryStore = app.library
        val settings: SettingsStore = app.settings
        val prefs: AppPrefs = app.prefs
        setContent {
            QingYueTheme {
                CompositionLocalProvider(
                    LocalLibrary provides library,
                    LocalSettings provides settings,
                    LocalPrefs provides prefs
                ) {
                    AppRoot()
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        (application as ReaderApp).library.flush()
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val activeIcon: ImageVector)

private val tabs = listOf(
    Tab("shelf", "书架", Icons.AutoMirrored.Outlined.MenuBook, Icons.AutoMirrored.Filled.MenuBook),
    Tab("stats", "统计", Icons.Outlined.BarChart, Icons.Filled.BarChart),
    Tab("profile", "我的", Icons.Outlined.PersonOutline, Icons.Filled.Person)
)

@Composable
private fun AppRoot() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = route == "shelf" || route == "stats" || route == "profile"
    val isReader = route?.startsWith("reader") == true
    // 阅读页的系统栏跟随阅读主题底色，避免页面上下出现固定黑边
    val readerTheme = Themes.resolve(LocalSettings.current.settings)
    val readerBg = Color(readerTheme.bg)
    val readerFullscreen = LocalSettings.current.settings.fullscreen
    SystemBars(
        lightStatus = if (isReader) !readerTheme.isDark else true,
        statusColor = if (isReader) readerBg else C.Bg,
        lightNav = if (isReader) !readerTheme.isDark else true,
        navColor = if (isReader) readerBg else C.Bg
    )
    Column(
        Modifier.fillMaxSize()
            .background(C.Bg)
            // 只有「阅读页 + 全屏」才铺满整屏；关闭全屏后系统栏可见，
            // 必须让开其高度，否则菜单底栏会被三键导航盖住点不到。
            .then(if (isReader && readerFullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars))
    ) {
        Box(Modifier.weight(1f)) {
            NavHost(navController = nav, startDestination = "shelf") {
                composable("shelf") { ShelfScreen(nav) }
                composable("localImport") { LocalImportScreen(nav) }
                composable("stats") { StatsScreen() }
                composable("profile") { ProfileScreen(nav) }
                composable("settings") { ReadingSettingsScreen(nav) }
                composable(
                    "reader/{bookId}",
                    arguments = listOf(navArgument("bookId") { type = NavType.StringType })
                ) { entry ->
                    ReaderScreen(nav, entry.arguments?.getString("bookId").orEmpty())
                }
            }
        }
        if (showBar) {
            Divider()
            Row(
                Modifier.fillMaxWidth().height(62.dp).background(C.Card),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val active = route == tab.route
                    Column(
                        Modifier.weight(1f).clickable {
                            nav.navigate(tab.route) {
                                popUpTo("shelf") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            if (active) tab.activeIcon else tab.icon,
                            null,
                            modifier = Modifier.size(23.dp),
                            tint = if (active) C.Brand else C.Ink3
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            tab.label,
                            fontSize = 10.5.sp,
                            color = if (active) C.Brand else C.Ink2,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}
