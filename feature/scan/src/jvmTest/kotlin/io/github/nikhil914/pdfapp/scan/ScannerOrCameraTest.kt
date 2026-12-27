package io.github.nikhil914.pdfapp.scan

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ScannerOrCameraTest {
    private val opened = ArrayList<String>()
    private var pages: List<Shot>? = emptyList()
    private var ready = false

    private val scanner = object : PageScanner {
        override suspend fun scan(limit: Int?) = pages.also { opened += "scanner" }

        override suspend fun isReady() = ready
    }
    private val camera = object : PageCamera {
        override suspend fun photograph(limit: Int?) = listOf(Shot(ByteArray(1))).also { opened += "camera" }
    }
    private val both = ScannerOrCamera(scanner, camera)

    @Test
    fun aScannerThatCannotLoadGivesWayToTheCamera() = runTest {
        assertEquals(0, both.photograph().size)
        assertEquals(1, both.photograph().size)
        assertEquals(1, both.photograph().size)
        assertEquals(listOf("scanner", "camera", "camera"), opened)
        // It has been downloaded in the meantime.
        ready = true
        pages = listOf(Shot(ByteArray(2), finished = true))
        assertEquals(true, both.photograph().single().finished)
        ready = false
        both.photograph()
        assertEquals(listOf("scanner", "scanner"), opened.takeLast(2))
    }

    @Test
    fun closingAScannerThatWorksChangesNothing() = runTest {
        ready = true
        repeat(3) { both.photograph() }
        assertEquals(listOf("scanner", "scanner", "scanner"), opened)
    }

    @Test
    fun withoutAScannerTheCameraOpensAtOnce() = runTest {
        pages = null
        assertEquals(1, both.photograph().size)
        assertEquals(listOf("scanner", "camera"), opened)
    }
}
