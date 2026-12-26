package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.editing.DraftStorage
import io.github.nikhil914.pdfapp.scan.PageCamera
import io.github.nikhil914.pdfapp.scan.ScanHost

/** What scanning needs on each device. */
class ScanTools(
    /** Null where scans start from photos. */
    val camera: PageCamera? = null,
    /** Keeps the photos of a scan until it is saved. Without a place on the device they last as long as the app runs. */
    val storage: DraftStorage = PassingStorage(),
    /** Gets every new scan once it is open. This is where text recognition can go over its pages. */
    val onScanned: (DocumentTab) -> Unit = {},
)

private class PassingStorage : DraftStorage {
    private val files = HashMap<String, ByteArray>()

    override suspend fun names(): List<String> = files.keys.toList()

    override suspend fun read(name: String): ByteArray? = files[name]

    override suspend fun write(name: String, bytes: ByteArray) {
        files[name] = bytes
    }

    override suspend fun delete(name: String) {
        files.remove(name)
    }
}

internal class AppScanHost(
    override val camera: PageCamera?,
    private val files: Files,
    private val app: AppStore,
    private val today: () -> String,
) : ScanHost {
    override suspend fun pickPhotos(): List<ByteArray> = try {
        files.pickPictures().map { files.read(it).bytes }
    } catch (failure: FileAccessException) {
        app.fail(failure.message.orEmpty())
        emptyList()
    }

    // Some languages write dates with characters that file names cannot have.
    override suspend fun save(document: ByteArray): Boolean =
        app.saveScan(PdfFile("Scan ${today().map { if (it in FORBIDDEN) '-' else it }.joinToString("")}.pdf", document))

    private companion object {
        const val FORBIDDEN = "/\\:*?\"<>|"
    }
}
