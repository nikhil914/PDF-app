package io.github.nikhil914.pdfapp.web

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.editing.DraftStorage
import kotlinx.coroutines.await
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.khronos.webgl.toInt8Array
import kotlin.js.Promise

/** One table of the browser's database. Each write replaces a value as a whole or not at all. */
internal class Table(private val name: String) {
    suspend fun keys(): List<String> {
        val keys: JsArray<JsString> = guarded { request(name, "readonly", "getAllKeys", null, null).await<JsAny?>()!!.unsafeCast() }
        return List(keys.length) { keys[it].toString() }
    }

    suspend fun read(key: String): ByteArray? = guarded {
        request(name, "readonly", "get", key, null).await<JsAny?>()?.unsafeCast<Int8Array>()?.toByteArray()
    }

    suspend fun write(key: String, bytes: ByteArray) {
        guarded { request(name, "readwrite", "put", key, bytes.toInt8Array()).await<JsAny?>() }
    }

    suspend fun delete(key: String) {
        guarded { request(name, "readwrite", "delete", key, null).await<JsAny?>() }
    }

    /** Browser errors are not exceptions the shared code knows. */
    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (failure: JsException) {
        throw IllegalStateException("The browser does not let this page store data. ${failure.message.orEmpty()}", failure)
    }

    companion object {
        val settings = Table("settings")
        val drafts = Table("drafts")
        val documents = Table("documents")
    }
}

internal class BrowserText(private val key: String) : TextStorage {
    override suspend fun read(): String? = try {
        Table.settings.read(key)?.decodeToString()
    } catch (_: IllegalStateException) {
        null
    }

    override suspend fun write(text: String) = Table.settings.write(key, text.encodeToByteArray())
}

internal object BrowserDrafts : DraftStorage {
    override suspend fun names(): List<String> = Table.drafts.keys()

    override suspend fun read(name: String): ByteArray? = Table.drafts.read(name)

    override suspend fun write(name: String, bytes: ByteArray) = Table.drafts.write(name, bytes)

    override suspend fun delete(name: String) = Table.drafts.delete(name)
}

private fun request(table: String, mode: String, action: String, key: String?, value: JsAny?): Promise<JsAny?> = js(
    """
    new Promise((resolve, reject) => {
        const opening = indexedDB.open('pdf-app', 1);
        opening.onupgradeneeded = () => {
            for (const name of ['settings', 'drafts', 'documents']) opening.result.createObjectStore(name);
        };
        opening.onerror = () => reject(opening.error);
        opening.onsuccess = () => {
            const database = opening.result;
            const change = database.transaction(table, mode);
            const store = change.objectStore(table);
            const done = value != null ? store[action](value, key) : key != null ? store[action](key) : store[action]();
            change.oncomplete = () => { database.close(); resolve(done.result ?? null); };
            change.onabort = () => { database.close(); reject(change.error); };
        };
    })
    """,
)
