package com.qingye.reader.data

import android.text.Html
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.util.zip.ZipFile

object EpubParser {
    data class Item(val id: String, val href: String, val mediaType: String, val properties: String)
    data class Parsed(
        val title: String,
        val author: String,
        val coverBytes: ByteArray?,
        val text: String,
        val chapters: List<Chapter>
    )

    fun parse(file: File, fallbackTitle: String): Parsed {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")
                ?: throw IllegalArgumentException("不是有效的 EPUB：缺少 container.xml")
            val containerXml = zip.getInputStream(container).bufferedReader().readText()
            val opfPath = Regex("<rootfile[^>]*full-path=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(containerXml)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("不是有效的 EPUB：缺少 OPF")

            val opfEntry = zip.getEntry(opfPath) ?: throw IllegalArgumentException("EPUB 内容缺失")
            val opfXml = zip.getInputStream(opfEntry).bufferedReader().readText()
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

            val tocMap = HashMap<String, String>()
            val navItem = manifest.values.firstOrNull { it.properties.split(' ').contains("nav") }
            if (navItem != null) {
                readZipText(zip, navItem.href)?.let { nav ->
                    val navDir = navItem.href.substringBeforeLast('/', "")
                    Regex("<a\\b[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .findAll(nav).forEach { m ->
                            val href = resolve(navDir, m.groupValues[1]).substringBefore('#')
                            val label = titleText(m.groupValues[2])
                            if (label.isNotBlank() && href.isNotBlank()) tocMap.putIfAbsent(href, label.take(60))
                        }
                }
            }
            if (tocMap.isEmpty()) {
                val ncx = manifest.values.firstOrNull { it.mediaType.contains("dtbncx") }
                    ?: manifest.values.firstOrNull { it.href.endsWith(".ncx", true) }
                if (ncx != null) {
                    readZipText(zip, ncx.href)?.let { ncxXml ->
                        readNcx(ncxXml).forEach { (href, label) ->
                            val full = resolve(ncx.href.substringBeforeLast('/', ""), href).substringBefore('#')
                            tocMap.putIfAbsent(full, label.take(60))
                        }
                    }
                }
            }

            val ordered = spine.mapNotNull { manifest[it] }.ifEmpty {
                manifest.values.filter { it.mediaType.contains("html") || it.href.endsWith(".xhtml") || it.href.endsWith(".html") }
            }

            val parts = ArrayList<Pair<String, String>>()
            ordered.forEachIndexed { idx, item ->
                if (!(item.mediaType.contains("html") || item.href.endsWith(".xhtml", true) || item.href.endsWith(".html", true))) return@forEachIndexed
                val raw = readZipText(zip, item.href) ?: return@forEachIndexed
                var chapterTitle = tocMap[item.href] ?: headingText(raw) ?: "第 ${parts.size + 1} 章"
                if (chapterTitle.isBlank()) chapterTitle = "第 ${parts.size + 1} 章"
                val body = htmlToText(raw, chapterTitle)
                if (body.count { it.isLetterOrDigit() || it.code > 0x2E80 } < 30) return@forEachIndexed
                parts.add(chapterTitle to body)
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
                cover = runCatching {
                    zip.getInputStream(zip.getEntry(coverItem.href) ?: throw IllegalStateException()).use { it.readBytes() }
                }.getOrNull()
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

    private fun newParser(xml: String): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newPullParser().apply { setInput(StringReader(xml)) }
    }

    private fun XmlPullParser.localName(): String = name.substringAfter(':')

    private fun readZipText(zip: ZipFile, path: String): String? {
        val entry = zip.getEntry(path) ?: zip.getEntry(path.replace("%20", " ")) ?: return null
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        return TextDecoder.decode(bytes).text
    }

    private fun resolve(baseDir: String, href: String): String {
        val clean = href.substringBefore('#').replace("\\", "/")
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

    private fun readNcx(xml: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val stack = ArrayList<String>()
        val parser = newParser(xml)
        var event = parser.eventType
        var currentText = ""
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.localName()) {
                    "navPoint" -> stack.add("")
                    "text" -> currentText = parser.nextText().trim()
                    "content" -> {
                        val src = parser.getAttributeValue(null, "src") ?: ""
                        val label = stack.lastOrNull { it.isNotBlank() } ?: currentText
                        if (src.isNotBlank() && label.isNotBlank()) out.add(src to label)
                        if (stack.isNotEmpty()) stack[stack.size - 1] = label
                    }
                }
                XmlPullParser.END_TAG -> if (parser.localName() == "navPoint" && stack.isNotEmpty()) stack.removeAt(stack.size - 1)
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

    private fun htmlToText(html: String, chapterTitle: String): String {
        var s = html
        s = s.replace(Regex("<\\?xml.*?\\?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        s = s.replace(Regex("<head\\b.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<script\\b.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<style\\b.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<svg\\b.*?</svg>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<nav\\b.*?</nav>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
        s = s.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")

        val blockRegex = Regex(
            "<(p|li|h[1-6]|blockquote|dd)\\b[^>]*>(.*?)</\\1>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val blocks = blockRegex.findAll(s).map { plainText(it.groupValues[2]) }
            .filter { it.isNotBlank() }
            .toMutableList()
        if (blocks.isEmpty()) {
            val plain = plainText(s.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " "))
            if (plain.isBlank()) return ""
            return plain
        }
        val titleKey = normalizeKey(chapterTitle)
        if (blocks.isNotEmpty() && normalizeKey(blocks.first()) == titleKey) {
            blocks.removeAt(0)
        }
        return blocks.joinToString("\n")
    }

    private fun normalizeKey(s: String): String =
        s.replace(Regex("[\\s\\u3000]+"), "").trim()

    private fun titleText(fragment: String): String {
        val noTags = fragment.replace(Regex("<[^>]+>"), " ")
        return runCatching { Html.fromHtml(noTags, Html.FROM_HTML_MODE_LEGACY).toString() }
            .getOrDefault(noTags)
            .replace('\u00A0', ' ')
            .replace(Regex("[\\s\\u3000]+"), " ")
            .trim()
    }

    private fun plainText(fragment: String): String {
        val noTags = fragment.replace(Regex("<[^>]+>"), " ")
        return runCatching { Html.fromHtml(noTags, Html.FROM_HTML_MODE_LEGACY).toString() }
            .getOrDefault(noTags)
            .replace('\u00A0', ' ')
            .replace(Regex("[\\t\\x0B\\f ]+"), " ")
            .replace(Regex("\\s*\\n\\s*"), " ")
            .replace(Regex("(?<=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef])\\s+(?=[\\u4e00-\\u9fff\\u3000-\\u303f\\uff00-\\uffef])"), "")
            .trim()
    }
}
