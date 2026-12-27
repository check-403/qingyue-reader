package com.qingye.reader.data

import android.text.Html
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.net.URLDecoder
import java.util.zip.ZipFile

object EpubParser {
    private const val MAX_ENTRY_BYTES = 20L * 1024 * 1024

    data class Item(val id: String, val href: String, val mediaType: String, val properties: String)
    data class Parsed(
        val title: String,
        val author: String,
        val coverBytes: ByteArray?,
        val text: String,
        val chapters: List<Chapter>
    )

    private data class TocEntry(val fragment: String?, val label: String)

    fun parse(file: File, fallbackTitle: String): Parsed {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")
                ?: throw IllegalArgumentException("不是有效的 EPUB：缺少 container.xml")
            val containerXml = readEntryBytes(zip, container).toString(Charsets.UTF_8)
            val opfPathRaw = Regex("""<rootfile[^>]*full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(containerXml)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("不是有效的 EPUB：缺少 OPF")
            val opfPath = decodeHref(opfPathRaw)

            val opfEntry = zip.getEntry(opfPath) ?: zip.getEntry(opfPathRaw)
                ?: throw IllegalArgumentException("EPUB 内容缺失")
            val opfXml = readEntryBytes(zip, opfEntry).toString(Charsets.UTF_8)
            val baseDir = opfPath.substringBeforeLast('/', "")

            var title = ""
            var author = ""
            var coverId: String? = null
            val manifest = LinkedHashMap<String, Item>()
            val spine = ArrayList<String>()

            val parser = newParser(opfXml)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.localName()) {
                        "title" -> if (title.isBlank()) title = parser.nextText().trim()
                        "creator" -> if (author.isBlank()) author = parser.nextText().trim()
                        "meta" -> {
                            val name = parser.getAttributeValue(null, "name")
                            if (name == "cover") coverId = parser.getAttributeValue(null, "content")
                        }
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id") ?: ""
                            val href = parser.getAttributeValue(null, "href") ?: ""
                            val media = parser.getAttributeValue(null, "media-type") ?: ""
                            val props = parser.getAttributeValue(null, "properties") ?: ""
                            if (id.isNotBlank() && href.isNotBlank()) {
                                manifest[id] = Item(id, resolve(baseDir, href), media, props)
                            }
                        }
                        "itemref" -> {
                            val idref = parser.getAttributeValue(null, "idref")
                            if (!idref.isNullOrBlank()) spine.add(idref)
                        }
                    }
                }
                event = parser.next()
            }

            val tocEntries = LinkedHashMap<String, MutableList<TocEntry>>()
            fun addToc(base: String, rawHref: String, label: String) {
                val cleanLabel = label.take(60).trim()
                if (cleanLabel.isBlank() || rawHref.isBlank()) return
                val frag = rawHref.substringAfter('#', "").takeIf { it.isNotBlank() }?.let { decodeHref(it) }
                val full = resolve(base, rawHref)
                if (full.isBlank()) return
                val list = tocEntries.getOrPut(full) { ArrayList() }
                if (list.none { it.fragment == frag && it.label == cleanLabel }) {
                    list.add(TocEntry(frag, cleanLabel))
                }
            }

            val navItem = manifest.values.firstOrNull { it.properties.split(' ').contains("nav") }
            if (navItem != null) {
                readZipText(zip, navItem.href)?.let { nav ->
                    val navDir = navItem.href.substringBeforeLast('/', "")
                    Regex(
                        """<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
                        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                    ).findAll(nav).forEach { m ->
                        addToc(navDir, m.groupValues[1], titleText(m.groupValues[2]))
                    }
                }
            }
            if (tocEntries.isEmpty()) {
                val ncx = manifest.values.firstOrNull { it.mediaType.contains("dtbncx") }
                    ?: manifest.values.firstOrNull { it.href.endsWith(".ncx", true) }
                if (ncx != null) {
                    val ncxDir = ncx.href.substringBeforeLast('/', "")
                    readZipText(zip, ncx.href)?.let { ncxXml ->
                        readNcx(ncxXml).forEach { (href, label) ->
                            addToc(ncxDir, href, label)
                        }
                    }
                }
            }

            val ordered = spine.mapNotNull { manifest[it] }.ifEmpty {
                manifest.values.filter {
                    it.mediaType.contains("html") || it.href.endsWith(".xhtml", true) || it.href.endsWith(".html", true)
                }
            }

            val parts = ArrayList<Pair<String, String>>()
            ordered.forEach { item ->
                if (!(item.mediaType.contains("html") || item.href.endsWith(".xhtml", true) || item.href.endsWith(".html", true))) {
                    return@forEach
                }
                val raw = readZipText(zip, item.href) ?: return@forEach
                val entries = tocEntries[item.href].orEmpty()
                val sliced = splitByAnchors(raw, entries)
                if (sliced != null) {
                    sliced.forEach { (sliceTitle, sliceHtml) ->
                        val body = htmlToText(sliceHtml, sliceTitle)
                        if (hasReadableContent(body)) {
                            parts.add(sliceTitle to body)
                        }
                    }
                } else {
                    var chapterTitle = entries.firstOrNull()?.label ?: headingText(raw) ?: "第 ${parts.size + 1} 章"
                    if (chapterTitle.isBlank()) chapterTitle = "第 ${parts.size + 1} 章"
                    val body = htmlToText(raw, chapterTitle)
                    if (hasReadableContent(body)) {
                        parts.add(chapterTitle to body)
                    }
                }
            }
            if (parts.isEmpty()) throw IllegalArgumentException("没有读到 EPUB 正文")

            val sb = StringBuilder()
            val chapters = ArrayList<Chapter>()
            parts.forEachIndexed { index, (chapterTitle, body) ->
                if (sb.isNotEmpty()) sb.append("\n\n")
                val start = sb.length
                sb.append(body)
                chapters.add(Chapter(index, chapterTitle, start, sb.length))
            }

            var cover: ByteArray? = null
            val coverItem = manifest[coverId] ?: manifest.values.firstOrNull {
                it.properties.split(' ').contains("cover-image")
            } ?: manifest.values.firstOrNull { it.mediaType.startsWith("image") && it.href.contains("cover", true) }
            if (coverItem != null) {
                cover = runCatching { readZipBytes(zip, coverItem.href) }.getOrNull()
            }

            return Parsed(
                title = title.ifBlank { fallbackTitle },
                author = author.ifBlank { "佚名" },
                coverBytes = cover,
                text = sb.toString(),
                chapters = chapters
            )
        }
    }

    private fun hasReadableContent(body: String): Boolean =
        body.any { it.isLetterOrDigit() || it.code > 0x2E80 }

    private fun splitByAnchors(raw: String, entries: List<TocEntry>): List<Pair<String, String>>? {
        val anchored = entries.filter { !it.fragment.isNullOrBlank() }
        if (anchored.size < 2) return null

        val seen = HashSet<String>()
        val positions = ArrayList<Triple<Int, String, String>>() // pos, fragment, label
        for (e in anchored) {
            val frag = e.fragment ?: continue
            if (!seen.add(frag)) continue
            val regex = Regex("""<[^>]*\b(?:id|name)\s*=\s*["']${Regex.escape(frag)}["'][^>]*>""", RegexOption.IGNORE_CASE)
            val m = regex.find(raw) ?: continue
            positions.add(Triple(m.range.first, frag, e.label))
        }
        if (positions.size < 2) return null
        positions.sortBy { it.first }

        val out = ArrayList<Pair<String, String>>()
        val firstPos = positions.first().first
        if (firstPos > 0) {
            val preludeHtml = raw.substring(0, firstPos)
            val preludeText = htmlToText(preludeHtml, "")
            if (hasReadableContent(preludeText)) {
                val preludeTitle = entries.firstOrNull { it.fragment == null }?.label
                    ?: headingText(preludeHtml) ?: "前言"
                out.add(preludeTitle to preludeHtml)
            }
        }
        for (i in positions.indices) {
            val start = positions[i].first
            val end = if (i + 1 < positions.size) positions[i + 1].first else raw.length
            out.add(positions[i].third to raw.substring(start, end))
        }
        return out
    }

    private fun newParser(xml: String): XmlPullParser {
        val parser = runCatching {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            factory.newPullParser()
        }.getOrElse {
            // Android unit test 中 XmlPullParserFactory 是 Stub，回退到 kxml2
            val cls = Class.forName("org.kxml2.io.KXmlParser")
            cls.getDeclaredConstructor().newInstance() as XmlPullParser
        }
        parser.setInput(StringReader(xml))
        return parser
    }

    private fun XmlPullParser.localName(): String = name.substringAfter(':')

    private fun decodeHref(path: String): String =
        runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)

    private fun findEntry(zip: ZipFile, path: String) =
        zip.getEntry(path)
            ?: zip.getEntry(decodeHref(path))
            ?: zip.getEntry(path.replace("%20", " "))

    private fun readEntryBytes(zip: ZipFile, entry: java.util.zip.ZipEntry): ByteArray {
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_ENTRY_BYTES) {
                    throw IllegalArgumentException("EPUB 内单文件过大")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun readZipBytes(zip: ZipFile, path: String): ByteArray? {
        val entry = findEntry(zip, path) ?: return null
        return readEntryBytes(zip, entry)
    }

    private fun readZipText(zip: ZipFile, path: String): String? {
        val bytes = readZipBytes(zip, path) ?: return null
        return TextDecoder.decode(bytes).text
    }

    private fun resolve(baseDir: String, href: String): String {
        val clean = decodeHref(href.substringBefore('#').replace("\\", "/"))
        if (clean.startsWith("/")) return clean.trimStart('/')
        val parts = ArrayList<String>()
        (if (baseDir.isBlank()) emptyList() else baseDir.split('/')).forEach {
            if (it.isNotEmpty()) parts.add(it)
        }
        clean.split('/').forEach {
            when (it) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(it)
            }
        }
        return parts.joinToString("/")
    }

    internal fun readNcx(xml: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val stack = ArrayList<String>()
        val parser = newParser(xml)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.localName()) {
                    "navPoint" -> stack.add("")
                    "text" -> {
                        val t = parser.nextText().trim()
                        if (stack.isNotEmpty()) stack[stack.lastIndex] = t
                    }
                    "content" -> {
                        val src = parser.getAttributeValue(null, "src") ?: ""
                        val label = stack.lastOrNull().orEmpty()
                        if (src.isNotBlank() && label.isNotBlank()) out.add(src to label)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.localName() == "navPoint" && stack.isNotEmpty()) {
                        stack.removeAt(stack.lastIndex)
                    }
                }
            }
            event = parser.next()
        }
        return out
    }

    private fun headingText(html: String): String? {
        for (tag in listOf("h1", "h2", "h3")) {
            val m = Regex("<$tag\\b[^>]*>(.*?)</$tag>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
            if (m != null) {
                val t = titleText(m.groupValues[1])
                if (t.isNotBlank()) return t.take(60)
            }
        }
        val tm = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
        return tm?.let { titleText(it.groupValues[1]).takeIf { s -> s.isNotBlank() }?.take(60) }
    }

    internal fun htmlToText(html: String, chapterTitle: String): String {
        var s = html
        s = s.replace(Regex("<\\?xml.*?\\?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        s = s.replace(Regex("<head\\b.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<script\\b.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<style\\b.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<svg\\b.*?</svg>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<nav\\b.*?</nav>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        s = s.replace(
            Regex("</?(?:p|div|li|h[1-6]|blockquote|dd|dt|tr|pre|section|article)\\b[^>]*>", RegexOption.IGNORE_CASE),
            "\n"
        )

        val blocks = s.split('\n')
            .map { plainText(it) }
            .filter { it.isNotBlank() }
            .toMutableList()
        if (blocks.isEmpty()) return ""
        val titleKey = normalizeKey(chapterTitle)
        if (titleKey.isNotEmpty() && blocks.isNotEmpty() && normalizeKey(blocks.first()) == titleKey) {
            blocks.removeAt(0)
        }
        return blocks.joinToString("\n")
    }

    private fun normalizeKey(s: String): String =
        s.replace(Regex("[\\s\\u3000]+"), "").trim()

    internal fun decodeHtmlEntities(input: String): String {
        return runCatching {
            Html.fromHtml(input, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrElse {
            var s = input
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&hellip;", "…")
                .replace("&ldquo;", "“")
                .replace("&rdquo;", "”")
                .replace("&lsquo;", "‘")
                .replace("&rsquo;", "’")
                .replace("&copy;", "©")
            s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
            s = Regex("&#(\\d+);").replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
            s.replace("&amp;", "&")
        }
    }

    private fun titleText(fragment: String): String {
        val noTags = fragment.replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(noTags)
            .replace('\u00A0', ' ')
            .replace(Regex("[\\s\\u3000]+"), " ")
            .trim()
    }

    private fun plainText(fragment: String): String {
        val noTags = fragment.replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(noTags)
            .replace('\u00A0', ' ')
            .replace(Regex("[\\t\\x0B\\f ]+"), " ")
            .replace(Regex("\\s*\\n\\s*"), " ")
            .replace(
                Regex("(?<=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef])\\s+(?=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef])"),
                ""
            )
            .trim()
    }
}
