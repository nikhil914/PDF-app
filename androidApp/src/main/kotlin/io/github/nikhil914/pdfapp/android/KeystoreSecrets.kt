package io.github.nikhil914.pdfapp.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.nikhil914.pdfapp.ai.SecretException
import io.github.nikhil914.pdfapp.ai.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Files encrypted with a key that never leaves the phone's keystore. */
class KeystoreSecrets(private val folder: File) : SecretStore {
    private fun file(name: String) = folder.resolve(name.encodeToByteArray().joinToString("") { "%02x".format(it) })

    override suspend fun read(name: String): String? = guarded {
        val stored = file(name).takeIf { it.isFile }?.readBytes() ?: return@guarded null
        if (stored.size <= IV_BYTES) return@guarded null
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, stored, 0, IV_BYTES))
        cipher.doFinal(stored, IV_BYTES, stored.size - IV_BYTES).decodeToString()
    }

    override suspend fun write(name: String, secret: String) = guarded {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        folder.mkdirs()
        file(name).writeBytes(cipher.iv + cipher.doFinal(secret.encodeToByteArray()))
    }

    override suspend fun delete(name: String) = guarded {
        val file = file(name)
        if (file.exists() && !file.delete()) throw IOException("The file could not be deleted")
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private suspend fun <T> guarded(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (failure: GeneralSecurityException) {
            throw SecretException(REFUSED, failure)
        } catch (failure: ProviderException) {
            throw SecretException(REFUSED, failure)
        } catch (failure: IOException) {
            throw SecretException(REFUSED, failure)
        }
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "service-keys"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val REFUSED = "The phone's keystore could not store or read the key."
    }
}
