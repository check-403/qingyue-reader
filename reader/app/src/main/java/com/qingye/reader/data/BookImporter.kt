package com.qingye.reader.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

class DuplicateBookException(val existingTitle: String) : Exception("书架里已经有《$existingTitle》了")

object BookImporter {
    private const val MAX_BYTES = 120L * 1024 * 1024

    suspend fun import(context: Context, library: LibraryStore, uri: Uri): Book {
        val name = displayName(context, uri) ?: "未命名"
        val tmp = File(context.cacheDir, "import_${System.currentTimeMillis()}.tmp")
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
            library.data.books.firstOrNull { it.hash == hash }?.let {
                throw DuplicateBookException(it.title)
            }
            val isEpub = name.endsWith(".epub", true) ||
                context.contentResolver.getType(uri)?.contains("epub") == true ||
                looksLikeZip(tmp)
            val lower = name.lowercase()
            if (!isEpub && !lower.endsWith(".txt") && !lower.endsWith(".text") && !lower.endsWith(".md")) {
                throw IllegalArgumentException("仅支持 TXT 或 EPUB 文件")
            }
            return importFile(context, library, tmp, name, hash, isEpub)
        } finally {
            tmp.delete()
        }
    }

    suspend fun importAsset(context: Context, library: LibraryStore, assetPath: String, title: String, author: String): Book {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        library.data.books.firstOrNull { it.hash == hash }?.let { return it }
        val tmp = File(context.cacheDir, "asset_${System.currentTimeMillis()}.tmp")
        tmp.writeBytes(bytes)
        try {
            return importFile(context, library, tmp, "$title.txt", hash, false, title, author)
        } finally {
            tmp.delete()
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
        authorOverride: String? = null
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
                val detectedAuthor = Regex("(?m)^\\s*作\\s*者\\s*[:：]\\s*(.+)$")
                    .find(decoded.text)?.groupValues?.get(1)?.trim()?.take(30)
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
        val bookDir = File(context.filesDir, "reader/books").apply { mkdirs() }
        val coverDir = File(context.filesDir, "reader/covers").apply { mkdirs() }
        val textFile = File(bookDir, "$id.txt")
        textFile.writeText(parsed.text, Charsets.UTF_8)
        var coverFile: String? = null
        parsed.cover?.let { bytes ->
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                val f = File(coverDir, "$id.img")
                f.writeBytes(bytes)
                coverFile = f.name
            }
        }
        val now = System.currentTimeMillis()
        val book = Book(
            id = id,
            title = parsed.title.take(80).ifBlank { fallbackTitle },
            author = parsed.author.take(50).ifBlank { "佚名" },
            format = parsed.format,
            textFile = textFile.name,
            coverFile = coverFile,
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

    private fun displayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun looksLikeZip(file: File): Boolean {
        return runCatching {
            file.inputStream().use { input: InputStream ->
                val b = ByteArray(4)
                input.read(b)
                b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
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
