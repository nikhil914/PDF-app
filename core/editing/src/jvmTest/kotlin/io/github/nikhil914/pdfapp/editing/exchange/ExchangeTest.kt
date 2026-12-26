package io.github.nikhil914.pdfapp.editing.exchange

import io.github.nikhil914.pdfapp.domain.*
import io.github.nikhil914.pdfapp.editing.EditState
import io.github.nikhil914.pdfapp.engine.DocumentFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExchangeTest {
    private val rect = PdfRect(10f, 20f, 110.5f, 60.25f)
    private val style = AnnotationStyle(PdfColor(0x12AB34), 0.5f, 2.5f, PdfColor(0xFFFFFF))

    private fun item(id: String, shape: AnnotationShape, style: AnnotationStyle = this.style, contents: String = "") =
        PdfAnnotation(id, 1, shape, style, contents, "Asha & \"Ben\"", 1_798_312_835_000, 1_798_312_836_000)

    private val plain = style.copy(width = 1f, fill = null)
    private val items = MarkupKind.entries.map { item(it.name, AnnotationShape.Markup(it, listOf(PdfQuad.of(rect))), plain) } + listOf(
        item("ink", AnnotationShape.Ink(listOf(listOf(InkPoint(1f, 2f, 0.25f), InkPoint(-3.5f, 4f, 0.75f)), listOf(InkPoint(0f, -0.5f))))),
        item("brush", AnnotationShape.Ink(listOf(listOf(InkPoint(1f, 2f), InkPoint(3f, 4f))), highlighter = true)),
        item("arrow", AnnotationShape.Line(PdfPoint(1f, 2f), PdfPoint(3f, 4f), endArrow = true)),
        item("rectangle", AnnotationShape.Box(BoxKind.Rectangle, rect)),
        item("ellipse", AnnotationShape.Box(BoxKind.Ellipse, rect)),
        item("cloud", AnnotationShape.Box(BoxKind.Cloud, rect)),
        item("text", AnnotationShape.TextBox(rect, 14f, PdfColor(0xFF0000), callout(PdfPoint(200f, 200f), rect)), contents = "a < b\n& so on"),
        item("note", AnnotationShape.Note(PdfPoint(5f, 50f), PageRotation.Clockwise90), plain, "नमस्ते 👋").copy(
            replies = listOf(AnnotationReply("r1", "Ben", "Yes", 1_798_312_837_000), AnnotationReply("r2", "Asha", "Done", 1_798_312_838_000)),
        ),
        item("stamp", AnnotationShape.Stamp(rect, "APPROVED", "today", PageRotation.Half)),
    )

    @Test
    fun bothFormatsBringEverythingBack() {
        for (text in listOf(Xfdf.write(items), AnnotationJson.write(items))) {
            val read = readAnnotations(text)
            assertEquals(0, read.skipped)
            assertEquals(items.size, read.items.size)
            for ((expected, actual) in items.zip(read.items)) assertEquals(expected, actual)
        }
    }

    @Test
    fun readsWhatOtherProgramsWrite() {
        val read = Xfdf.read(
            """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE xfdf [<!ENTITY big "aaaa">]>
            <xfdf xmlns="http://ns.adobe.com/xfdf/" xml:space="preserve"><annots>
            <text color="#FFFF00" date="D:20261226100000+05'30'" flags="print,nozoom,norotate" icon="Comment" name="n1" page="0" rect="10,20,30,40" subject="Sticky" title="Ravi">
            <contents-richtext><body xmlns="http://www.w3.org/1999/xhtml"><p>Please <b>check</b> &big;</p></body></contents-richtext>
            <popup open="no" page="0" rect="0,0,1,1"/></text>
            <text inreplyto="n1" name="n2" page="0" rect="10,20,30,40" title="Mei"><contents>Checked</contents></text>
            <text inreplyto="n2" name="n3" page="0" rect="10,20,30,40" title="Ravi"><contents>Good</contents></text>
            <polygon page="0" rect="1,2,3,4" vertices="1,2;3,4;5,6"/>
            <square page="0" rect="50,50,10,10" color="#FF0000" fringe="1,1,1,1"/>
            <fileattachment page="0" rect="1,2,3,4"/>
            </annots><f href="report.pdf"/></xfdf>""",
        )
        assertEquals(2, read.skipped)
        val note = read.items[0]
        assertEquals("Please check &big;", note.contents.trim())
        assertEquals("Ravi", note.author)
        assertEquals(PdfDate.parse("D:20261226043000Z"), note.modifiedAt)
        assertEquals(listOf("Checked", "Good"), note.replies.map { it.text })
        assertEquals(PdfRect(11f, 11f, 49f, 49f), (read.items[1].shape as AnnotationShape.Box).rect)
    }

    @Test
    fun damagedFilesAreRefused() {
        for (text in listOf("", "hello", "{", "{}", "<xfdf><annots></xfdf>", "<html></html>", "<xfdf", "<a b=>", """{"format":"pdf-app-annotations","version":9}""")) {
            assertFailsWith<ExchangeException>("accepted: $text") { readAnnotations(text) }
        }
    }

    @Test
    fun importingMergesRepliesAndSkipsMissingPages() {
        val ours = AnnotationSet(items)
        assertNull(importCommand(ours, items, 5))
        val note = ours["note"]!!
        val theirs = note.copy(contents = "Newer", modifiedAt = note.modifiedAt + 1, replies = note.replies.take(1) + AnnotationReply("r9", "Mei", "New", 1))
        val far = items[0].copy(id = "far", page = 9)
        val added = items[0].copy(id = "added")
        val command = importCommand(ours, listOf(theirs, far, added), 5)!!
        val after = command.apply(EditState(DocumentFile(ByteArray(0)), annotations = ours)).annotations
        assertEquals("Newer", after["note"]!!.contents)
        assertEquals(listOf("r9", "r1", "r2"), after["note"]!!.replies.map { it.id })
        assertNull(after["far"])
        assertEquals(items.size + 1, after.items.size)
    }

    @Test
    fun summaryQuotesTheMarkedWords() {
        val text = markdownSummary("Report_1.pdf", items) { if (it.id == "Highlight") "the *marked* words" else null }
        assertTrue(text.startsWith("# Comments on Report\\_1.pdf\n\n13 comments\n\n## Page 2\n"), text)
        assertTrue("> the \\*marked\\* words" in text)
        assertTrue("- Ben: Yes" in text)
        assertTrue("(Asha & \"Ben\", 2026-12-26 19:20 UTC)" in text)
    }
}
