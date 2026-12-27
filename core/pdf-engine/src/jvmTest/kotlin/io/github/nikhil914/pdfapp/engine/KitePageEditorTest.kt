package io.github.nikhil914.pdfapp.engine

import io.github.nikhil914.pdfapp.domain.Bates
import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.HeaderSlot
import io.github.nikhil914.pdfapp.domain.LinkTarget
import io.github.nikhil914.pdfapp.domain.MarkStyle
import io.github.nikhil914.pdfapp.domain.NewPage
import io.github.nikhil914.pdfapp.domain.PageMargins
import io.github.nikhil914.pdfapp.domain.PageMark
import io.github.nikhil914.pdfapp.domain.PageOrigin
import io.github.nikhil914.pdfapp.domain.PagePattern
import io.github.nikhil914.pdfapp.domain.PagePlan
import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.domain.PdfRect
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.SearchQuery
import io.github.nikhil914.pdfapp.domain.SourceId
import io.github.nikhil914.pdfapp.domain.TextSearcher
import io.github.nikhil914.pdfapp.domain.ViewRect
import io.github.nikhil914.pdfapp.engine.PageEditException.Reason
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.kite.KiteSecurity
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPermissions
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import io.github.yuroyami.kitepdf.writer.PdfImage
import io.github.yuroyami.kitepdf.writer.PdfPageLabel
import io.github.yuroyami.kitepdf.writer.StandardFont
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Every result is read back with PDFium, which shares no code with the editor. */
class KitePageEditorTest {
    private val editor: PdfPageEditor = KitePageEditor()
    private val sample = DocumentFile(resource("sample.pdf"))
    private val plan = PagePlan.of(
        listOf(PdfPageSize(400f, 600f), PdfPageSize(600f, 400f), PdfPageSize(400f, 600f), PdfPageSize(320f, 120f)),
    )

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.use { it.readBytes() }

    private fun PagePlan.ids(vararg positions: Int) = positions.map { pages[it].id }.toSet()

    private suspend fun <T> read(bytes: ByteArray, password: String? = null, block: suspend (PdfDocumentHandle) -> T): T {
        val document = PdfiumEngine().open(bytes, password)
        try {
            assertFalse(document.repaired, "the file had to be repaired")
            return block(document)
        } finally {
            document.close()
        }
    }

    /** The number in each page's heading. */
    private suspend fun headings(bytes: ByteArray, password: String? = null) = read(bytes, password) { document ->
        List(document.pageCount) { Regex("Page (\\d)").find(document.text(it).text)?.groupValues?.get(1)?.toInt() }
    }

    private fun simple(vararg texts: String) = PdfBuilder().apply {
        for (text in texts) page(300.0, 200.0) { text(StandardFont.Helvetica, 14.0, 20.0, 150.0, text) }
    }.build()

    @Test
    fun readsWhatEditingNeedsToKnow() = runBlocking {
        val info = editor.inspect(sample)
        read(sample.bytes) { assertEquals(it.pageSizes, info.pageSizes) }
        assertEquals(listOf(0, 1, 2, 3), info.outline.map { it.page })
        assertFalse(info.signed)
        assertTrue(info.mayArrange && info.mayModify)
    }

    @Test
    fun reordersPagesWithTheirContents() = runBlocking {
        val result = editor.arrange(sample, plan.move(plan.ids(3), 0))
        assertEquals(listOf<Int?>(4, 1, 2, 3), headings(result))
        read(result) { document ->
            assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4"), document.outline().map { it.title })
            assertEquals(listOf<Int?>(1, 2, 3, 0), document.outline().map { it.page })
            assertTrue(LinkTarget.Page(3) in document.links(1).map { it.target })
            assertEquals(PdfPageSize(320f, 120f), document.pageSizes[0])
        }
    }

    @Test
    fun deletedPagesLeaveNothingBehind() = runBlocking {
        val result = editor.arrange(sample, plan.delete(plan.ids(0, 2)))
        assertEquals(listOf<Int?>(2, 4), headings(result))
        read(result) { document ->
            assertEquals(listOf<Int?>(0, 1), document.outline().map { it.page })
            assertEquals("Chapter 2", document.outline().first().title)
        }
        val rewritten = PdfDocument.open(result)
        assertTrue(rewritten.formFields.isEmpty(), "the form still has the deleted field")
        assertFalse("Filled" in rewritten.edit().saveRewritten(useObjectStreams = false).toString(Charsets.ISO_8859_1))
    }

    @Test
    fun turnsAndCropsWhatIsShown() = runBlocking {
        val margins = PageMargins(left = 20f, top = 10f, right = 40f, bottom = 30f)
        for (index in 0..3) for (turns in 0..3) {
            val changed = plan.rotate(plan.ids(index), turns).crop(plan.ids(index), margins)
            val result = editor.arrange(sample, changed)
            val before = read(editor.arrange(sample, plan.rotate(plan.ids(index), turns))) { it.pixels(index) }
            read(result) { document ->
                val expected = changed.pages[index].displaySize
                assertEquals(expected.width, document.pageSizes[index].width, 0.01f)
                assertEquals(expected.height, document.pageSizes[index].height, 0.01f)
                val after = document.pixels(index)
                var different = 0
                for (y in 0 until after.height) for (x in 0 until after.width) {
                    if (abs(after.red(x, y) - before.red(x + 40, y + 20)) > 60) different++
                }
                // A letter cut by the new edge is smoothed a little differently.
                assertTrue(different < 40, "page $index turned $turns: $different pixels differ")
            }
        }
    }

    @Test
    fun copiesOfAPageHaveTheirOwnFields() = runBlocking {
        val result = editor.arrange(sample, plan.duplicate(plan.ids(0)))
        assertEquals(listOf<Int?>(1, 1, 2, 3, 4), headings(result))
        assertEquals(setOf("name", "name_2"), PdfDocument.open(result).formFields.map { it.fullyQualifiedName }.toSet())
        read(result) { document ->
            assertContentEquals(document.pixels(0).rgba, document.pixels(1).rgba)
            assertTrue(LinkTarget.Page(3) in document.links(1).map { it.target })
        }
        assertTrue(result.size < sample.bytes.size * 2, "the copy does not share its contents")
    }

    @Test
    fun mergesFilesWithTheirLinksFormsAndContents() = runBlocking {
        val other = SourceId(1)
        val sizes = plan.pages.map { it.size }
        val merged = plan.insert(1, List(4) { NewPage(PageOrigin.FromFile(other, it), sizes[it]) })
        val result = editor.arrange(sample, merged, mapOf(other to sample))
        assertEquals(listOf<Int?>(1, 1, 2, 3, 4, 2, 3, 4), headings(result))
        assertEquals(setOf("name", "name_2"), PdfDocument.open(result).formFields.map { it.fullyQualifiedName }.toSet())
        read(result) { document ->
            assertTrue(LinkTarget.Page(6) in document.links(0).map { it.target })
            assertTrue(LinkTarget.Page(3) in document.links(1).map { it.target })
            assertEquals(listOf<Int?>(0, 5, 6, 7, 1, 2, 3, 4), document.outline().map { it.page })
            for ((from, to) in listOf(0 to 1, 5 to 2, 6 to 3, 7 to 4)) {
                assertContentEquals(document.pixels(from).rgba, document.pixels(to).rgba, "page $to")
            }
        }
    }

    @Test
    fun takesPartOfAnotherFileWithoutItsOtherPages() = runBlocking {
        val other = SourceId(1)
        val merged = PagePlan.Empty.insert(0, listOf(NewPage(PageOrigin.FromFile(other, 0), PdfPageSize(400f, 600f))))
        val result = editor.arrange(null, merged, mapOf(other to sample))
        assertEquals(listOf<Int?>(1), headings(result))
        val text = PdfDocument.open(result).edit().saveRewritten(useObjectStreams = false).toString(Charsets.ISO_8859_1)
        assertEquals(1, Regex("/Type\\s*/Page\\b").findAll(text).count())
    }

    @Test
    fun insertsPatternsAndPictures() = runBlocking {
        val png = SourceId(1)
        val jpeg = SourceId(2)
        val a4 = PdfPageSize(595f, 842f)
        val pages = PagePattern.entries.map { NewPage(PageOrigin.Blank(it), a4) } +
            listOf(NewPage(PageOrigin.Picture(png), a4), NewPage(PageOrigin.Picture(jpeg), a4))
        val others = mapOf(
            png to DocumentFile(picture("png", 200, 100, Color(255, 0, 0, 128))),
            jpeg to DocumentFile(picture("jpg", 100, 300, Color.BLUE)),
        )
        read(editor.arrange(null, PagePlan.Empty.insert(0, pages), others)) { document ->
            assertEquals(List(5) { a4 }, document.pageSizes)
            val ink = List(5) { page -> document.pixels(page).let { image -> (0 until image.width * image.height).count { image.rgba[it * 4].toInt() and 0xFF < 250 } } }
            assertEquals(0, ink[0])
            assertTrue(ink[1] in 1 until ink[2], "$ink")
            val half = document.pixels(3)
            assertEquals(255, half.red(595, 842))
            assertEquals(127, half.green(595, 842), 3)
            assertEquals(255, half.green(595, 10))
            val blue = document.pixels(4)
            assertTrue(blue.red(595, 842) < 10 && blue.red(5, 842) > 250)
        }
    }

    @Test
    fun marksLandWhereTheyWereAskedForOnEveryPage() = runBlocking {
        val mark = PageMark.TextBox("Zebra", left = 60f, top = 40f, width = 200f, style = MarkStyle(size = 14f, color = 0xFF0000))
        val result = editor.addMark(sample, setOf(0, 1, 2, 3), mark)
        val searcher = TextSearcher.compile(SearchQuery("Zebra"))!!
        read(result) { document ->
            for (page in 0..3) {
                val rect = CoordinateMapper(document.geometry(page), 1f).toView(searcher.search(page, document.text(page)).single().rects.reduce(PdfRect::union))
                assertEquals(60f, rect.left, 2f, "page $page")
                assertEquals(47f, (rect.top + rect.bottom) / 2, 5f, "page $page")
                assertTrue(rect.width > rect.height, "page $page is sideways: $rect")
            }
        }
        assertEquals(mark, editor.marks(DocumentFile(result)).single().textBox)
    }

    @Test
    fun removingAMarkRestoresThePage() = runBlocking {
        val once = editor.addMark(sample, setOf(0, 1), PageMark.Watermark("Draft"))
        val twice = editor.addMark(DocumentFile(once), setOf(1), PageMark.Watermark("Behind", behind = true))
        val marks = editor.marks(DocumentFile(twice))
        assertEquals(listOf(listOf(0, 1), listOf(1)), marks.map { it.pages })
        val back = editor.removeMarks(DocumentFile(twice), setOf(marks[1].id))
        read(back) { document ->
            read(once) { expected -> for (page in 0..3) assertContentEquals(expected.pixels(page).rgba, document.pixels(page).rgba) }
        }
        val clean = editor.removeMarks(DocumentFile(back), setOf(marks[0].id))
        assertEquals(emptyList(), editor.marks(DocumentFile(clean)))
        read(clean) { document ->
            read(sample.bytes) { expected -> for (page in 0..3) assertContentEquals(expected.pixels(page).rgba, document.pixels(page).rgba) }
        }
    }

    @Test
    fun marksIgnoreTheStateThePageEndsIn() = runBlocking {
        val messy = PdfBuilder().page(300.0, 200.0) { raw("Q q q 0.1 0 0 0.1 500 500 cm 1 1 1 rg") }.build()
        val mark = PageMark.TextBox("Zebra", 50f, 50f, 200f)
        read(editor.addMark(DocumentFile(messy), setOf(0), mark)) { document ->
            val rect = CoordinateMapper(document.geometry(0), 1f)
                .toView(TextSearcher.compile(SearchQuery("Zebra"))!!.search(0, document.text(0)).single().rects.single())
            assertEquals(50f, rect.left, 2f)
        }
    }

    @Test
    fun numbersThePagesThatAreMarked() = runBlocking {
        val mark = PageMark.HeaderFooter(
            mapOf(HeaderSlot.BottomCenter to "{page} of {pages}", HeaderSlot.TopRight to "{bates}", HeaderSlot.TopLeft to "Żółć"),
            bates = Bates("AB", digits = 4, first = 9),
        )
        read(editor.addMark(sample, setOf(1, 3), mark)) { document ->
            assertFalse("of 2" in document.text(0).text)
            val second = document.text(1).text
            assertTrue("1 of 2" in second && "AB0009" in second && "Żółć" in second, second)
            assertTrue("2 of 2" in document.text(3).text && "AB0010" in document.text(3).text)
        }
    }

    @Test
    fun refusesCharactersItCannotDraw() = runBlocking {
        for (text in listOf("日本", "שלום")) {
            val failure = assertFailsWith<PageEditException> { editor.addMark(sample, setOf(0), PageMark.Watermark(text)) }
            assertEquals(Reason.MissingCharacters, failure.reason)
            assertTrue(text.first() in failure.detail)
        }
    }

    @Test
    fun placesPicturesInTheirBox() = runBlocking {
        val mark = PageMark.Picture(picture("png", 100, 100, Color.BLUE), ViewRect(100f, 50f, 150f, 100f))
        read(editor.addMark(sample, setOf(1), mark)) { document ->
            val image = document.pixels(1)
            assertTrue(image.red(250, 150) < 10)
            assertTrue(image.red(250, 98) > 200 && image.red(250, 202) > 200)
        }
    }

    @Test
    fun keepsPasswordsAndPermissions() = runBlocking {
        val locked = DocumentFile(resource("encrypted.pdf"), "secret")
        val one = PagePlan.of(editor.inspect(locked).pageSizes)
        val result = editor.arrange(locked, one.duplicate(one.ids(0)))
        assertEquals(Reason.WrongPassword, assertFailsWith<PageEditException> { editor.inspect(DocumentFile(result)) }.reason)
        assertFailsWith<PdfOpenException> { PdfiumEngine().open(result) }
        read(result, "secret") { document ->
            assertEquals(one.size + 1, document.pageCount)
            assertTrue("quick" in document.text(1).text)
        }
    }

    @Test
    fun respectsTheAuthorsRestrictions() = runBlocking {
        val restricted = PdfBuilder().page { }.encrypt(
            userPassword = "",
            ownerPassword = "owner",
            permissions = PdfPermissions.allowAll.copy(canModifyContents = false, canAssembleDocument = false),
            random = SecureRandom().asKotlinRandom(),
        ).build()
        val info = editor.inspect(DocumentFile(restricted))
        assertFalse(info.mayArrange || info.mayModify)
        val turned = PagePlan.of(info.pageSizes).let { it.rotate(it.ids(0), 1) }
        assertEquals(Reason.NotAllowed, assertFailsWith<PageEditException> { editor.arrange(DocumentFile(restricted), turned) }.reason)
        assertEquals(Reason.NotAllowed, assertFailsWith<PageEditException> { editor.addHiddenText(DocumentFile(restricted), emptyMap()) }.reason)
        assertNotNull(editor.arrange(DocumentFile(restricted, "owner"), turned))
        Unit
    }

    @Test
    fun reportsDamage() = runBlocking {
        for (bytes in listOf(ByteArray(0), "not a pdf".encodeToByteArray())) {
            assertEquals(Reason.Damaged, assertFailsWith<PageEditException> { editor.inspect(DocumentFile(bytes)) }.reason)
        }
        assertEquals(null, editor.imageSize("not an image".encodeToByteArray()))
        assertEquals(PdfPageSize(30f, 20f), editor.imageSize(picture("png", 30, 20, Color.RED)))
    }

    @Test
    fun shrinksPicturesToThePrintedSize() = runBlocking {
        val random = Random(1)
        val side = 1200
        val pixels = ByteArray(side * side * 3)
        for (y in 0 until side) for (x in 0 until side) {
            val at = (y * side + x) * 3
            pixels[at] = (x * 255 / side + random.nextInt(8)).coerceAtMost(255).toByte()
            pixels[at + 1] = (y * 255 / side).toByte()
            pixels[at + 2] = 90
        }
        val photo = PdfBuilder().page(300.0, 300.0) { drawImage(PdfImage.rgb(pixels, side, side), 6.0, 6.0, 288.0, 288.0) }.build()
        val sizes = Compression.entries.map { editor.compress(DocumentFile(photo), it).size }
        assertEquals(sizes.sortedDescending(), sizes)
        assertTrue(sizes.last() < photo.size / 20, "$sizes of ${photo.size}")
        read(editor.compress(DocumentFile(photo), Compression.Medium)) { document ->
            read(photo) { original ->
                val before = original.pixels(0)
                val after = document.pixels(0)
                for (at in 30 until 570 step 20) assertEquals(before.red(at, at), after.red(at, at), 12)
            }
        }
    }

    @Test
    fun compressingChangesNothingThatIsShown() = runBlocking {
        read(editor.compress(sample, Compression.Lossless)) { document ->
            read(sample.bytes) { original -> for (page in 0..3) assertContentEquals(original.pixels(page).rgba, document.pixels(page).rgba) }
        }
    }

    @Test
    fun pageLabelsStayWithTheirPages() = runBlocking {
        val file = PdfBuilder().apply { repeat(3) { page { } } }
            .pageLabels(
                listOf(
                    PdfPageLabel(0, PdfPageLabel.Style.LowercaseRoman),
                    PdfPageLabel(2),
                ),
            ).build()
        val pages = PagePlan.of(editor.inspect(DocumentFile(file)).pageSizes)
        val result = editor.arrange(DocumentFile(file), pages.delete(pages.ids(0)))
        assertEquals(listOf("ii", "1"), PdfDocument.open(result).pages.map { it.label })
    }

    @Test
    fun sharedFontsAreMergedOnce() = runBlocking {
        val marked = editor.addMark(DocumentFile(simple(*Array(20) { "Page $it" })), (0 until 20).toSet(), PageMark.Watermark("Draft"))
        val other = SourceId(1)
        val pages = PagePlan.Empty.insert(0, List(20) { NewPage(PageOrigin.FromFile(other, it), PdfPageSize(300f, 200f)) })
        val merged = editor.arrange(null, pages, mapOf(other to DocumentFile(marked)))
        assertTrue(merged.size < marked.size * 1.2, "${marked.size} became ${merged.size}")
    }

    private fun picture(format: String, width: Int, height: Int, color: Color): ByteArray {
        val type = if (format == "png") BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val image = BufferedImage(width, height, type)
        for (y in 0 until height) for (x in 0 until width) image.setRGB(x, y, color.rgb)
        return ByteArrayOutputStream().also { check(ImageIO.write(image, format, it)) }.toByteArray()
    }

    /** The page at two pixels for each point. */
    private suspend fun PdfDocumentHandle.pixels(page: Int): RasterImage {
        val size = pageSizes[page]
        return render(page, (size.width * 2).roundToInt(), (size.height * 2).roundToInt())
    }

    private fun RasterImage.red(x: Int, y: Int) = rgba[(y * width + x) * 4].toInt() and 0xFF

    private fun RasterImage.green(x: Int, y: Int) = rgba[(y * width + x) * 4 + 1].toInt() and 0xFF

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected, got $actual")

    private fun hidden(vararg words: String) =
        HiddenLine(words.mapIndexed { index, word -> HiddenWord(word, ViewRect(20f + 70 * index, 40f, 80f + 70 * index, 54f)) })

    @Test
    fun hiddenTextIsFoundWhereItWasReadButNotSeen() = runBlocking {
        for (turn in listOf(0, 90, 180, 270)) {
            val turned = editor.arrange(sample, plan.rotate(plan.ids(0), turn / 90))
            val before = read(turned) { it.render(0, 400, 400).rgba to it.text(0).text }
            val result = editor.addHiddenText(DocumentFile(turned), mapOf(0 to listOf(hidden("Küste", "漢字", "𠮷野", "l'été"))))
            read(result) { document ->
                assertContentEquals(before.first, document.render(0, 400, 400).rgba, "turned by $turn")
                val text = document.text(0)
                assertTrue(before.second.trim() in text.text, "the page lost text")
                for ((index, word) in listOf("Küste", "漢字", "𠮷野", "l'été").withIndex()) {
                    val hit = TextSearcher.compile(SearchQuery(word))!!.search(0, text).single()
                    val box = CoordinateMapper(document.geometry(0), 1f).toView(hit.rects.reduce(PdfRect::union))
                    assertEquals(20f + 70 * index, box.left, 1.5f, "$word turned by $turn: $box")
                    assertEquals(80f + 70 * index, box.right, 1.5f, "$word turned by $turn: $box")
                    assertEquals(40f, box.top, 1.5f, "$word turned by $turn: $box")
                    assertEquals(54f, box.bottom, 1.5f, "$word turned by $turn: $box")
                }
                assertTrue("Küste 漢字 𠮷野 l'été" in text.text, text.text)
            }
        }
    }

    @Test
    fun hiddenTextGoesWithRedaction() = runBlocking {
        val scan = editor.addHiddenText(DocumentFile(simple("Typed")), mapOf(0 to listOf(hidden("Agent", "Miller", "resigned"))))
        val area = RedactionArea(0, PdfRect(88f, 144f, 152f, 162f))
        val result = KiteSecurity().redact(DocumentFile(scan), listOf(area))
        read(result.bytes) { document ->
            val text = document.text(0).text
            assertFalse("Miller" in text, text)
            assertTrue("Agent" in text && "resigned" in text && "Typed" in text, text)
        }
    }
}
