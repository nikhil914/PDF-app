package io.github.nikhil914.pdfapp.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.data.Appearance
import io.github.nikhil914.pdfapp.data.ThemeChoice
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import io.github.nikhil914.pdfapp.domain.ReadingMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest {
    private class Page(val test: SkikoComposeUiTest, pictures: String?) {
        var appearance by mutableStateOf(Appearance())
        var mode by mutableStateOf(ReadingMode.Light)
        var author by mutableStateOf("Ada")
        var penOnly by mutableStateOf(false)
        var pictures by mutableStateOf(pictures)
        var closed = false

        val actions = SettingsActions(
            onAppearance = { appearance = it },
            onReadingMode = { mode = it },
            onAuthor = { author = it },
            onPenOnly = { penOnly = it },
            onClearPictures = { this.pictures = "" },
        )

        fun tap(text: String) = test.onNode(hasText(text) and hasClickAction()).performClick()

        /** "Light" and "Dark" are choices for the app as well as for the page. */
        fun choose(text: String, group: Int) = test.onAllNodes(hasText(text) and isSelectable())[group].performClick()
    }

    private fun page(pictures: String? = "1.4 MB", width: Float = 412f, block: Page.() -> Unit) =
        runSkikoComposeUiTest(Size(width, 2400f), Density(1f)) {
            val page = Page(this, pictures)
            setContent {
                PdfAppTheme(dark = false) {
                    SettingsScreen(page.appearance, page.mode, page.author, page.penOnly, page.pictures, page.actions, { page.closed = true })
                }
            }
            page.block()
        }

    @Test
    fun everySettingCanBeChanged() = page {
        choose("Dark", group = 0)
        assertEquals(ThemeChoice.Dark, appearance.theme)
        choose("Dark", group = 1)
        assertEquals(ReadingMode.Dark, mode)
        tap("Reduce motion")
        assertEquals(Appearance(ThemeChoice.Dark, reduceMotion = true), appearance)
        test.onNode(hasSetTextAction()).performTextReplacement("Grace ")
        assertEquals("Grace", author)
        tap("Only draw with a stylus")
        assertTrue(penOnly)
        tap("Clear")
        test.waitForIdle()
        test.onNode(hasText("Clear") and hasClickAction()).assertIsNotEnabled()
        test.onAllNodes(hasText("PDFium")).assertCountEquals(0)
        tap("Open source licences")
        test.onAllNodes(hasText("PDFium")).assertCountEquals(1)
        test.waitForIdle()
        test.onNodeWithText("Dancing Script").assertIsDisplayed()
        test.onNodeWithContentDescription("Back").performClick()
        assertTrue(closed)
    }

    @Test
    fun whereNoPicturesAreKeptNothingIsSaidOfThem() = page(pictures = null) {
        test.onAllNodes(hasText("Storage")).assertCountEquals(0)
    }

    @Test
    fun everythingToTapIsLargeEnough() {
        for (width in listOf(360f, 412f, 1280f)) page(width = width) {
            for (node in test.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
                val area = node.touchBoundsInRoot
                val size = TouchTarget.value - 0.5f
                assertTrue(area.width >= size && area.height >= size, "${node.config} is ${area.width} by ${area.height} at $width")
                assertTrue(area.left >= 0 && area.right <= width, "${node.config} leaves the screen at $width")
            }
        }
    }
}
