package io.github.nikhil914.pdfapp.scan

/** A scanner that cuts out the pages itself, but that not every device has, or not yet. */
interface PageScanner {
    /** The pages, or none when the user gave up. Null when this device has no such scanner. */
    suspend fun scan(limit: Int?): List<Shot>?

    /** Whether everything it needs is on this device already. */
    suspend fun isReady(): Boolean
}

/**
 * Opens [scanner], and [camera] where that cannot work.
 *
 * A scanner may have to be downloaded when it is first opened. If that fails, it says so itself and
 * comes back without pages, just as if the user had closed it. So after coming back empty it is only
 * opened again if it is ready, or people without a good connection would never get past its message.
 */
class ScannerOrCamera(private val scanner: PageScanner, private val camera: PageCamera) : PageCamera {
    private var cameBackEmpty = false

    override suspend fun photograph(limit: Int?): List<Shot> {
        if (cameBackEmpty && !scanner.isReady()) return camera.photograph(limit)
        val pages = scanner.scan(limit) ?: return camera.photograph(limit)
        cameBackEmpty = pages.isEmpty()
        return pages
    }
}
