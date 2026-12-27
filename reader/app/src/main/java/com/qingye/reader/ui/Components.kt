package com.qingye.reader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.qingye.reader.data.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

@Composable
fun SystemBars(lightStatus: Boolean, statusColor: Color = C.Bg, lightNav: Boolean = true, navColor: Color = C.Bg) {
    val view = LocalView.current
    val activity = view.context.findActivity()
    LaunchedEffect(lightStatus, statusColor, lightNav, navColor) {
        activity?.window?.let { window ->
            window.statusBarColor = statusColor.toArgb()
            window.navigationBarColor = navColor.toArgb()
            val controller = WindowInsetsControllerCompat(window, view)
            controller.isAppearanceLightStatusBars = lightStatus
            controller.isAppearanceLightNavigationBars = lightNav
        }
    }
}

/**
 * 阅读页沉浸：隐藏状态栏与导航栏。
 * 窗口已在 MainActivity.onCreate 中铺满整屏（含挖孔安全区），
 * 因此隐藏系统栏后页面底色仍然铺满，不出现黑色条带。
 */
@Composable
fun ImmersiveMode(enabled: Boolean = true) {
    val view = LocalView.current
    val activity = view.context.findActivity()
    DisposableEffect(enabled) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, view) }
        if (enabled) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier, color: Color = C.Line) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun LabelPill(text: String, bg: Color = C.BrandSoft, fg: Color = C.Brand, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun EmptyState(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(C.BrandSoft),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = C.Ink)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = C.Ink2, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(22.dp))
            action()
        }
    }
}

internal fun calculateInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var inSampleSize = 1
    if (srcHeight > reqHeight || srcWidth > reqWidth) {
        val halfHeight = srcHeight / 2
        val halfWidth = srcWidth / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize.coerceAtLeast(1)
}

private object CoverBitmapCache {
    private val maxKb = 24 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(maxKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width * value.height * 4L) / 1024L).toInt().coerceAtLeast(1)
    }

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, radius: Dp = 6.dp) {
    val context = LocalContext.current
    val coverName = book.coverFile
    val file = remember(coverName) { coverName?.let { java.io.File(context.filesDir, "reader/covers/$it") } }
    val cached = remember(coverName) { coverName?.let { CoverBitmapCache.get(it) } }
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, key1 = coverName) {
        if (coverName == null) {
            value = null
            return@produceState
        }
        CoverBitmapCache.get(coverName)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            file?.takeIf { it.exists() }?.let { f ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@let null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 240, 320)
                }
                BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()?.also {
                    CoverBitmapCache.put(coverName, it)
                }
            }
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(radius)).background(C.Soft)
    ) {
        if (bitmap != null) {
            Image(bitmap!!, null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            GeneratedCover(book, Modifier.fillMaxSize())
        }
    }
}

private val coverPalettes = listOf(
    listOf(Color(0xFF3E5C50), Color(0xFF243A32)),
    listOf(Color(0xFF6E5B4A), Color(0xFF453729)),
    listOf(Color(0xFF4E5A6A), Color(0xFF2D3540)),
    listOf(Color(0xFF6C4F4F), Color(0xFF422F2F)),
    listOf(Color(0xFF5C5B46), Color(0xFF38372A)),
    listOf(Color(0xFF4B5360), Color(0xFF2C323B))
)

@Composable
private fun GeneratedCover(book: Book, modifier: Modifier) {
    val palette = coverPalettes[(book.title.hashCode() and 0x7fffffff) % coverPalettes.size]
    Box(modifier.background(Brush.verticalGradient(palette))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Color(0x14FFFFFF), topLeft = androidx.compose.ui.geometry.Offset(w * 0.13f, 0f), size = androidx.compose.ui.geometry.Size(w * 0.012f, h))
            drawRect(Color(0x10FFFFFF), topLeft = androidx.compose.ui.geometry.Offset(0f, h * 0.72f), size = androidx.compose.ui.geometry.Size(w, h * 0.008f))
            drawCircle(Color(0x0DFFFFFF), radius = w * 0.62f, center = androidx.compose.ui.geometry.Offset(w * 0.9f, h * 0.1f), style = Stroke(width = 1.dp.toPx()))
            drawCircle(Color(0x0DFFFFFF), radius = w * 0.42f, center = androidx.compose.ui.geometry.Offset(w * 0.9f, h * 0.1f), style = Stroke(width = 1.dp.toPx()))
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                book.title,
                color = Color(0xFFF3EFE2),
                fontSize = if (book.title.length <= 6) 16.sp else 13.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Column {
                Box(Modifier.width(18.dp).height(1.dp).background(Color(0x66F3EFE2)))
                Spacer(Modifier.height(5.dp))
                Text(
                    if (book.format == "EPUB") "EPUB" else "TXT",
                    color = Color(0x88F3EFE2),
                    fontSize = 8.sp,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
fun StatChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(C.Soft).clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("◷", color = C.Brand, fontSize = 11.sp)
        Spacer(Modifier.width(5.dp))
        Text(text, color = C.BrandInk, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ThinProgress(progress: Float, modifier: Modifier = Modifier, color: Color = C.Brand) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), label = "progress")
    Box(modifier.height(2.dp).clip(RoundedCornerShape(2.dp)).background(C.Line)) {
        Box(Modifier.fillMaxWidth(animated).fillMaxSize().background(color))
    }
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
