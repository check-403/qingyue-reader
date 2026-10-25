package com.qingye.reader.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object BackupManager {
    suspend fun export(context: Context, library: LibraryStore, uri: Uri): Int = withContext(Dispatchers.IO) {
        library.flush()
        val root = File(context.filesDir, "reader")
        val books = library.data.books
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("无法写入备份文件")
        ZipOutputStream(BufferedOutputStream(out)).use { zip ->
            fun add(file: File, entryName: String) {
                if (!file.exists() || !file.isFile) return
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
            add(File(root, "library.json"), "library.json")
            books.forEach { b ->
                add(File(root, "books/${b.textFile}"), "books/${b.textFile}")
                add(File(root, "books/${b.id}.chapters.json"), "books/${b.id}.chapters.json")
                b.coverFile?.let { add(File(root, "covers/$it"), "covers/$it") }
            }
        }
        books.size
    }

    suspend fun restore(context: Context, library: LibraryStore, uri: Uri): Int = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "restore_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取备份文件")
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                var total = 0L
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory && !name.startsWith("__MACOSX/")) {
                        val target = File(temp, name)
                        val canonical = target.canonicalPath
                        if (!canonical.startsWith(temp.canonicalPath + File.separator)) {
                            throw IllegalStateException("备份文件路径异常")
                        }
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buf)
                                if (n <= 0) break
                                total += n
                                if (total > 4L * 1024 * 1024 * 1024) throw IllegalStateException("备份文件过大")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            val jsonFile = File(temp, "library.json")
            if (!jsonFile.exists()) throw IllegalStateException("备份里没有书架数据")
            val json = jsonFile.readText()
            val obj = JSONObject(json)
            val books = obj.optJSONArray("books") ?: throw IllegalStateException("备份数据不完整")
            withContext(Dispatchers.Main) {
                library.restoreFromBackup(json, temp)
            }
            books.length()
        } finally {
            temp.deleteRecursively()
        }
    }
}
