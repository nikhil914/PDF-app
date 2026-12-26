package io.github.nikhil914.pdfapp.scan

import kotlinx.serialization.Serializable

/** One page of a scan: a stored photo and what is to be done with it. The photo itself is never changed. */
@Serializable
data class ScanPage(
    val id: Long,
    /** The name of the photo in the storage. */
    val photo: String,
    val sheet: Quad = Quad.Whole,
    /** Clockwise. */
    val quarterTurns: Int = 0,
    val filter: ScanFilter = ScanFilter.Colour,
    /** The scanner has cut and cleaned it already. */
    val finished: Boolean = false,
) {
    /** Can go into the document as the scanner made it. */
    internal val isAsScanned: Boolean
        get() = finished && sheet == Quad.Whole && quarterTurns == 0 && filter == ScanFilter.Original
}

/** A picture of paper as it came from a camera or a file. */
class Shot(
    val bytes: ByteArray,
    /** Whoever took it has already cut it to the sheet and cleaned it. */
    val finished: Boolean = false,
)

/** Something that photographs paper. The app has one on Android; elsewhere scans start from photos. */
interface PageCamera {
    /**
     * Lets the user photograph up to [limit] pages, or as many as they like. Empty when they gave up.
     *
     * @throws CameraException when no page can be photographed on this device
     */
    suspend fun photograph(limit: Int? = null): List<Shot>
}

class CameraException(message: String, cause: Throwable? = null) : Exception(message, cause)
