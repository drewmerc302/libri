package libri.engine

import libri.engine.book.BookSession
import libri.engine.book.TextBooks
import libri.engine.css.CssParser
import libri.engine.css.Selector
import libri.engine.css.StyleSheet
import libri.engine.io.ArraySource
import libri.engine.io.BookError
import libri.engine.io.Limits
import libri.engine.layout.ChapterLayout
import libri.engine.layout.LayoutSpec
import libri.engine.pages.PdfBroken
import libri.engine.pages.PdfFile
import libri.engine.pages.PdfLinks
import libri.engine.pages.PdfOutline
import libri.engine.pages.PdfRef
import libri.engine.pages.PdfScans
import libri.engine.xml.Dom
import libri.engine.xml.HtmlParser
import libri.engine.xml.Name
import libri.engine.xml.XmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * Nesting a book controls, a hundred thousand deep. On Kotlin/Native a stack overflow ends the process, so every walk that
 * recurses per level is bounded by a limit ([Limits]) instead of by the catches of StackOverflowError that still help on the
 * JVM. Each case here runs on a thread with the stack of an iOS background thread (512 KB) and goes straight to the code that
 * would overflow, where it can, so a catch further up cannot hide an overflow that the limits should have prevented.
 */
class DepthTest {
    private val n = 100_000
    private val phone = LayoutSpec(300f, 600f, 16f, "serif")

    /** Runs `work` on a thread with 512 KB of stack, rethrowing what it threw: a StackOverflowError fails the test. */
    private fun <T> small(work: () -> T): T {
        var result: Result<T>? = null
        val t = Thread(null, { result = runCatching(work) }, "ios-background", 512 * 1024)
        t.start()
        t.join()
        return result!!.getOrThrow()
    }

    private fun depth(dom: Dom): Int {
        var deepest = 0
        for (node in 1 until dom.size) {
            var d = 0
            var p = node
            while (p != 0) { p = dom.parent[p]; d++ }
            if (d > deepest) deepest = d
        }
        return deepest
    }

    /** Opens `bytes` and lays out every chapter; the rows laid out, and the longest nest of a chapter's tree. */
    private fun layOut(bytes: ByteArray): Pair<Int, Int> = small {
        val names = Name.interner()
        val text = FakeText()
        val session = BookSession(TextBooks.open(ArraySource(bytes), names), names, text, text, "serif")
        session.book.contents()
        var rows = 0
        var deepest = 0
        for (c in 0 until session.book.chapterCount) {
            val l = ChapterLayout()
            session.layout(c, phone, l)
            rows += l.rowCount
            deepest = maxOf(deepest, depth(l.dom!!))
        }
        rows to deepest
    }

    private fun epub(body: String) = Books.epub(listOf(body))

    // XML and HTML trees stop at the limit: what is deeper follows its parent's level, nothing is lost but nesting.
    @Test fun aTreeNeverNestsPastTheLimitWhetherWellFormedOrNot() {
        val xml = ("<div>".repeat(n) + "deep words" + "</div>".repeat(n)).let { "<html><body>$it</body></html>" }
        val soup = "<html><body>" + "<div><p>".repeat(n) + "deep words"
        small {
            val chars = xml.toCharArray()
            val x = XmlParser(Name.interner()).parse(chars, chars.size)
            assertTrue(depth(x) <= Limits.NESTING + 3)
            assertEquals("deep words", x.textOf(0))
            val soupChars = soup.toCharArray()
            val h = HtmlParser(Name.interner()).parse(soupChars, soupChars.size)
            assertTrue("${depth(h)} deep", depth(h) <= Limits.NESTING + 3)
            assertEquals("deep words", h.textOf(0))
        }
    }

    @Test fun hundredsOfThousandsOfNestedElementsLayOutOnASmallStack() {
        val books = mapOf(
            "div" to "<div>".repeat(n) + "deep words" + "</div>".repeat(n),
            "inline" to "<p>" + "<b><i><span>".repeat(n / 3) + "deep words" + "</span></i></b>".repeat(n / 3) + "</p>",
            "quote" to "<blockquote>".repeat(n) + "<p>deep words</p>" + "</blockquote>".repeat(n),
            "mixed" to "<blockquote><table><tr><td><ul><li><div><p>".repeat(n / 7) + "deep words" + "</p></div></li></ul></td></tr></table></blockquote>".repeat(n / 7),
            "float" to "<div style='float:left;display:table'><p style='display:inline-block'><span style='display:block'>".repeat(n / 3) + "deep words",
        )
        for ((what, body) in books) {
            val (rows, deepest) = layOut(epub(body))
            assertTrue("$what: laid out", rows > 0)
            assertTrue("$what: $deepest deep", deepest <= Limits.NESTING + 3)
        }
    }

    @Test fun tagSoupNestedWithoutEndTagsLaysOutOnASmallStack() {
        val chapters = mapOf(
            "divs" to "<div><p>".repeat(n),
            "inline" to "<p>" + "<b><i><span>".repeat(n / 3),
            "tables" to "<table><tr><td>cell".repeat(5_000),
            "repairs" to "<b><p><a href='x'><div><i><table><tr><td><font>".repeat(n / 8),
            "misnested" to "<span><div><b></span></div><i></b>".repeat(n / 8),
        )
        for ((what, body) in chapters) {
            // A chapter that is not well formed is read as HTML.
            val (rows, deepest) = layOut(soupOf(epub(""), "<html><body>$body deep words"))
            assertTrue("$what: laid out", rows > 0)
            assertTrue("$what: $deepest deep", deepest <= Limits.NESTING + 3)
        }
    }

    /** `epub` with its one chapter replaced by `html` as written (not well formed, on purpose). */
    private fun soupOf(epub: ByteArray, html: String): ByteArray {
        val files = LinkedHashMap<String, ByteArray>()
        java.util.zip.ZipInputStream(epub.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                files[e.name] = z.readBytes()
            }
        }
        files["OEBPS/text/c0.xhtml"] = html.toByteArray()
        return Books.zip(files, setOf("mimetype"))
    }

    // A table inside a table inside a table: past Limits.TABLES the table is laid out as a block, with the rows and cells in it.
    @Test fun tablesInsideTablesAreFlattenedPastTheLimit() {
        val tables = Limits.TABLES + 8
        val body = "<table><tr><td>cell".repeat(tables) + "<p>deep words</p>" + "</td></tr></table>".repeat(tables)
        val (rows, _) = layOut(epub(body))
        assertTrue(rows > 0)
        val xml = epub("<table><tr><td>cell".repeat(n) + "<p>deep words</p>" + "</td></tr></table>".repeat(n))
        assertTrue(layOut(xml).first > 0)
    }

    // The contents of a nav document or an NCX nested a hundred thousand deep ends at Limits.CONTENTS_DEPTH.
    @Test fun aContentsNestedAHundredThousandDeepEndsAtTheLimit() {
        val nav = "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><body><nav epub:type=\"toc\"><ol>" +
            "<li><a href=\"text/c0.xhtml\">entry</a><ol>".repeat(n) + "<li><a href=\"text/c0.xhtml\">x</a></li>" + "</ol></li>".repeat(n) + "</ol></nav></body></html>"
        val ncx = "<?xml version=\"1.0\"?><ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\"><navMap>" +
            "<navPoint id=\"p\"><navLabel><text>entry</text></navLabel><content src=\"text/c0.xhtml\"/>".repeat(n) + "</navPoint>".repeat(n) + "</navMap></ncx>"
        val books = mapOf(
            "nav" to Books.epub(listOf("<p>words</p>"), extra = mapOf("OEBPS/nav.xhtml" to nav.toByteArray()),
                items = "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>"),
            "ncx" to Books.epub(listOf("<p>words</p>"), extra = mapOf("OEBPS/toc.ncx" to ncx.toByteArray()),
                items = "<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>"),
        )
        for ((what, bytes) in books) {
            val entries = small { TextBooks.open(ArraySource(bytes), Name.interner()).contents() }
            assertTrue("$what: entries", entries.isNotEmpty())
            assertTrue("$what: ${entries.size} entries", entries.size <= Limits.CONTENTS_DEPTH + 1)
            assertTrue("$what: no deeper than the limit", entries.all { it.depth < Limits.CONTENTS_DEPTH })
        }
    }

    // FB2: sections, emphasis and cites nested without end, read by walks that recurse once or more per level.
    @Test fun anFb2NestedAHundredThousandDeepIsReadOnASmallStack() {
        val books = mapOf(
            "sections" to "<body>" + "<section><title><p>t</p></title>".repeat(20_000) + "<p>deep words</p>" + "</section>".repeat(20_000) + "</body>",
            "emphasis" to "<body><section><p>" + "<emphasis>".repeat(n) + "deep words" + "</emphasis>".repeat(n) + "</p></section></body>",
            "cites" to "<body><section>" + "<cite>".repeat(n) + "<p>deep words</p>" + "</cite>".repeat(n) + "</section></body>",
            "unclosed" to "<body>" + "<section>".repeat(n) + "<p>deep words</p>",
        )
        for ((what, bodies) in books) {
            val bytes = OtherBooks.fb2(bodies)
            val (rows, deepest) = try { layOut(bytes) } catch (e: BookError) {
                assertFalse("$what: refused for a stack overflow, not for the limit", e.message!!.contains("nests too deeply"))
                continue
            }
            assertTrue("$what: laid out", rows > 0)
            assertTrue("$what: $deepest deep", deepest <= Limits.NESTING + 3)
        }
    }

    @Test fun notsInAMediaQueryAreCountedNotRecursedInto() {
        assertTrue(CssParser.mediaApplies("screen"))
        assertFalse(CssParser.mediaApplies("not screen"))
        assertTrue(CssParser.mediaApplies("not not screen"))
        assertFalse(CssParser.mediaApplies("not not not screen"))
        assertTrue("another query of the list does", CssParser.mediaApplies("not screen, all"))
        assertTrue(CssParser.mediaApplies("not print"))
        assertFalse(CssParser.mediaApplies("not (min-width: 1px)"))
        assertTrue(small { CssParser.mediaApplies("not ".repeat(n) + "screen") })
        assertFalse(small { CssParser.mediaApplies("not ".repeat(n + 1) + "screen") })
        val names = Name.interner()
        val sheet = StyleSheet(StyleSheet.BOOK)
        small { CssParser(names).parse("@media " + "not ".repeat(n) + "screen { p { color: red } }", "a.css", sheet) }
        assertEquals(1, sheet.rules.size)
    }

    @Test fun blocksInsideBlocksOfAStyleSheetStopAtTheLimit() {
        val sheet = StyleSheet(StyleSheet.BOOK)
        small { CssParser(Name.interner()).parse("@media screen {".repeat(n) + "p { color: red }" + "}".repeat(n), "a.css", sheet) }
        assertEquals("the rule is too deep to be read", 0, sheet.rules.size)
        val shallow = StyleSheet(StyleSheet.BOOK)
        CssParser(Name.interner()).parse("@media screen {".repeat(Limits.MEDIA_NESTING - 1) + "p { color: red }" + "}".repeat(Limits.MEDIA_NESTING - 1), "a.css", shallow)
        assertEquals(1, shallow.rules.size)
    }

    // Matching recurses once per part of a selector: one of thousands is not read, one of a real length is.
    @Test fun aSelectorOfThousandsOfPartsIsNotRead() {
        val names = Name.interner()
        assertNull(Selector.parse("p " + "~ p ".repeat(Limits.SELECTOR_PARTS), names))
        val longest = Selector.parse("p " + "~ p ".repeat(Limits.SELECTOR_PARTS - 1), names)
        assertNotNull(longest)
        assertEquals(Limits.SELECTOR_PARTS, longest!!.parts.size)
        assertNull(Selector.parse("p " + "~ p ".repeat(9_000), names))
        // Thousands of siblings for it to walk back along: it matches, 256 parts deep, on a small stack.
        val html = "<html><body>" + "<p>x</p>".repeat(12_000) + "</body></html>"
        val chars = html.toCharArray()
        val dom = HtmlParser(names).parse(chars, chars.size)
        val last = (1 until dom.size).last { dom.isElement(it) && dom.tag[it] == Name.P }
        assertTrue(small { longest.matches(dom, last) })
    }

    // ---- PDF ----

    /** A classic PDF of `objects` (number to the text between `n 0 obj` and `endobj`) whose catalog is object 1. */
    private fun pdf(objects: Map<Int, String>): ByteArray {
        val out = ByteArrayOutputStream()
        fun put(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        put("%PDF-1.4\n")
        val at = HashMap<Int, Int>()
        for (num in objects.keys.sorted()) { at[num] = out.size(); put("$num 0 obj\n${objects[num]}\nendobj\n") }
        val size = objects.keys.max() + 1
        val xref = out.size()
        put("xref\n0 $size\n0000000000 65535 f \n")
        for (num in 1 until size) put(if (num in at) "%010d 00000 n \n".format(at[num]) else "0000000000 65535 f \n")
        put("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    private val catalog = "<< /Type /Catalog /Pages 2 0 R /Outlines 4 0 R >>"
    private val pages = "<< /Type /Pages /Kids [3 0 R] /Count 1 >>"
    private val page = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 100 100] >>"

    @Test fun anOutlineAHundredThousandDeepEndsAtTheLimitAndOneThatLoopsEnds() {
        val objects = LinkedHashMap<Int, String>()
        objects[1] = catalog; objects[2] = pages; objects[3] = page; objects[4] = "<< /Type /Outlines /First 5 0 R >>"
        for (i in 5 until 5 + n) objects[i] = "<< /Title (item) /Parent ${i - 1} 0 R /First ${i + 1} 0 R /Dest [3 0 R /Fit] >>"
        objects[5 + n] = "<< /Title (end) /Dest [3 0 R /Fit] >>"
        assertEquals(Limits.PDF_NESTING + 1, small { PdfOutline.read(ArraySource(pdf(objects))) }.size)
        val loop = pdf(mapOf(1 to catalog, 2 to pages, 3 to page, 4 to "<< /Type /Outlines /First 5 0 R >>",
            5 to "<< /Title (a) /Next 6 0 R /First 5 0 R >>", 6 to "<< /Title (b) /Next 5 0 R /First 6 0 R >>"))
        assertEquals(2, small { PdfOutline.read(ArraySource(loop)) }.size)
    }

    @Test fun aPageTreeAHundredThousandDeepOrOneThatLoopsIsBroken() {
        val objects = LinkedHashMap<Int, String>()
        objects[1] = "<< /Type /Catalog /Pages 2 0 R >>"
        for (i in 2 until 2 + n) objects[i] = "<< /Type /Pages /Kids [${i + 1} 0 R] /Count 1 >>"
        objects[2 + n] = "<< /Type /Page /MediaBox [0 0 100 100] >>"
        val deep = ArraySource(pdf(objects))
        val loop = ArraySource(pdf(mapOf(1 to "<< /Type /Catalog /Pages 2 0 R >>", 2 to "<< /Type /Pages /Kids [3 0 R] /Count 1 >>", 3 to "<< /Type /Pages /Kids [2 0 R] /Count 1 >>")))
        for (source in listOf(deep, loop)) {
            small {
                try { PdfFile(source).page(0); fail("a page was found") } catch (e: PdfBroken) {}
                assertNull(PdfScans(source).pageSizes(1))
                assertTrue(PdfLinks(source).on(0).isEmpty())
            }
        }
    }

    @Test fun anArrayAHundredThousandDeepIsBroken() {
        val source = ArraySource(pdf(mapOf(1 to catalog, 2 to pages, 3 to "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 100 100] /Junk " + "[".repeat(n) + "1" + "]".repeat(n) + " >>", 4 to "<< /Type /Outlines /First 3 0 R >>")))
        small {
            try { PdfFile(source).resolve(PdfRef(3, 0)); fail("read") } catch (e: PdfBroken) { assertTrue(e.message!!, e.message!!.contains("too deep")) }
            assertTrue(PdfOutline.read(source).isEmpty() || PdfOutline.read(source).size <= 1)
        }
    }

    // A stream whose /Length is another stream's, and that one's another's, a hundred thousand long: each read starts the next.
    @Test fun objectsThatLeadToObjectsAHundredThousandDeepAreBroken() {
        val objects = LinkedHashMap<Int, String>()
        objects[1] = catalog; objects[2] = pages; objects[3] = page
        for (i in 4 until 4 + n) objects[i] = "<< /Length ${i + 1} 0 R >>\nstream\nxx\nendstream"
        objects[4 + n] = "3"
        val source = ArraySource(pdf(objects))
        small {
            try { PdfFile(source).resolve(PdfRef(4, 0)); fail("read") } catch (e: PdfBroken) { assertTrue(e.message!!, e.message!!.contains("too deep")) }
            assertTrue(PdfOutline.read(source).isEmpty())
        }
    }
}
