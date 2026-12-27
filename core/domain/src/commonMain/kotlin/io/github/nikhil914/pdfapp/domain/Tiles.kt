package io.github.nikhil914.pdfapp.domain

import kotlin.math.ceil
import kotlin.math.floor

/** A pixel region of a page drawn [pageWidth] by [pageHeight] pixels. */
data class TileKey(
    val page: Int,
    val pageWidth: Int,
    val pageHeight: Int,
    val column: Int,
    val row: Int,
) {
    val left: Int get() = column * TILE_SIZE
    val top: Int get() = row * TILE_SIZE
    val width: Int get() = minOf(TILE_SIZE, pageWidth - left)
    val height: Int get() = minOf(TILE_SIZE, pageHeight - top)

    companion object {
        const val TILE_SIZE = 512
    }
}

/** Tiles of a page touching [visible], which is relative to the page's top-left corner. */
fun tilesFor(page: Int, pageWidth: Int, pageHeight: Int, visible: ViewRect): List<TileKey> {
    if (pageWidth <= 0 || pageHeight <= 0) return emptyList()
    val size = TileKey.TILE_SIZE.toFloat()
    val left = visible.left.coerceIn(0f, pageWidth.toFloat())
    val right = visible.right.coerceIn(0f, pageWidth.toFloat())
    val top = visible.top.coerceIn(0f, pageHeight.toFloat())
    val bottom = visible.bottom.coerceIn(0f, pageHeight.toFloat())
    if (right <= left || bottom <= top) return emptyList()
    val columns = floor(left / size).toInt() until ceil(right / size).toInt()
    val rows = floor(top / size).toInt() until ceil(bottom / size).toInt()
    return rows.flatMap { row -> columns.map { column -> TileKey(page, pageWidth, pageHeight, column, row) } }
}

/** Keeps the most recently used values within [maxBytes]. Not thread-safe. */
class ByteLruCache<K : Any, V : Any>(maxBytes: Long, private val sizeOf: (V) -> Long) {
    private val entries = LinkedHashMap<K, V>()

    /** Lowering it lets go of the oldest values at once. */
    var maxBytes: Long = maxBytes
        set(value) {
            field = value
            trim()
        }

    var bytes: Long = 0L
        private set

    val size: Int get() = entries.size

    operator fun get(key: K): V? {
        val value = entries.remove(key) ?: return null
        entries[key] = value
        return value
    }

    operator fun contains(key: K): Boolean = key in entries

    operator fun set(key: K, value: V) {
        entries.remove(key)?.let { bytes -= sizeOf(it) }
        val size = sizeOf(value)
        if (size > maxBytes) return
        entries[key] = value
        bytes += size
        trim()
    }

    private fun trim() {
        while (bytes > maxBytes) {
            val eldest = entries.keys.first()
            entries.remove(eldest)?.let { bytes -= sizeOf(it) }
        }
    }

    fun remove(key: K) {
        entries.remove(key)?.let { bytes -= sizeOf(it) }
    }

    fun keysWhere(matches: (K) -> Boolean): Set<K> = entries.keys.filterTo(HashSet(), matches)

    fun clear() {
        entries.clear()
        bytes = 0L
    }
}
