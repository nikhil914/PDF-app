package io.github.nikhil914.pdfapp.security

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.domain.SignatureArt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

class SavedSignature(val id: Long, val art: SignatureArt)

data class SignatureBookData(
    val signatures: List<SavedSignature> = emptyList(),
    /** Certificates the user trusts, in DER. */
    val trusted: List<ByteArray> = emptyList(),
)

/** Signatures kept for reuse and the signers the user trusts. Both stay on this device. */
class SignatureBook(private val storage: TextStorage) {
    private val lock = Mutex()
    private var loaded = false
    private val mutableData = MutableStateFlow(SignatureBookData())

    val data: StateFlow<SignatureBookData> = mutableData.asStateFlow()

    suspend fun load() = lock.withLock { ensureLoaded() }

    /** Puts [art] first and drops the oldest signature beyond the limit. */
    suspend fun add(art: SignatureArt) = update { data ->
        val id = (data.signatures.maxOfOrNull { it.id } ?: 0) + 1
        data.copy(signatures = (listOf(SavedSignature(id, art)) + data.signatures).take(MAX_SIGNATURES))
    }

    suspend fun remove(id: Long) = update { data -> data.copy(signatures = data.signatures.filter { it.id != id }) }

    suspend fun trust(certificate: ByteArray) = update { data ->
        if (data.trusted.any(certificate::contentEquals)) data else data.copy(trusted = data.trusted + certificate)
    }

    suspend fun distrust(certificate: ByteArray) = update { data ->
        data.copy(trusted = data.trusted.filterNot(certificate::contentEquals))
    }

    private suspend fun update(change: (SignatureBookData) -> SignatureBookData) = lock.withLock {
        ensureLoaded()
        val next = change(mutableData.value)
        storage.write(json.encodeToString(next.stored()))
        mutableData.value = next
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        storage.read()?.let { text ->
            // An unreadable file means losing the signatures, not failing to start.
            mutableData.value = runCatching { json.decodeFromString<StoredBook>(text).read() }.getOrDefault(SignatureBookData())
        }
        loaded = true
    }

    private companion object {
        const val MAX_SIGNATURES = 20
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private class StoredBook(val signatures: List<StoredSignature> = emptyList(), val trusted: List<String> = emptyList()) {
    fun read() = SignatureBookData(
        signatures.mapNotNull { stored -> (stored.ink ?: stored.picture?.read())?.let { SavedSignature(stored.id, it) } },
        trusted.map(Base64::decode),
    )
}

@Serializable
private class StoredSignature(val id: Long, val ink: SignatureArt.Ink? = null, val picture: StoredPicture? = null)

@Serializable
private class StoredPicture(val width: Int, val height: Int, val rgba: String) {
    fun read() = SignatureArt.Picture(width, height, Base64.decode(rgba))
}

private fun SignatureBookData.stored() = StoredBook(
    signatures.map { saved ->
        when (val art = saved.art) {
            is SignatureArt.Ink -> StoredSignature(saved.id, ink = art)
            is SignatureArt.Picture -> StoredSignature(saved.id, picture = StoredPicture(art.width, art.height, Base64.encode(art.rgba)))
        }
    },
    trusted.map(Base64::encode),
)
