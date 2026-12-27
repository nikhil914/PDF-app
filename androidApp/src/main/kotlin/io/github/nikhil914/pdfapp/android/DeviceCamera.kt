package io.github.nikhil914.pdfapp.android

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import io.github.nikhil914.pdfapp.scan.CameraException
import io.github.nikhil914.pdfapp.scan.PageCamera
import io.github.nikhil914.pdfapp.scan.PageScanner
import io.github.nikhil914.pdfapp.scan.ScannerOrCamera
import io.github.nikhil914.pdfapp.scan.Shot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Google's document scanner, whose pages come already cut out, or one plain photo at a time from the camera app where the scanner cannot be used. */
class DeviceCamera(private val context: Context, private val dialogs: SystemDialogs) : PageCamera {
    private val file = context.cacheDir.resolve("photos/page.jpg")

    /** Where the camera app puts its photo. */
    val photo: Uri get() = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    private val either = ScannerOrCamera(
        object : PageScanner {
            override suspend fun scan(limit: Int?) = try {
                read(dialogs.scanPages(limit), finished = true)
            } catch (_: SystemDialogs.Refused) {
                null
            }

            override suspend fun isReady() = isScannerReady()
        },
        object : PageCamera {
            override suspend fun photograph(limit: Int?) = try {
                read(listOfNotNull(dialogs.takePhoto()), finished = false)
            } catch (failure: SystemDialogs.Refused) {
                throw CameraException("This device has no camera app that can take a photo. Choose photos instead.", failure)
            }
        },
    )

    override suspend fun photograph(limit: Int?): List<Shot> = either.photograph(limit)

    /** Google Play services download the scanner when it is first opened. */
    private suspend fun isScannerReady(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        ModuleInstall.getClient(context).areModulesAvailable(GmsDocumentScanning.getClient(scannerOptions(null)))
            .addOnSuccessListener { answer.complete(it.areModulesAvailable()) }
            .addOnFailureListener { answer.complete(false) }
        return answer.await()
    }

    /** Makes room for a new photo and says where it goes. */
    fun newPhoto(): Uri {
        file.parentFile?.mkdirs()
        file.delete()
        return photo
    }

    /** Takes the pictures over and leaves none behind in the cache. */
    suspend fun read(pictures: List<Uri>, finished: Boolean): List<Shot> = withContext(Dispatchers.IO) {
        pictures.map { picture ->
            try {
                val bytes = context.contentResolver.openInputStream(picture)?.use { it.readBytes() } ?: throw IOException("no stream")
                Shot(bytes, finished)
            } catch (failure: IOException) {
                throw CameraException("The scanned pages could not be read. Scan them again.", failure)
            } catch (failure: SecurityException) {
                throw CameraException("The scanned pages could not be read. Scan them again.", failure)
            }
        }.also {
            file.delete()
            for (picture in pictures) {
                val left = picture.takeIf { it.scheme == ContentResolver.SCHEME_FILE }?.path?.let(::File)
                if (left?.canonicalFile?.startsWith(context.cacheDir.canonicalFile) == true) left.delete()
            }
        }
    }
}

internal fun scannerOptions(limit: Int?): GmsDocumentScannerOptions = GmsDocumentScannerOptions.Builder()
    // It finds, cuts out and turns pages. Filters are left to the app, where they can still be changed.
    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
    .setGalleryImportAllowed(true)
    .apply { limit?.let(::setPageLimit) }
    .build()
