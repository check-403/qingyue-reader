package com.qingye.reader.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryStore(private val context: Context) {
    private val root = File(context.filesDir, "reader").apply { mkdirs() }
    private val booksDir = File(root, "books").apply { mkdirs() }
    private val coversDir = File(root, "covers").apply { mkdirs() }
    private val jsonFile = File(root, "library.json")
    private val ioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val saveLock = Any()
    private val writeLock = Any()
    private var saveJob: Job? = null
    private val chapterCache = ConcurrentHashMap<String, List<Chapter>>()

    var data by mutableStateOf(load())
        private set

    fun update(block: (LibraryData) -> LibraryData) {
        val next = block(data)
        if (next != data) {
            data = next
            scheduleSave()
        }
    }

    /** 非阻塞异步立即落盘，避免在 MainActivity.onPause / 退出阅读页时卡住主线程 */
    fun flush() {
        val snapshot = data
        synchronized(saveLock) {
            saveJob?.cancel()
            saveJob = scope.launch {
                withContext(NonCancellable) { writeNow(snapshot) }
            }
        }
    }

    /** 供 BackupManager 等协程调用：确保最新快照同步落盘后再打包 */
    suspend fun flushAwait() {
        val snapshot = withContext(Dispatchers.Main.immediate) { data }
        synchronized(saveLock) {
            saveJob?.cancel()
            saveJob = null
        }
        withContext(ioDispatcher + NonCancellable) {
            writeNow(snapshot)
        }
    }

    private fun scheduleSave() {
        val snapshot = data
        synchronized(saveLock) {
            saveJob?.cancel()
            saveJob = scope.launch {
                delay(220)
                withContext(NonCancellable) { writeNow(snapshot) }
            }
        }
    }

    private fun writeNow(snapshot: LibraryData) {
        synchronized(writeLock) {
            try {
                val bytes = LibraryJson.toJson(snapshot).toString().toByteArray(Charsets.UTF_8)
                val tmp = File(root, "library.json.tmp")
                FileOutputStream(tmp).use { out ->
                    out.write(bytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                if (!tmp.renameTo(jsonFile)) {
                    FileOutputStream(jsonFile).use { out ->
                        out.write(bytes)
                        out.flush()
                        runCatching { out.fd.sync() }
                    }
                    tmp.delete()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun load(): LibraryData {
        if (!jsonFile.exists()) return LibraryData()
        return try {
            LibraryJson.fromJson(JSONObject(jsonFile.readText()))
        } catch (e: Exception) {
            runCatching { jsonFile.renameTo(File(root, "library.bad.${System.currentTimeMillis()}.json")) }
            LibraryData()
        }
    }

    fun textFile(book: Book): File = File(booksDir, book.textFile)
    fun chaptersFile(book: Book): File = File(booksDir, "${book.id}.chapters.json")
    fun coverFile(book: Book): File? = book.coverFile?.let { File(coversDir, it) }?.takeIf { it.exists() }

    fun newBookPaths(id: String): Pair<File, File> = File(booksDir, "$id.txt") to File(coversDir, "$id.img")

    fun addBook(book: Book, chapters: List<Chapter>) {
        saveChapters(book.id, chapters)
        update { it.copy(books = it.books.filterNot { b -> b.id == book.id } + book) }
    }

    fun updateBook(book: Book) {
        update { d -> d.copy(books = d.books.map { if (it.id == book.id) book else it }) }
    }

    fun deleteBooks(ids: Set<String>) {
        val books = data.books.filter { it.id in ids }
        books.forEach { b ->
            textFile(b).delete()
            chaptersFile(b).delete()
            coverFile(b)?.delete()
            chapterCache.remove(b.id)
        }
        update { d ->
            d.copy(
                books = d.books.filterNot { it.id in ids },
                highlights = d.highlights.filterNot { it.bookId in ids },
                bookmarks = d.bookmarks.filterNot { it.bookId in ids },
                stats = d.stats
            )
        }
    }

    fun setProgress(bookId: String, chapter: Int, charOffset: Int, percent: Float, finished: Boolean = false) {
        val p = percent.coerceIn(0f, 1f)
        update { d ->
            d.copy(books = d.books.map { b ->
                if (b.id != bookId) b else b.copy(
                    progressChapter = chapter,
                    progressChar = charOffset,
                    percent = p,
                    lastReadAt = System.currentTimeMillis(),
                    finished = finished || p >= 0.999f
                )
            })
        }
    }

    fun applyCleanedChapters(bookId: String, cleaned: ChapterSplitter.CleanedChapters) {
        if (!cleaned.changed) return
        update { d ->
            d.copy(
                books = d.books.map { b ->
                    if (b.id != bookId) b else b.copy(
                        chapterCount = cleaned.chapters.size,
                        progressChapter = cleaned.progressChapter,
                        progressChar = cleaned.progressChar
                    )
                },
                highlights = ChapterSplitter.remapHighlights(d.highlights, bookId, cleaned.indexMap),
                bookmarks = ChapterSplitter.remapBookmarks(d.bookmarks, bookId, cleaned.indexMap)
            )
        }
    }

    fun togglePin(bookId: String) {
        update { d -> d.copy(books = d.books.map { if (it.id == bookId) it.copy(pinned = !it.pinned) else it }) }
    }

    fun setPinned(ids: Set<String>, pinned: Boolean) {
        update { d -> d.copy(books = d.books.map { if (it.id in ids) it.copy(pinned = pinned) else it }) }
    }

    fun setFinished(ids: Set<String>, finished: Boolean) {
        val now = System.currentTimeMillis()
        update { d ->
            d.copy(books = d.books.map { b ->
                if (b.id !in ids) b
                else if (finished) b.copy(percent = 1f, finished = true, lastReadAt = now)
                else b.copy(progressChapter = 0, progressChar = 0, percent = 0f, finished = false)
            })
        }
    }

    fun setGroup(ids: Set<String>, groupId: String?) {
        update { d -> d.copy(books = d.books.map { if (it.id in ids) it.copy(groupId = groupId) else it }) }
    }

    fun addGroup(name: String): ShelfGroup {
        val g = ShelfGroup(UUID.randomUUID().toString(), name.trim(), System.currentTimeMillis())
        update { it.copy(groups = it.groups + g) }
        return g
    }

    fun renameGroup(id: String, name: String) {
        update { d -> d.copy(groups = d.groups.map { if (it.id == id) it.copy(name = name.trim()) else it }) }
    }

    fun deleteGroup(id: String) {
        update { d ->
            d.copy(
                groups = d.groups.filterNot { it.id == id },
                books = d.books.map { if (it.groupId == id) it.copy(groupId = null) else it }
            )
        }
    }

    fun addHighlight(h: Highlight) {
        update { it.copy(highlights = it.highlights + h) }
    }

    fun updateHighlight(h: Highlight) {
        update { d -> d.copy(highlights = d.highlights.map { if (it.id == h.id) h else it }) }
    }

    fun deleteHighlight(id: String) {
        update { d -> d.copy(highlights = d.highlights.filterNot { it.id == id }) }
    }

    fun addBookmark(b: Bookmark) {
        update { it.copy(bookmarks = it.bookmarks + b) }
    }

    fun deleteBookmark(id: String) {
        update { d -> d.copy(bookmarks = d.bookmarks.filterNot { it.id == id }) }
    }

    fun addReadingSeconds(bookId: String, seconds: Long) {
        if (seconds <= 0) return
        val day = LocalDate.now().toString()
        update { d ->
            val existing = d.stats.firstOrNull { it.date == day && it.bookId == bookId }
            val stats = if (existing == null) {
                d.stats + ReadingStat(day, bookId, seconds)
            } else {
                d.stats.map { if (it === existing) it.copy(seconds = it.seconds + seconds) else it }
            }
            d.copy(
                stats = stats,
                books = d.books.map { if (it.id == bookId) it.copy(readingSeconds = it.readingSeconds + seconds) else it }
            )
        }
    }

    fun saveChapters(bookId: String, chapters: List<Chapter>) {
        chapterCache[bookId] = chapters
        try {
            val arr = JSONArray()
            chapters.forEach {
                arr.put(JSONObject().apply {
                    put("index", it.index)
                    put("title", it.title)
                    put("start", it.start)
                    put("end", it.end)
                })
            }
            File(booksDir, "$bookId.chapters.json").writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun loadChapters(bookId: String): List<Chapter> {
        chapterCache[bookId]?.let { return it }
        val f = File(booksDir, "$bookId.chapters.json")
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val list = ArrayList<Chapter>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Chapter(
                        index = o.optInt("index", i),
                        title = o.optString("title", "第 ${i + 1} 章"),
                        start = o.optInt("start"),
                        end = o.optInt("end")
                    )
                )
            }
            chapterCache[bookId] = list
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun readText(book: Book): String = runCatching { textFile(book).readText() }.getOrDefault("")

    fun bookById(id: String): Book? = data.books.firstOrNull { it.id == id }

    fun highlightsFor(bookId: String): List<Highlight> = data.highlights.filter { it.bookId == bookId }
    fun bookmarksFor(bookId: String): List<Bookmark> = data.bookmarks.filter { it.bookId == bookId }

    fun todaySeconds(): Long {
        val day = LocalDate.now().toString()
        return data.stats.filter { it.date == day }.sumOf { it.seconds }
    }

    fun weekSeconds(): Long {
        val today = LocalDate.now()
        val start = today.minusDays(6).toString()
        return data.stats.filter { it.date >= start && it.date <= today.toString() }.sumOf { it.seconds }
    }

    fun secondsOn(date: LocalDate): Long = data.stats.filter { it.date == date.toString() }.sumOf { it.seconds }


    suspend fun restoreFromBackup(json: String, extractedRoot: File) {
        val parsed = withContext(ioDispatcher) {
            val dataObj = LibraryJson.fromJson(JSONObject(json))
            for (b in dataObj.books) {
                if (!LibraryJson.isSafeFileName(b.textFile)) {
                    throw IllegalStateException("备份文件名异常")
                }
                val cover = b.coverFile
                if (cover != null && !LibraryJson.isSafeFileName(cover)) {
                    throw IllegalStateException("备份文件名异常")
                }
            }
            val srcBooks = File(extractedRoot, "books")
            if (srcBooks.exists()) {
                srcBooks.copyRecursively(booksDir, overwrite = true)
            }
            val srcCovers = File(extractedRoot, "covers")
            if (srcCovers.exists()) {
                srcCovers.copyRecursively(coversDir, overwrite = true)
            }
            writeNow(dataObj)
            dataObj
        }
        withContext(Dispatchers.Main.immediate) {
            synchronized(saveLock) {
                saveJob?.cancel()
                saveJob = null
            }
            chapterCache.clear()
            data = parsed
        }
    }

    fun replaceAll(newData: LibraryData) {
        update { newData }
    }

    fun clearAll() {
        data.books.forEach { b ->
            textFile(b).delete()
            chaptersFile(b).delete()
            coverFile(b)?.delete()
        }
        chapterCache.clear()
        update { LibraryData() }
    }
}

object LibraryJson {
    fun isSafeFileName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        if (name == "." || name.indexOf('\u0000') >= 0) return false
        return true
    }

    fun toJson(data: LibraryData): JSONObject = JSONObject().apply {
        put("version", 1)
        put("books", JSONArray().apply { data.books.forEach { put(it.toJson()) } })
        put("groups", JSONArray().apply { data.groups.forEach { put(it.toJson()) } })
        put("highlights", JSONArray().apply { data.highlights.forEach { put(it.toJson()) } })
        put("bookmarks", JSONArray().apply { data.bookmarks.forEach { put(it.toJson()) } })
        put("stats", JSONArray().apply { data.stats.forEach { put(it.toJson()) } })
    }

    private fun Book.toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("author", author); put("format", format)
        put("textFile", textFile)
        put("sourcePath", sourcePath ?: JSONObject.NULL)
        put("coverFile", coverFile ?: JSONObject.NULL)
        put("hash", hash); put("sizeBytes", sizeBytes); put("addedAt", addedAt)
        put("lastReadAt", lastReadAt); put("chapterCount", chapterCount); put("charCount", charCount)
        put("progressChapter", progressChapter); put("progressChar", progressChar)
        put("percent", percent.toDouble()); put("finished", finished)
        put("groupId", groupId ?: JSONObject.NULL); put("pinned", pinned)
        put("readingSeconds", readingSeconds)
    }

    private fun ShelfGroup.toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("createdAt", createdAt)
    }

    private fun Highlight.toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("bookId", bookId); put("chapterIndex", chapterIndex)
        put("start", start); put("end", end); put("color", color); put("note", note)
        put("chapterTitle", chapterTitle); put("snippet", snippet); put("createdAt", createdAt)
    }

    private fun Bookmark.toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("bookId", bookId); put("chapterIndex", chapterIndex)
        put("charOffset", charOffset); put("percent", percent.toDouble())
        put("chapterTitle", chapterTitle); put("snippet", snippet); put("createdAt", createdAt)
    }

    private fun ReadingStat.toJson(): JSONObject = JSONObject().apply {
        put("date", date); put("bookId", bookId); put("seconds", seconds)
    }

    fun fromJson(o: JSONObject): LibraryData {
        fun arr(name: String): JSONArray = o.optJSONArray(name) ?: JSONArray()
        val books = ArrayList<Book>()
        val bArr = arr("books")
        for (i in 0 until bArr.length()) {
            val b = bArr.optJSONObject(i) ?: continue
            books.add(
                Book(
                    id = b.optString("id"),
                    title = b.optString("title", "未命名"),
                    author = b.optString("author", "佚名"),
                    format = b.optString("format", "TXT"),
                    textFile = b.optString("textFile"),
                    sourcePath = if (b.isNull("sourcePath")) null else b.optString("sourcePath").takeIf { it.isNotBlank() },
                    coverFile = if (b.isNull("coverFile")) null else b.optString("coverFile").takeIf { it.isNotBlank() },
                    hash = b.optString("hash"),
                    sizeBytes = b.optLong("sizeBytes"),
                    addedAt = b.optLong("addedAt"),
                    lastReadAt = b.optLong("lastReadAt"),
                    chapterCount = b.optInt("chapterCount"),
                    charCount = b.optInt("charCount"),
                    progressChapter = b.optInt("progressChapter"),
                    progressChar = b.optInt("progressChar"),
                    percent = b.optDouble("percent", 0.0).toFloat(),
                    finished = b.optBoolean("finished"),
                    groupId = if (b.isNull("groupId")) null else b.optString("groupId").takeIf { it.isNotBlank() },
                    pinned = b.optBoolean("pinned"),
                    readingSeconds = b.optLong("readingSeconds")
                )
            )
        }
        val groups = ArrayList<ShelfGroup>()
        val gArr = arr("groups")
        for (i in 0 until gArr.length()) {
            val g = gArr.optJSONObject(i) ?: continue
            groups.add(ShelfGroup(g.optString("id"), g.optString("name"), g.optLong("createdAt")))
        }
        val highlights = ArrayList<Highlight>()
        val hArr = arr("highlights")
        for (i in 0 until hArr.length()) {
            val h = hArr.optJSONObject(i) ?: continue
            highlights.add(
                Highlight(
                    id = h.optString("id"), bookId = h.optString("bookId"),
                    chapterIndex = h.optInt("chapterIndex"), start = h.optInt("start"), end = h.optInt("end"),
                    color = h.optInt("color"), note = h.optString("note"),
                    chapterTitle = h.optString("chapterTitle"), snippet = h.optString("snippet"),
                    createdAt = h.optLong("createdAt")
                )
            )
        }
        val bookmarks = ArrayList<Bookmark>()
        val mArr = arr("bookmarks")
        for (i in 0 until mArr.length()) {
            val m = mArr.optJSONObject(i) ?: continue
            bookmarks.add(
                Bookmark(
                    id = m.optString("id"), bookId = m.optString("bookId"),
                    chapterIndex = m.optInt("chapterIndex"), charOffset = m.optInt("charOffset"),
                    percent = m.optDouble("percent", 0.0).toFloat(),
                    chapterTitle = m.optString("chapterTitle"), snippet = m.optString("snippet"),
                    createdAt = m.optLong("createdAt")
                )
            )
        }
        val stats = ArrayList<ReadingStat>()
        val sArr = arr("stats")
        for (i in 0 until sArr.length()) {
            val s = sArr.optJSONObject(i) ?: continue
            stats.add(ReadingStat(s.optString("date"), s.optString("bookId"), s.optLong("seconds")))
        }
        return LibraryData(books, groups, highlights, bookmarks, stats)
    }
}
