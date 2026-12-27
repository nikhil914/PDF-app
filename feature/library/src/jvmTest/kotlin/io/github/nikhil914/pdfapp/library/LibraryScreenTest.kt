package io.github.nikhil914.pdfapp.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import io.github.nikhil914.pdfapp.data.FileOrder
import io.github.nikhil914.pdfapp.data.HomeSettings
import io.github.nikhil914.pdfapp.data.RecentFile
import io.github.nikhil914.pdfapp.designsystem.BackStack
import io.github.nikhil914.pdfapp.designsystem.LocalBackStack
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.TouchTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LibraryScreenTest {
    private class Page(val test: SkikoComposeUiTest, files: List<RecentFile>?, introduced: Boolean) {
        var files by mutableStateOf(files)
        var settings by mutableStateOf(HomeSettings())
        var introduced by mutableStateOf(introduced)
        var removed by mutableStateOf<RecentFile?>(null)
        val done = ArrayList<String>()

        val actions = LibraryActions(
            onPick = { done += "pick" },
            onOpen = { done += "open ${it.name}" },
            onTool = { done += "tool $it" },
            onSample = { done += "sample" },
            onFavourite = { file, favourite -> this.files = this.files?.map { if (it == file) it.copy(favourite = favourite) else it } },
            onRemove = { file ->
                this.files = this.files.orEmpty() - file
                removed = file
            },
            onUndoRemoval = {
                this.files = listOfNotNull(removed) + this.files.orEmpty()
                removed = null
            },
            onRemovalSettled = { removed = null },
            onSettings = { settings = it },
            onIntroduced = { this.introduced = true },
            onOpenSettings = { done += "settings" },
        )

        fun tap(text: String) = test.onNode(hasText(text) and hasClickAction()).performClick()

        fun press(label: String) = test.onNodeWithContentDescription(label).performClick()

        /** Cards and the card on top show the name of a file. */
        fun shows(name: String, times: Int) = test.onAllNodes(hasText(name)).assertCountEquals(times)
    }

    private val back = BackStack()

    private fun page(
        files: List<RecentFile>? = FILES,
        introduced: Boolean = true,
        width: Float = 412f,
        height: Float = 1600f,
        welcome: String? = null,
        block: Page.() -> Unit,
    ) = runSkikoComposeUiTest(Size(width, height), Density(1f)) {
        val page = Page(this, files, introduced)
        setContent {
            CompositionLocalProvider(LocalBackStack provides back) {
                PdfAppTheme(dark = false) {
                    LibraryScreen(page.files, page.settings, page.introduced, page.removed, page.actions, { null }, 0, welcome = welcome)
                }
            }
        }
        page.block()
    }

    @Test
    fun theLastFileAndEveryToolAreOneTapAway() = page {
        test.onNodeWithText("Continue reading").performClick()
        for (label in listOf("Scan to PDF", "Sign", "Combine files", "Pictures to PDF", "Organize pages", "Make smaller", "Add a password")) {
            tap(label)
        }
        tap("Open PDF")
        press("Settings")
        assertEquals(listOf("open Lease.pdf") + HomeTool.entries.map { "tool $it" } + "pick" + "settings", done)
    }

    @Test
    fun findsSortsAndFiltersFiles() = page {
        test.onNode(hasSetTextAction()).performTextInput("REP")
        test.waitForIdle()
        shows("Report", 1)
        shows("Annual", 0)
        press("Clear the search")
        press("Sort files")
        tap("Name")
        assertEquals(FileOrder.Name, settings.order)
        tap("Favourites")
        test.onNodeWithText("No favourites yet").assertExists()
        tap("Show all files")
        press("More for Report")
        tap("Add to favourites")
        tap("Favourites")
        test.waitForIdle()
        shows("Report", 1)
        shows("Annual", 0)
        test.onNode(hasSetTextAction()).performTextInput("zebra")
        test.onNodeWithText("Nothing found").assertExists()
        press("Show as a list")
        assertTrue(settings.asList)
    }

    @Test
    fun backEndsTheSearchThenTheFilter() = page {
        test.onNode(hasSetTextAction()).performClick()
        test.waitForIdle()
        // The keyboard is on its way, and must be the first to go.
        assertTrue(back.enabled)
        back.goBack()
        test.waitForIdle()
        assertFalse(back.enabled)
        tap("Favourites")
        test.onNode(hasSetTextAction()).performTextInput("rep")
        test.waitForIdle()
        test.onAllNodes(hasText("Continue reading")).assertCountEquals(0)
        back.goBack()
        test.waitForIdle()
        test.onNodeWithText("No favourites yet").assertExists()
        back.goBack()
        test.waitForIdle()
        shows("Annual", 1)
        test.onNodeWithText("Continue reading").assertExists()
        assertFalse(back.enabled)
    }

    @Test
    fun aRemovedFileCanComeBack() = page {
        press("More for Report")
        tap("Remove from this list")
        test.waitForIdle()
        shows("Report", 0)
        tap("Undo")
        test.waitForIdle()
        shows("Report", 1)
        assertEquals(null, removed)
    }

    @Test
    fun theIntroductionLeadsToTheSample() = page(files = emptyList(), introduced = false, height = 800f) {
        test.onNodeWithText("Pick up where you stopped").assertExists()
        tap("Next")
        test.waitForIdle()
        tap("Next")
        test.waitForIdle()
        test.onNodeWithText("Works on its own").assertExists()
        tap("Try the sample")
        assertEquals(listOf("sample"), done)
        test.waitForIdle()
        test.onNodeWithText("Your PDFs will wait here").assertExists()
    }

    @Test
    fun theIntroductionCanBeSkipped() = page(files = emptyList(), introduced = false, height = 800f) {
        tap("Skip")
        assertTrue(introduced)
    }

    @Test
    fun backGoesToTheStepBefore() = page(files = emptyList(), introduced = false, height = 800f) {
        assertFalse(back.enabled)
        tap("Next")
        test.waitForIdle()
        test.onNodeWithText("Mark it up, sign it").assertIsDisplayed()
        assertTrue(back.goBack())
        test.waitForIdle()
        test.onNodeWithText("Pick up where you stopped").assertIsDisplayed()
        assertFalse(back.enabled)
    }

    @Test
    fun theIntroductionFitsSmallAndLowScreens() {
        for ((width, height) in listOf(360f to 592f, 860f to 363f)) {
            page(files = emptyList(), introduced = false, width = width, height = height) {
                test.onNodeWithText("Pick up where you stopped").assertIsDisplayed()
                val words = test.onNodeWithText("Every PDF opens", substring = true).fetchSemanticsNode()
                assertEquals(words.size.height.toFloat(), words.boundsInRoot.height, "Cut off at $width by $height")
            }
        }
    }

    @Test
    fun whereFilesCannotBeOpenedAgainTheWelcomeStands() = page(files = null, welcome = "Drop a file here.") {
        test.onNodeWithText("Drop a file here.").assertExists()
        test.onAllNodes(hasText("Try the sample")).assertCountEquals(0)
        tap("Sign")
        assertEquals(listOf("tool Sign"), done)
    }

    @Test
    fun everythingToTapIsLargeEnough() {
        for (width in listOf(360f, 412f, 800f, 1280f)) page(width = width, height = 1800f) {
            for (node in test.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
                // What can be touched may be larger than what is drawn.
                val area = node.touchBoundsInRoot
                val size = TouchTarget.value - 0.5f
                assertTrue(area.width >= size && area.height >= size, "${node.config} is ${area.width} by ${area.height} at $width")
                assertTrue(area.left >= 0 && area.right <= width, "${node.config} leaves the screen at $width")
            }
        }
    }

    private companion object {
        val FILES = listOf(
            RecentFile("/lease.pdf", "Lease.pdf", openedAt = 3, page = 2, pageCount = 12),
            RecentFile("/report.pdf", "Report.pdf", openedAt = 2, page = 0, pageCount = 40),
            RecentFile("/annual.pdf", "Annual.pdf", openedAt = 1, page = 9, pageCount = 10, locked = true),
        )
    }
}
