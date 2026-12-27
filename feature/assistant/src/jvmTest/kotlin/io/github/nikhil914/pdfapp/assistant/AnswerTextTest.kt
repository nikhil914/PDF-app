package io.github.nikhil914.pdfapp.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import io.github.nikhil914.pdfapp.assist.AnswerPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnswerTextTest {
    private val opened = ArrayList<Int>()

    private fun shown(vararg parts: AnswerPart) = answerText(parts.toList(), Color.Red, opened::add)

    @Test
    fun showsBoldListsAndPageLinks() {
        val text = shown(
            AnswerPart.Text("## Result\n- The **wind** turned"),
            AnswerPart.Source(1),
            AnswerPart.Text(".\n- [see](https://evil.example) **open\nplain"),
        )
        assertEquals("Result\n• The wind turned p.\u00A02.\n• [see](https://evil.example) open\nplain", text.text)
        val bold = text.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { text.text.substring(it.start, it.end) }
        assertEquals(listOf("Result", "wind", "open"), bold.filter { it.isNotEmpty() })
        val link = text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Clickable
        link.linkInteractionListener?.onClick(link)
        assertEquals(listOf(1), opened)
    }

    @Test
    fun readsPageRanges() {
        assertEquals(2..11, pageRange("3-12", 20))
        assertEquals(6..6, pageRange(" 7 ", 20))
        for (bad in listOf("", "0", "5-3", "3-21", "1-2-3", "a", "-4")) assertNull(pageRange(bad, 20), bad)
    }
}
