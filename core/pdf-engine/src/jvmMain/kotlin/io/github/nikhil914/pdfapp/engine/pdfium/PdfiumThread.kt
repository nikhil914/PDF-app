package io.github.nikhil914.pdfapp.engine.pdfium

import io.github.nikhil914.pdfapp.engine.RenderPriority
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The one thread allowed to touch PDFium. Documents share global state inside the library, so a
 * thread per document is not enough. Cancelled work is dropped before it starts.
 */
internal object PdfiumThread {
    private class Task<T>(
        val priority: RenderPriority,
        val order: Long,
        val continuation: CancellableContinuation<T>,
        val block: () -> T,
    ) : Comparable<Task<*>> {
        override fun compareTo(other: Task<*>): Int =
            compareValuesBy(this, other, { it.priority }, { it.order })

        fun run() {
            if (!continuation.isActive) return
            val result = runCatching(block)
            if (!continuation.isActive) return
            result.fold(continuation::resume, continuation::resumeWithException)
        }
    }

    private val queue = PriorityBlockingQueue<Task<*>>()
    private val order = AtomicLong()

    init {
        thread(name = "pdfium", isDaemon = true) {
            while (true) queue.take().run()
        }
    }

    suspend fun <T> run(priority: RenderPriority = RenderPriority.Visible, block: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            queue.add(Task(priority, order.getAndIncrement(), continuation, block))
        }
}
