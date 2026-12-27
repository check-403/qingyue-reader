package com.qingye.reader.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

class DuplicateBookException(val existingTitle: String) : Exception("书架里已经有《$existingTitle》了")

object BookImporter {
    const val MAX_BYTES = 120L * 1024 * 1024

    private val textSuffixes = listOf(".txt", ".text", ".md")
    private val authorRegex = Regex("(?m)^\\s*作\\s*者\\s*[:：]\\s*(.+)$")

    fun isSupportedName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".epub") || textSuffixes.any { lower.endsWith(it) }
    }

    /** 系统文件选择器（SAF）导入：适合没有授予“所有文件访问”权限时使用。 */
    suspend fun import(context: Context, library: LibraryStore, uri: Uri): Book {
        val name = displayName(context, uri) ?: "未命名"
        val tmp = File(context.cacheDir, "import_${UUID.randomUUID()}.tmp")
        val hash = withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_BYTES) throw IllegalArgumentException("文件超过 120MB，暂不支持")
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            } ?: throw IllegalArgumentException("无法读取文件")
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        try {
            ensureNotDuplicate(library, hash)
            val lower = name.lowercase(Locale.ROOT)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            val isEpub = lower.endsWith(".epub") ||
                mime?.contains("epub") == true ||
                (!isTextName(name) && looksLikeZip(tmp))
            if (!isEpub && !isTextName(name)) {
                throw IllegalArgumentException("仅支持 TXT 或 EPUB 文件")
            }
            return importFile(
                context = context,
                library = library,
                file = tmp,
                fileName = name,
                hash = hash,
                isEpub = isEpub,
                sourcePath = localSourcePath(uri)
            )
        } finally {
            tmp.delete()
        }
    }

    /**
     * 手机目录 / 智能导入使用的本地文件导入。
     * 原文件只读，不改动、不移动；解析后的正文与封面复制到应用私有目录供书库使用。
     */
    suspend fun importLocal(context: Context, library: LibraryStore, file: File): Book {
        if (!file.exists() || !file.isFile) throw IllegalArgumentException("文件不存在或无法读取")
        if (!file.canRead()) throw IllegalArgumentException("没有读取该文件的权限")
        val name = file.name
        val lower = name.lowercase(Locale.ROOT)
        val isEpub = lower.endsWith(".epub")
        if (!isEpub && !isTextName(name)) throw IllegalArgumentException("仅支持 TXT 或 EPUB 文件")
        if (file.length() > MAX_BYTES) throw IllegalArgumentException("文件超过 120MB，暂不支持")
        val hash = withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_BYTES) throw IllegalArgumentException("文件超过 120MB，暂不支持")
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        ensureNotDuplicate(library, hash)
        return importFile(
            context = context,
            library = library,
            file = file,
            fileName = name,
            hash = hash,
            isEpub = isEpub,
            sourcePath = file.absolutePath
        )
    }

    suspend fun importAsset(context: Context, library: LibraryStore, assetPath: String, title: String, author: String): Book {
        val (bytes, hash) = withContext(Dispatchers.IO) {
            val raw = context.assets.open(assetPath).use { it.readBytes() }
            val digest = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
            raw to digest
        }
        library.data.books.firstOrNull { it.hash == hash }?.let { return it }
        val tmp = withContext(Dispatchers.IO) {
            File(context.cacheDir, "asset_${UUID.randomUUID()}.tmp").also { it.writeBytes(bytes) }
        }
        try {
            return importFile(context, library, tmp, "$title.txt", hash, false, title, author)
        } finally {
            tmp.delete()
        }
    }

    private fun ensureNotDuplicate(library: LibraryStore, hash: String) {
        library.data.books.firstOrNull { it.hash == hash }?.let {
            throw DuplicateBookException(it.title)
        }
    }

    private suspend fun importFile(
        context: Context,
        library: LibraryStore,
        file: File,
        fileName: String,
        hash: String,
        isEpub: Boolean,
        titleOverride: String? = null,
        authorOverride: String? = null,
        sourcePath: String? = null
    ): Book {
        val fallbackTitle = titleOverride ?: fileName.substringBeforeLast('.').trim().ifBlank { "未命名" }
        val parsed = withContext(Dispatchers.IO) {
            if (isEpub) {
                val p = EpubParser.parse(file, fallbackTitle)
                ParsedContent(
                    title = titleOverride ?: p.title,
                    author = authorOverride ?: p.author,
                    text = p.text,
                    chapters = p.chapters,
                    cover = p.coverBytes,
                    format = "EPUB",
                    charset = "UTF-8"
                )
            } else {
                val bytes = file.readBytes()
                val decoded = TextDecoder.decode(bytes)
                val headEnd = decoded.text.length.coerceAtMost(4000)
                val detectedAuthor = authorRegex
                    .find(decoded.text.substring(0, headEnd))?.groupValues?.get(1)?.trim()?.take(30)
                val title = titleOverride ?: fallbackTitle
                ParsedContent(
                    title = title,
                    author = authorOverride ?: detectedAuthor ?: "佚名",
                    text = decoded.text,
                    chapters = ChapterSplitter.split(decoded.text, title),
                    cover = null,
                    format = "TXT",
                    charset = decoded.charset
                )
            }
        }
        if (parsed.text.isBlank()) throw IllegalArgumentException("这本书没有可读取的文字")
        val id = UUID.randomUUID().toString()
        val (textFileName, coverFileName) = withContext(Dispatchers.IO) {
            val bookDir = File(context.filesDir, "reader/books").apply { mkdirs() }
            val coverDir = File(context.filesDir, "reader/covers").apply { mkdirs() }
            val textFile = File(bookDir, "$id.txt")
            textFile.writeText(parsed.text, Charsets.UTF_8)
            var savedCover: String? = null
            parsed.cover?.let { bytes ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    val f = File(coverDir, "$id.img")
                    f.writeBytes(bytes)
                    savedCover = f.name
                }
            }
            textFile.name to savedCover
        }
        val now = System.currentTimeMillis()
        val book = Book(
            id = id,
            title = parsed.title.take(80).ifBlank { fallbackTitle },
            author = parsed.author.take(50).ifBlank { "佚名" },
            format = parsed.format,
            textFile = textFileName,
            sourcePath = sourcePath,
            coverFile = coverFileName,
            hash = hash,
            sizeBytes = file.length(),
            addedAt = now,
            lastReadAt = 0L,
            chapterCount = parsed.chapters.size,
            charCount = parsed.text.length
        )
        withContext(Dispatchers.Main) {
            library.addBook(book, parsed.chapters)
        }
        return book
    }

    private data class ParsedContent(
        val title: String,
        val author: String,
        val text: String,
        val chapters: List<Chapter>,
        val cover: ByteArray?,
        val format: String,
        val charset: String
    )

    private fun isTextName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return textSuffixes.any { lower.endsWith(it) }
    }

    /**
     * 系统文件选择器选中的如果是“手机存储”里的本地文件，记下真实路径，
     * 让智能导入和手机目录能继续显示“已在书架”，而不必再读一遍文件内容。
     */
    private fun localSourcePath(uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val sep = docId.indexOf(':')
        if (sep <= 0) return null
        val volume = docId.substring(0, sep)
        val relative = docId.substring(sep + 1).trimStart('/')
        if (!volume.equals("primary", ignoreCase = true) || relative.isEmpty()) return null
        val file = File(Environment.getExternalStorageDirectory(), relative)
        return file.absolutePath.takeIf { file.isFile }
    }

    private fun displayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun looksLikeZip(file: File): Boolean {
        return runCatching {
            file.inputStream().use { input: InputStream ->
                val b = ByteArray(4)
                val n = input.read(b)
                n >= 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }
}

object SampleBooks {
    data class Sample(val asset: String, val title: String, val author: String)

    val samples = listOf(
        Sample("samples/changye.txt", "长夜行", "青梧"),
        Sample("samples/shanhai.txt", "山海小筑", "林深深"),
        Sample("samples/dushu.txt", "灯下读书记", "沈砚")
    )

    suspend fun seedIfNeeded(context: Context, library: LibraryStore, force: Boolean = false) {
        if (!force && library.data.books.isNotEmpty()) return
        for (s in samples) {
            runCatching { BookImporter.importAsset(context, library, s.asset, s.title, s.author) }
        }
    }
}
