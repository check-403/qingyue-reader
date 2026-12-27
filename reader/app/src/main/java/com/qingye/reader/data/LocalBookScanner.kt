package com.qingye.reader.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

data class LocalBookCandidate(
    val file: File,
    val title: String,
    val format: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    /** 所在目录名；存储根目录下的文件为空，用于“目录分组导入” */
    val folderName: String,
    val folderPath: String,
    /** 给界面展示的位置，如「手机存储/Download/Books」 */
    val location: String
) {
    val path: String get() = file.absolutePath
}

data class LocalDirEntry(
    val file: File,
    val isDirectory: Boolean,
    /** 文件夹内可直接导入的书籍数量（只统计下一层） */
    val bookCount: Int = 0,
    val candidate: LocalBookCandidate? = null
)

data class LocalScanResult(
    val books: List<LocalBookCandidate>,
    val truncated: Boolean = false
)

data class StorageRoot(val label: String, val dir: File)

/**
 * 掌阅式“本机导入”的数据层：在已授予存储访问权限时，
 * 扫描手机存储中的 TXT / EPUB，或按目录浏览。
 */
object LocalBookScanner {
    private const val MAX_RESULTS = 20_000
    private const val MAX_DIRS = 20_000
    private const val MAX_DEPTH = 20
    private val skippedDirs = setOf("Android", "LOST.DIR", "System Volume Information", "\$RECYCLE.BIN")
    private val textSuffixes = listOf(".txt", ".text", ".md")

    fun supportedFormat(name: String): String? {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".epub") -> "EPUB"
            textSuffixes.any { lower.endsWith(it) } -> "TXT"
            else -> null
        }
    }

    fun isSupportedBook(file: File): Boolean {
        val name = file.name
        if (name.startsWith(".") || supportedFormat(name) == null) return false
        val meta = readMeta(file) ?: return false
        return meta.isFile && meta.sizeBytes in 1..BookImporter.MAX_BYTES
    }

    private fun isSupportedMeta(name: String, sizeBytes: Long): Boolean =
        supportedFormat(name) != null && sizeBytes in 1..BookImporter.MAX_BYTES

    /** 一次 stat 取齐类型、大小、修改时间，避免在共享存储上对每个文件重复查询。 */
    private fun readMeta(file: File): FileMeta? {
        val attrs = runCatching {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
        }.getOrNull() ?: return null
        return FileMeta(
            isDirectory = attrs.isDirectory,
            isFile = attrs.isRegularFile,
            sizeBytes = attrs.size(),
            modifiedAt = attrs.lastModifiedTime().toMillis()
        )
    }

    private data class FileMeta(
        val isDirectory: Boolean,
        val isFile: Boolean,
        val sizeBytes: Long,
        val modifiedAt: Long
    )

    /** Android 11+ 需“所有文件访问”特殊权限；Android 8–10 使用运行时读存储权限。 */
    fun hasStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun needsRuntimePermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R

    fun openStorageAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            if (runCatching { context.startActivity(appIntent) }.isSuccess) return
            val allIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            if (runCatching { context.startActivity(allIntent) }.isSuccess) return
        }
        val details = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(details) }
    }

    fun storageRoots(context: Context): List<StorageRoot> {
        val roots = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            modernRoots(context)
        } else {
            legacyRoots(context)
        }
        if (roots.isNotEmpty()) return roots
        @Suppress("DEPRECATION")
        val fallback = StorageRoot("手机存储", Environment.getExternalStorageDirectory())
        return listOf(fallback)
    }

    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.R)
    private fun modernRoots(context: Context): List<StorageRoot> {
        val primaryPath = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
        val manager = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        val volumes = runCatching { manager.storageVolumes }.getOrNull().orEmpty()
        val out = ArrayList<StorageRoot>()
        var cardIndex = 1
        for (volume in volumes) {
            val dir = runCatching { volume.directory }.getOrNull() ?: continue
            if (!dir.exists() || !dir.canRead()) continue
            val label = if (dir.absolutePath == primaryPath) "手机存储" else "存储卡 ${cardIndex++}"
            out.add(StorageRoot(label, dir))
        }
        if (out.none { it.dir.absolutePath == primaryPath } && primaryPath != null) {
            val primary = File(primaryPath)
            if (primary.exists() && primary.canRead()) {
                out.add(0, StorageRoot("手机存储", primary))
            }
        }
        return out.sortedBy { if (it.dir.absolutePath == primaryPath) 0 else 1 }
    }

    @Suppress("DEPRECATION")
    private fun legacyRoots(context: Context): List<StorageRoot> {
        val dirs = LinkedHashSet<File>()
        val primary = Environment.getExternalStorageDirectory()
        if (primary.exists() && primary.canRead()) dirs.add(primary)
        context.getExternalFilesDirs(null).filterNotNull().forEach { extDir ->
            var cursor: File? = extDir
            repeat(4) { cursor = cursor?.parentFile }
            val root = cursor
            if (root != null && root.exists() && root.canRead()) dirs.add(root)
        }
        var cardIndex = 1
        return dirs.mapIndexed { index, dir ->
            StorageRoot(if (index == 0) "手机存储" else "存储卡 ${cardIndex++}", dir)
        }
    }

    /** 智能导入：递归扫描所有已挂载的存储卷。 */
    suspend fun scan(context: Context): LocalScanResult = withContext(Dispatchers.IO) {
        val roots = storageRoots(context)
        val found = ArrayList<LocalBookCandidate>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pair<StorageRoot, File>>()
        val depths = HashMap<String, Int>()
        roots.forEach {
            queue.addLast(it to it.dir)
            depths[it.dir.absolutePath] = 0
        }
        var dirsSeen = 0
        var truncated = false

        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (root, dir) = queue.removeFirst()
            val depth = depths[dir.absolutePath] ?: 0
            if (depth > MAX_DEPTH) {
                truncated = true
                continue
            }
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(canonical)) continue
            if (++dirsSeen > MAX_DIRS) {
                truncated = true
                break
            }
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                val name = child.name
                if (name.startsWith(".")) continue
                val meta = readMeta(child) ?: continue
                if (meta.isDirectory) {
                    if (name in skippedDirs) continue
                    if (runCatching { child.canRead() }.getOrDefault(false)) {
                        depths[child.absolutePath] = depth + 1
                        queue.addLast(root to child)
                    }
                } else if (meta.isFile && isSupportedMeta(name, meta.sizeBytes)) {
                    if (found.size >= MAX_RESULTS) {
                        truncated = true
                        break
                    }
                    val parent = child.parentFile
                    val relDir = parent?.absolutePath
                        ?.removePrefix(root.dir.absolutePath)
                        ?.trimStart('/')
                        .orEmpty()
                    val folderName = if (relDir.isBlank()) "" else parent?.name.orEmpty()
                    val location = if (relDir.isBlank()) root.label else "${root.label}/$relDir"
                    found.add(candidateFor(child, meta, folderName, parent?.absolutePath.orEmpty(), location))
                }
            }
            if (found.size >= MAX_RESULTS) {
                truncated = true
                break
            }
        }
        LocalScanResult(
            books = found.sortedWith(
                compareByDescending<LocalBookCandidate> { it.modifiedAt }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            ),
            truncated = truncated
        )
    }

    /** 手机目录：列出当前目录下的子文件夹与可导入书籍。 */
    suspend fun listDirectory(root: StorageRoot, dir: File): List<LocalDirEntry> = withContext(Dispatchers.IO) {
        val relDir = dir.absolutePath
            .removePrefix(root.dir.absolutePath)
            .trimStart('/')
        val location = if (relDir.isBlank()) root.label else "${root.label}/$relDir"
        val folderName = if (relDir.isBlank()) "" else dir.name
        val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
        children.mapNotNull { child ->
            val name = child.name
            if (name.startsWith(".")) return@mapNotNull null
            val meta = readMeta(child) ?: return@mapNotNull null
            if (meta.isDirectory) {
                if (name in skippedDirs) return@mapNotNull null
                val count = runCatching {
                    child.listFiles()?.count { isSupportedBook(it) } ?: 0
                }.getOrDefault(0)
                LocalDirEntry(file = child, isDirectory = true, bookCount = count)
            } else if (meta.isFile && isSupportedMeta(name, meta.sizeBytes)) {
                LocalDirEntry(
                    file = child,
                    isDirectory = false,
                    candidate = candidateFor(child, meta, folderName, dir.absolutePath, location)
                )
            } else {
                null
            }
        }
    }

    fun relativeLabel(root: StorageRoot, dir: File): String {
        val rel = dir.absolutePath.removePrefix(root.dir.absolutePath).trimStart('/')
        return if (rel.isBlank()) root.label else "${root.label}/$rel"
    }

    fun isInsideRoot(root: StorageRoot, dir: File): Boolean {
        return dir.absolutePath == root.dir.absolutePath ||
            dir.absolutePath.startsWith(root.dir.absolutePath.trimEnd('/') + "/")
    }

    private fun candidateFor(
        file: File,
        meta: FileMeta,
        folderName: String,
        folderPath: String,
        location: String
    ): LocalBookCandidate {
        val format = supportedFormat(file.name) ?: "TXT"
        return LocalBookCandidate(
            file = file,
            title = file.nameWithoutExtension.ifBlank { file.name },
            format = format,
            sizeBytes = meta.sizeBytes,
            modifiedAt = meta.modifiedAt,
            folderName = folderName,
            folderPath = folderPath,
            location = location
        )
    }
}
