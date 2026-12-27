package io.github.nikhil914.pdfapp.scan

import io.github.nikhil914.pdfapp.editing.DraftStorage

internal class MemoryDrafts(val files: MutableMap<String, ByteArray> = HashMap()) : DraftStorage {
    var full = false

    override suspend fun names() = files.keys.toList()

    override suspend fun read(name: String) = files[name]

    override suspend fun write(name: String, bytes: ByteArray) {
        check(!full) { "no room" }
        files[name] = bytes
    }

    override suspend fun delete(name: String) {
        files -= name
    }
}

/** Gives out [next] once, and then nothing. */
internal class FakeHost(withCamera: Boolean = false) : ScanHost {
    var next = emptyList<Shot>()
    var broken = false
    var asked = 0
    var savesFiles = true
    val saved = ArrayList<ByteArray>()

    private fun hand(limit: Int?): List<Shot> {
        asked++
        if (broken) throw CameraException("No camera here.")
        return next.take(limit ?: next.size).also { next = emptyList() }
    }

    override val camera = if (!withCamera) null else object : PageCamera {
        override suspend fun photograph(limit: Int?) = hand(limit)
    }

    override suspend fun pickPhotos() = hand(null).map { it.bytes }

    override suspend fun save(document: ByteArray): Boolean {
        if (savesFiles) saved += document
        return savesFiles
    }
}
