package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.domain.PdfPageSize
import io.github.nikhil914.pdfapp.engine.PixelRegion
import io.github.nikhil914.pdfapp.engine.RenderPriority
import io.github.nikhil914.pdfapp.engine.kite.KitePageEditor
import io.github.nikhil914.pdfapp.engine.pdfium.PdfiumEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScanStoreTest {
    private class Scan(val store: ScanStore, val host: FakeHost, val storage: MemoryDrafts) {
        val state get() = store.state.value
        val filters get() = state.pages.map { it.filter }

        suspend fun until(condition: (ScanState) -> Boolean) = withTimeout(20_000) { store.state.first(condition) }

        /** Lets everything run that does not wait for anything outside. */
        suspend fun rest() = repeat(50) { yield() }

        suspend fun add(vararg shots: Shot) {
            val before = state.pages.size
            host.next = shots.toList()
            store.addPhotos()
            until { it.pages.size == before + shots.size && it.work == null }
        }
    }

    private fun scan(host: FakeHost = FakeHost(), storage: MemoryDrafts = MemoryDrafts(), block: suspend Scan.() -> Unit) = runBlocking {
        val job = Job()
        try {
            Scan(ScanStore(host, KitePageEditor(), storage, CoroutineScope(coroutineContext + job)), host, storage).block()
        } finally {
            job.cancel()
        }
    }

    private val photo = Shot(Photos.jpeg())

    @Test
    fun photosBecomeADocument() = scan {
        store.start()
        rest()
        assertFalse(state.open, "nothing was chosen, so there is nothing to show")

        host.next = listOf(photo)
        store.start()
        until { it.pages.size == 1 && it.work == null }
        assertTrue(state.open)
        assertTrue(state.pages.single().sheet.isNear(Photos.Tilted, 0.015f))
        assertEquals(ScanFilter.Auto, state.pages.single().filter)
        add(Shot(Photos.jpeg(Quad.Whole, 1000, 400, shadow = false)))
        store.turn(state.pages[1].id)

        store.save()
        until { !it.open }
        val document = PdfiumEngine().open(host.saved.single())
        try {
            assertEquals(PdfPageSize(595f, 842f), document.pageSizes[0])
            assertEquals(2, document.pageCount)
            assertEquals(842f, document.pageSizes[1].height, 1f)
            assertEquals(2.5f, document.pageSizes[1].height / document.pageSizes[1].width, 0.02f)
            val page = document.render(0, 595, 842, PixelRegion(0, 0, 595, 842), RenderPriority.Visible)
            Photos.save("scan-document", page)
            assertTrue(page.at(0.03f, 0.03f).all { it > 235 } && page.at(0.95f, 0.97f).all { it > 235 }, "the paper is not white")
            assertTrue(page.at(80f / 210, 27f / 297).let { (red, green) -> red > 120 && green < 80 }, "the bar is missing")
        } finally {
            document.close()
        }
        until { it.pages.isEmpty() }
        rest()
        assertTrue(storage.files.keys.none { it.startsWith("photo") }, "photos are left behind: ${storage.files.keys}")
    }

    @Test
    fun theScannersOwnPagesAreNotCutAgain() = scan(FakeHost(withCamera = true)) {
        val scanned = Photos.jpeg(Quad.Whole, 1000, 1414, shadow = false)
        host.next = listOf(Shot(scanned, finished = true))
        store.start()
        until { it.pages.size == 1 && it.work == null }
        assertEquals(Quad.Whole to ScanFilter.Auto, state.pages.single().let { it.sheet to it.filter })
        // Without a filter there is nothing to do to them.
        store.setFilter(state.pages.single().id, ScanFilter.Original)
        store.save()
        until { !it.open }
        val file = host.saved.single()
        // JPEG data is stored as it is, so its middle can be found again.
        assertTrue(file.decodeToString(throwOnInvalidSequence = false).startsWith("%PDF"))
        val part = scanned.copyOfRange(scanned.size / 2, scanned.size / 2 + 64)
        assertTrue((0..file.size - part.size).any { at -> part.indices.all { file[at + it] == part[it] } }, "the picture was packed again")
    }

    @Test
    fun brightnessAndContrastEndUpInTheDocument() = scan {
        add(photo, photo)
        val (first, second) = state.pages.map { it.id }
        val before = assertNotNull(store.picture(state.pages[0], 300))
        store.setFilter(first, ScanFilter.Grey)
        store.setAdjustment(first, -0.3f, 7f)
        assertEquals(1f, state.pages[0].contrast)
        store.setAdjustment(first, -0.3f, 0f)
        assertEquals(ScanFilter.Auto, state.pages[1].filter)
        store.useOnAllPages(first)
        assertEquals(second, state.pages[1].id)
        assertTrue(state.pages.all { it.filter == ScanFilter.Grey && it.brightness == -0.3f && it.contrast == 0f })
        store.setFilter(first, ScanFilter.Auto)
        assertTrue(store.picture(state.pages[0], 300) === before, "brightness is added while drawing, and needs no new picture")

        store.save()
        until { !it.open }
        val document = PdfiumEngine().open(host.saved.single())
        try {
            val page = document.render(1, 595, 842, PixelRegion(0, 0, 595, 842), RenderPriority.Visible)
            val paper = page.at(0.5f, 0.03f)
            assertTrue(paper.all { it in 210..234 }, "white paper became $paper")
        } finally {
            document.close()
        }
    }

    @Test
    fun aCameraThatGivesNothingLeavesTheChoice() = scan(FakeHost(withCamera = true)) {
        store.start()
        rest()
        assertTrue(state.open && state.pages.isEmpty())
        host.broken = true
        store.addFromCamera()
        until { it.cameraProblem != null }
        store.dismissProblem()
        assertNull(state.cameraProblem)
        store.discard()
        until { !it.open }
    }

    @Test
    fun pagesAreMovedDeletedAndBroughtBack() = scan {
        add(photo, photo, photo)
        val (first, second, third) = state.pages.map { it.id }
        fun order() = state.pages.map { it.id }
        store.move(first, 2)
        assertEquals(listOf(second, third, first), order())
        store.move(first, -5)
        assertEquals(listOf(first, second, third), order())
        store.show(second)
        store.delete(second)
        assertEquals(listOf(first, third), order())
        assertNull(state.shown)
        store.undoRemoval()
        assertEquals(listOf(first, second, third), order())
        store.delete(third)
        store.delete(first)
        rest()
        assertEquals(listOf(second), order())
        assertEquals(2, storage.files.keys.count { it.startsWith("photo") }, "only the page deleted last can come back")
        store.undoRemoval()
        assertEquals(listOf(first, second), order())
    }

    @Test
    fun aPageIsTakenAgainInItsPlace() = scan(FakeHost(withCamera = true)) {
        host.next = listOf(photo, photo)
        store.start()
        until { it.pages.size == 2 && it.work == null }
        store.setFilter(state.pages[0].id, ScanFilter.Grey)
        val old = state.pages[0]
        host.next = listOf(Shot(Photos.jpeg(Quad.Whole), finished = true), photo)
        store.retake(old.id)
        until { it.pages[0].finished }
        assertEquals(old.id, state.pages[0].id)
        assertEquals(2, state.pages.size)
        rest()
        assertFalse(old.photo in storage.files)
        // Giving up keeps the page.
        store.retake(old.id)
        rest()
        assertEquals(2, state.pages.size)
        assertEquals(listOf(ScanFilter.Grey, ScanFilter.Auto), filters, "the new photo is of the same page, so it keeps the filter")
    }

    @Test
    fun aScanSurvivesTheAppBeingStopped() {
        val storage = MemoryDrafts()
        var before = emptyList<ScanPage>()
        scan(storage = storage) {
            add(photo, photo)
            store.setFilter(state.pages[1].id, ScanFilter.BlackAndWhite)
            store.setAdjustment(state.pages[1].id, 0.2f, -0.4f)
            store.move(state.pages[1].id, 0)
            rest()
            before = state.pages
        }
        storage.files["photo-77"] = byteArrayOf(1)
        scan(storage = storage) {
            until { it.open }
            assertEquals(before, state.pages)
            assertFalse("photo-77" in storage.files, "a photo that no page uses stays forever")
            // Pages the scanner delivers to the restarted app.
            store.receive { listOf(photo) }
            until { it.pages.size == 3 && it.work == null }
            assertEquals(3, state.pages.map { it.photo }.toSet().size)
        }
        storage.files["scan.json"] = "{ broken".encodeToByteArray()
        scan(storage = storage) {
            rest()
            assertFalse(state.open)
        }
    }

    @Test
    fun aScanFromAnotherVersionStillOpens() {
        val pages = """[{"id":4,"photo":"photo-4","filter":"Whiteboard","age":3},{"id":5,"photo":"photo-5","filter":"Grey"},{"id":6,"photo":"photo-6"}]"""
        val storage = MemoryDrafts(hashMapOf("scan.json" to pages.encodeToByteArray()))
        for (id in 4..6) storage.files["photo-$id"] = photo.bytes
        scan(storage = storage) {
            until { it.open }
            assertEquals(listOf(ScanFilter.Auto, ScanFilter.Grey, ScanFilter.Auto), filters)
            assertTrue(state.pages.all { it.brightness == 0f && it.contrast == 0f })
        }
    }

    @Test
    fun problemsAreSaidAndLoseNothing() = scan {
        add(photo)
        host.next = listOf(Shot("text".encodeToByteArray()), photo)
        store.addPhotos()
        until { it.problem == ScanProblem.SomeLeftOut && it.work == null }
        assertEquals(2, state.pages.size)
        store.dismissProblem()
        host.next = listOf(Shot(ByteArray(0)))
        store.addPhotos()
        until { it.problem == ScanProblem.NoPicture && it.work == null }
        store.dismissProblem()
        storage.full = true
        host.next = listOf(photo)
        store.addPhotos()
        until { it.problem == ScanProblem.Storage && it.work == null }
        assertEquals(2, state.pages.size)
        store.dismissProblem()
        host.savesFiles = false
        store.save()
        until { it.work is ScanWork.Making }
        until { it.work == null }
        assertTrue(state.open && state.pages.size == 2, "giving up on a name must not lose the scan")
        storage.files -= state.pages[0].photo
        store.save()
        until { it.problem == ScanProblem.Storage }
        assertNull(store.picture(state.pages[0], 300))
    }

    @Test
    fun picturesShowThePageAndThePhoto() = scan {
        add(photo)
        val page = state.pages.single()
        val picture = assertNotNull(store.picture(page, 400))
        assertTrue(abs(picture.height.toFloat() / picture.width - 1.414f) < 0.03f)
        val whole = assertNotNull(store.photo(page, 400))
        assertEquals(300 to 400, whole.width to whole.height)
        assertTrue(store.picture(page, 400) === picture, "it was drawn twice")
    }

    @Test
    fun paperKeepsItsShape() {
        assertEquals(PdfPageSize(595f, 842f), paperSize(PdfPageSize(1000f, 1414f)))
        assertEquals(PdfPageSize(842f, 595f), paperSize(PdfPageSize(1414f, 1000f)))
        assertEquals(PdfPageSize(612f, 792f), paperSize(PdfPageSize(850f, 1100f)))
        assertEquals(PdfPageSize(842f / 3, 842f), paperSize(PdfPageSize(100f, 300f)))
    }
}
