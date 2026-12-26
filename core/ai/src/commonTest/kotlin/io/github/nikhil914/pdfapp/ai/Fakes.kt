package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AssistantDocument
import io.github.nikhil914.pdfapp.data.TextStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal class FakeDocument(private val pages: List<String>, override val name: String = "Survey.pdf") : AssistantDocument {
    override val pageCount get() = pages.size

    override suspend fun text(page: Int) = pages[page]
}

internal class MemoryStorage(var text: String? = null) : TextStorage {
    override suspend fun read() = text

    override suspend fun write(text: String) {
        this.text = text
    }
}

internal class MemorySecrets(private val works: Boolean = true) : SecretStore {
    val kept = HashMap<String, String>()

    override suspend fun read(name: String) = kept[name]

    override suspend fun write(name: String, secret: String) {
        if (!works) throw SecretException("No safe place.")
        kept[name] = secret
    }

    override suspend fun delete(name: String) {
        kept -= name
    }
}

/** Answers each request with the next of [answers]. */
internal class FakeHttp(private vararg val answers: () -> List<String>) : AiHttp {
    class Sent(val url: String, val headers: Map<String, String>, val body: String)

    val sent = ArrayList<Sent>()

    private fun next(url: String, headers: Map<String, String>, body: String): List<String> {
        sent += Sent(url, headers, body)
        return answers[(sent.size - 1).coerceAtMost(answers.lastIndex)]()
    }

    override suspend fun get(url: String, headers: Map<String, String>) = next(url, headers, "").joinToString("\n")

    override fun post(url: String, headers: Map<String, String>, body: String): Flow<String> =
        flow { next(url, headers, body).forEach { emit(it) } }
}

internal fun claudeAnswer(vararg pieces: String, ending: String = "end_turn"): List<String> = buildList {
    fun event(data: String) {
        add("event: anything")
        add("data: $data")
        add("")
    }
    event("""{"type":"message_start","message":{"id":"m"}}""")
    event("""{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hm"}}""")
    event("""{"type":"ping"}""")
    for (piece in pieces) event("""{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"$piece"}}""")
    event("""{"type":"message_delta","delta":{"stop_reason":"$ending"},"usage":{"output_tokens":5}}""")
    event("""{"type":"message_stop"}""")
}

internal fun openAiAnswer(vararg pieces: String, ending: String = "stop", done: Boolean = true): List<String> = buildList {
    add("""data: {"choices":[{"delta":{"role":"assistant","content":""},"finish_reason":null}]}""")
    add("")
    for (piece in pieces) {
        add("""data: {"choices":[{"delta":{"content":"$piece"},"finish_reason":null}]}""")
        add("")
    }
    add("""data: {"choices":[{"delta":{},"finish_reason":"$ending"}]}""")
    add("")
    if (done) add("data: [DONE]")
}
