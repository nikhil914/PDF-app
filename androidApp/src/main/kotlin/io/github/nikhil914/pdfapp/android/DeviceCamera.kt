package io.github.nikhil914.pdfapp.android

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.nikhil914.pdfapp.scan.CameraException
import io.github.nikhil914.pdfapp.scan.PageCamera
import io.github.nikhil914.pdfapp.scan.Shot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Google's document scanner, whose pages come already cut out, or one plain photo at a time from the camera app where Google Play services are missing. */
class DeviceCamera(private val context: Context, private val dialogs: SystemDialogs) : PageCamera {
    private val file = context.cacheDir.resolve("photos/page.jpg")

    /** Where the camera app puts its photo. */
    val photo: Uri get() = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    override suspend fun photograph(limit: Int?): List<Shot> {
        val scanned = try {
            dialogs.scanPages(limit)
        } catch (_: SystemDialogs.Refused) {
            null
        }
        if (scanned != null) return read(scanned, finished = true)
        return try {
            read(listOfNotNull(dialogs.takePhoto()), finished = false)
        } catch (failure: SystemDialogs.Refused) {
            throw CameraException("This device has no camera app that can take a photo. Choose photos instead.", failure)
        }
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
