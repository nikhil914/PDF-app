package io.github.nikhil914.pdfapp.ai

/** Keeps keys where the system protects them, never in a plain file. */
interface SecretStore {
    /** @throws SecretException when the system refuses */
    suspend fun read(name: String): String?

    /** @throws SecretException when this system has no safe place, or refuses */
    suspend fun write(name: String, secret: String)

    /** @throws SecretException when the system refuses */
    suspend fun delete(name: String)
}

/** [message] is fit to show and never holds the secret. */
class SecretException(message: String, cause: Throwable? = null) : Exception(message, cause)
