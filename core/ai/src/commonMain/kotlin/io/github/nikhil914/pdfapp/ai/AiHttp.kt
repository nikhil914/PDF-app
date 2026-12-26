package io.github.nikhil914.pdfapp.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** The little of HTTP that talking to a model takes. Redirects are not followed, since they would carry the key along. */
interface AiHttp {
    /** @throws HttpFailure for every answer but a success */
    suspend fun get(url: String, headers: Map<String, String>): String

    /**
     * Sends [body] once and gives the lines of the answer as they arrive. Cancelling the collector
     * drops the connection.
     *
     * @throws HttpFailure like [get]
     */
    fun post(url: String, headers: Map<String, String>, body: String): Flow<String>
}

/** @property status null when there was no answer at all */
class HttpFailure(val status: Int?, val body: String = "", cause: Throwable? = null) : Exception("HTTP $status", cause)

/** The data of each server-sent event. */
internal fun Flow<String>.events(): Flow<String> = flow {
    val data = StringBuilder()
    collect { line ->
        when {
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            }
            line.isEmpty() && data.isNotEmpty() -> {
                emit(data.toString())
                data.clear()
            }
        }
    }
    if (data.isNotEmpty()) emit(data.toString())
}
