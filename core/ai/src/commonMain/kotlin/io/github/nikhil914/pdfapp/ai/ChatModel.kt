package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AssistException
import io.github.nikhil914.pdfapp.assist.Exchange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal class ChatRequest(
    val instructions: String,
    /** The document's text. It stays in front of the conversation, so services can reuse it between questions. */
    val material: String,
    /** Whether later questions will send the same [material] again. */
    val materialStays: Boolean,
    val history: List<Exchange>,
    val question: String,
)

/** A model behind one service's way of talking. Failures are [AssistException]s. */
internal interface ChatModel {
    /** The answer piece by piece. It ends normally only when the model finished it. */
    fun reply(request: ChatRequest): Flow<String>

    suspend fun models(): List<AiModel>
}

internal fun chatModel(choice: AiChoice, key: String, http: AiHttp): ChatModel =
    if (choice.service == AiService.Claude) ClaudeChat(choice, key, http) else OpenAiChat(choice, key, http)

private class ClaudeChat(private val choice: AiChoice, key: String, private val http: AiHttp) : ChatModel {
    private val headers = mapOf("x-api-key" to key, "anthropic-version" to "2026-10-21")

    override fun reply(request: ChatRequest): Flow<String> = flow {
        val body = buildJsonObject {
            put("model", choice.model)
            put("max_tokens", MAX_ANSWER)
            put("stream", true)
            put("system", request.instructions)
            putJsonArray("messages") {
                val questions = request.history.map { it.question } + request.question
                questions.forEachIndexed { index, question ->
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            if (index == 0) {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", request.material)
                                    if (request.materialStays) putJsonObject("cache_control") { put("type", "ephemeral") }
                                }
                            }
                            addJsonObject {
                                put("type", "text")
                                put("text", question)
                            }
                        }
                    }
                    request.history.getOrNull(index)?.let { message("assistant", it.answer) }
                }
            }
        }
        var ending: String? = null
        var complete = false
        http.post(choice.at("/messages"), headers, body.toString()).events().takeWhile { !complete }.collect { data ->
            val event = parse(data) ?: return@collect
            when (event.text("type")) {
                "content_block_delta" -> event.child("delta")?.takeIf { it.text("type") == "text_delta" }?.text("text")?.let { emit(it) }
                "message_delta" -> event.child("delta")?.text("stop_reason")?.let { ending = it }
                "message_stop" -> complete = true
                "error" -> throw streamProblem(choice, event)
            }
        }
        when (ending) {
            "max_tokens" -> throw AssistException(CUT_OFF)
            "model_context_window_exceeded" -> throw AssistException(TOO_LONG)
            "refusal" -> throw AssistException("${choice.service.label} declined to answer this.")
        }
        if (!complete) throw AssistException(BROKEN_OFF)
    }.explained(choice)

    override suspend fun models(): List<AiModel> = explained(choice) {
        listOf(parse(http.get(choice.at("/models?limit=1000"), headers))).entries().mapNotNull { model ->
            model.text("id")?.let { AiModel(it, model.text("display_name") ?: it) }
        }
    }

    private companion object {
        /** Includes what the model thinks before it answers. */
        const val MAX_ANSWER = 32_000
    }
}

/** Also spoken by Gemini, Ollama, LM Studio and many others. */
private class OpenAiChat(private val choice: AiChoice, key: String, private val http: AiHttp) : ChatModel {
    private val headers = if (key.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $key")

    override fun reply(request: ChatRequest): Flow<String> = flow {
        val body = buildJsonObject {
            put("model", choice.model)
            put("stream", true)
            putJsonArray("messages") {
                message("system", request.instructions)
                val questions = request.history.map { it.question } + request.question
                questions.forEachIndexed { index, question ->
                    message("user", if (index == 0) "${request.material}\n\n$question" else question)
                    request.history.getOrNull(index)?.let { message("assistant", it.answer) }
                }
            }
        }
        var ending: String? = null
        var complete = false
        http.post(choice.at("/chat/completions"), headers, body.toString()).events().takeWhile { !complete }.collect { data ->
            if (data.trim() == "[DONE]") {
                complete = true
                return@collect
            }
            val event = parse(data) ?: return@collect
            if (event["error"] != null) throw streamProblem(choice, event)
            val first = (event["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@collect
            first.child("delta")?.text("content")?.let { if (it.isNotEmpty()) emit(it) }
            first.text("finish_reason")?.let { ending = it }
        }
        when (ending) {
            "length" -> throw AssistException(CUT_OFF)
            "content_filter" -> throw AssistException("${choice.destination} declined to answer this.")
        }
        // Some servers leave out the closing mark but say why they finished.
        if (!complete && ending == null) throw AssistException(BROKEN_OFF)
    }.explained(choice)

    override suspend fun models(): List<AiModel> = explained(choice) {
        val ids = listOf(parse(http.get(choice.at("/models"), headers))).entries().mapNotNull { it.text("id")?.removePrefix("models/") }
        val chat = if (choice.service.hasOwnAddress) ids else ids.filter { id -> OTHER_KINDS.none { it in id } }
        chat.distinct().sorted().map { AiModel(it) }
    }

    private companion object {
        /** Parts of the names of models that make or read something else than text. */
        val OTHER_KINDS = listOf(
            "embedding", "tts", "whisper", "dall-e", "image", "audio", "realtime", "moderation", "transcribe", "sora",
            "imagen", "veo", "live", "lyria",
        )
    }
}

private fun kotlinx.serialization.json.JsonArrayBuilder.message(role: String, text: String) = addJsonObject { message(role, text) }

private fun JsonObjectBuilder.message(role: String, text: String) {
    put("role", role)
    put("content", text)
}

private val json = Json { ignoreUnknownKeys = true }

private fun parse(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject

private fun JsonObject.child(name: String) = get(name) as? JsonObject

private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull

private fun List<JsonObject?>.entries(): List<JsonObject> =
    flatMap { (it?.get("data") as? JsonArray).orEmpty() }.filterIsInstance<JsonObject>()

private const val CUT_OFF = "The answer reached the longest length this model may write, so its end is missing."
private const val BROKEN_OFF = "The connection ended before the answer was complete."
private const val TOO_LONG = "This is more text than the model can take in at once. Choose fewer pages or another model."

private fun Flow<String>.explained(choice: AiChoice): Flow<String> =
    catch { throw if (it is HttpFailure) problem(choice, it) else it }

private suspend fun <T> explained(choice: AiChoice, block: suspend () -> T): T = try {
    block()
} catch (failure: HttpFailure) {
    throw problem(choice, failure)
}

private fun problem(choice: AiChoice, failure: HttpFailure): AssistException {
    val place = choice.destination
    // Some services repeat part of a refused key, so their words are left out there.
    val said = if (failure.status == 401) null else said(runCatching { json.parseToJsonElement(failure.body) }.getOrNull())
    val message = when (failure.status) {
        null -> if (choice.staysHere) {
            "No server answers at ${choice.address}. Start Ollama, LM Studio or another one first."
        } else {
            "$place cannot be reached. Check the internet connection."
        }
        401 -> "$place did not accept the key."
        402 -> "$place reports a problem with payment."
        403 -> "$place does not allow this with your key."
        404 -> if (choice.model.isEmpty()) "Nothing was found at ${choice.address}." else "$place does not offer the model ${choice.model}."
        413 -> TOO_LONG
        429 -> "$place has reached a limit of your account. Wait a moment, or check your credit there."
        500, 502, 503, 504, 529 -> "$place is overloaded or has a fault. Try again later."
        else -> "$place refused the request (${failure.status})."
    }
    return AssistException(if (said == null) message else "$message It says: $said", failure)
}

private fun streamProblem(choice: AiChoice, event: JsonObject): AssistException =
    AssistException("${choice.destination} stopped with a fault." + said(event)?.let { " It says: $it" }.orEmpty())

/** The service's own explanation, wherever it puts it. */
private fun said(body: JsonElement?): String? {
    val holder = (if (body is JsonArray) body.firstOrNull() else body) as? JsonObject ?: return null
    val text = when (val error = holder["error"]) {
        is JsonObject -> error.text("message")
        is JsonPrimitive -> error.contentOrNull
        else -> null
    }?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return if (text.length > MAX_SAID) text.take(MAX_SAID) + "…" else text
}

private const val MAX_SAID = 300
