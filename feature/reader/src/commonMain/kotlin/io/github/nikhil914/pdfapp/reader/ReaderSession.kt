package io.github.nikhil914.pdfapp.reader

import io.github.nikhil914.pdfapp.domain.LayoutOptions
import io.github.nikhil914.pdfapp.domain.ReadingMode
import io.github.nikhil914.pdfapp.engine.PdfDocumentHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin

/** Everything belonging to one open tab. It outlives the screen, so switching tabs keeps its place. */
class ReaderSession(
    private val document: PdfDocumentHandle,
    parent: CoroutineScope,
    name: String,
    initialPage: Int = 0,
    layout: LayoutOptions = LayoutOptions(),
    readingMode: ReadingMode = ReadingMode.Light,
    bookmarks: List<Int> = emptyList(),
    cacheBytes: Long = 256L shl 20,
) {
    private val job = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)

    val store = ReaderStore(document, scope, name, initialPage, layout, readingMode, bookmarks)
    val viewport = Viewport(document.pageSizes, store.state.value.currentPage, layout)
    val images = PageImages(document, scope, cacheBytes)

    /** Stops all work on the document before freeing it. */
    suspend fun close() {
        job.cancelAndJoin()
        document.close()
    }
}
