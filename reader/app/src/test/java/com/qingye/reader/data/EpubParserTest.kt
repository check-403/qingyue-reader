package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {

    private fun writeEpub(entries: Map<String, String>): File {
        val file = Files.createTempFile("qingyue-test-", ".epub").toFile()
        file.deleteOnExit()
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun readNcxReturnsChildTitlesInsteadOfParentVolume() {
        val ncx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
              <navMap>
                <navPoint id="v1" playOrder="1">
                  <navLabel><text>第一卷 山海</text></navLabel>
                  <content src="vol1.xhtml"/>
                  <navPoint id="c1" playOrder="2">
                    <navLabel><text>第一章 来客</text></navLabel>
                    <content src="ch1.xhtml"/>
                  </navPoint>
                  <navPoint id="c2" playOrder="3">
                    <navLabel><text>第二章 归人</text></navLabel>
                    <content src="ch2.xhtml"/>
                  </navPoint>
                </navPoint>
              </navMap>
            </ncx>
        """.trimIndent()
        val parsed = EpubParser.readNcx(ncx)
        assertEquals(
            listOf(
                "vol1.xhtml" to "第一卷 山海",
                "ch1.xhtml" to "第一章 来客",
                "ch2.xhtml" to "第二章 归人"
            ),
            parsed
        )
    }

    @Test
    fun htmlToTextHandlesDivsBrAndNestedBlockquote() {
        val html = """
            <html>
              <head><title>测试章</title></head>
              <body>
                <div>第一段<br/>第二行</div>
                <blockquote><p>引用段落</p></blockquote>
                <p>末尾&nbsp;&ldquo;你好&rdquo;&amp;世界</p>
              </body>
            </html>
        """.trimIndent()
        val text = EpubParser.htmlToText(html, "第一章")
        val lines = text.lines()
        assertEquals(listOf("第一段", "第二行", "引用段落", "末尾 “你好”&世界"), lines)
    }

    @Test
    fun parseSupportsSingleQuotedContainerPercentEncodedPathsAndShortChapter() {
        val ch1Name = "第一章.xhtml"
        val encodedHref = URLEncoder.encode(ch1Name, "UTF-8")
        val epub = writeEpub(
            mapOf(
                "META-INF/container.xml" to """
                    <?xml version='1.0'?>
                    <container version='1.0' xmlns='urn:oasis:names:tc:opendocument:xmlns:container'>
                      <rootfiles>
                        <rootfile full-path='OEBPS/content.opf' media-type='application/oebps-package+xml'/>
                      </rootfiles>
                    </container>
                """.trimIndent(),
                "OEBPS/content.opf" to """
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>测试集</dc:title>
                        <dc:creator>青梧</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="v1" href="vol1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="c1" href="$encodedHref" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="v1"/>
                        <itemref idref="c1"/>
                      </spine>
                    </package>
                """.trimIndent(),
                "OEBPS/toc.ncx" to """
                    <ncx version="2005-1">
                      <navMap>
                        <navPoint id="v1">
                          <navLabel><text>第一卷</text></navLabel>
                          <content src="vol1.xhtml"/>
                          <navPoint id="c1">
                            <navLabel><text>序诗</text></navLabel>
                            <content src="$encodedHref"/>
                          </navPoint>
                        </navPoint>
                      </navMap>
                    </ncx>
                """.trimIndent(),
                "OEBPS/vol1.xhtml" to "<html><body><p>卷首题记。</p></body></html>",
                "OEBPS/$ch1Name" to "<html><body><div>夜深灯暖。</div></body></html>"
            )
        )
        val parsed = EpubParser.parse(epub, "默认标题")
        assertEquals("测试集", parsed.title)
        assertEquals("青梧", parsed.author)
        assertEquals(2, parsed.chapters.size)
        assertEquals("第一卷", parsed.chapters[0].title)
        assertEquals("序诗", parsed.chapters[1].title)
        assertTrue(parsed.text.contains("夜深灯暖。"))
    }

    @Test
    fun parseSplitsSingleXhtmlByMultipleTocAnchors() {
        val epub = writeEpub(
            mapOf(
                "META-INF/container.xml" to """
                    <container version="1.0"><rootfiles>
                      <rootfile full-path="content.opf"/>
                    </rootfiles></container>
                """.trimIndent(),
                "content.opf" to """
                    <package version="3.0">
                      <metadata><title>合集</title></metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="all" href="all.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine><itemref idref="all"/></spine>
                    </package>
                """.trimIndent(),
                "nav.xhtml" to """
                    <html xmlns="http://www.w3.org/1999/xhtml"><body><nav>
                      <ol>
                        <li><a href="all.xhtml#c1">甲篇</a></li>
                        <li><a href="all.xhtml#c2">乙篇</a></li>
                      </ol>
                    </nav></body></html>
                """.trimIndent(),
                "all.xhtml" to """
                    <html><body>
                      <h2 id="c1">甲篇</h2>
                      <p>甲篇第一段内容。</p>
                      <h2 id="c2">乙篇</h2>
                      <p>乙篇第一段内容。</p>
                    </body></html>
                """.trimIndent()
            )
        )
        val parsed = EpubParser.parse(epub, "合集")
        assertEquals(2, parsed.chapters.size)
        assertEquals("甲篇", parsed.chapters[0].title)
        assertEquals("乙篇", parsed.chapters[1].title)
        assertTrue(parsed.text.substring(parsed.chapters[0].start, parsed.chapters[0].end).contains("甲篇第一段"))
        assertTrue(parsed.text.substring(parsed.chapters[1].start, parsed.chapters[1].end).contains("乙篇第一段"))
    }
}
