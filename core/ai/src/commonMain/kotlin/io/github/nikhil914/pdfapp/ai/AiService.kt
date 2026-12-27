package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AssistProblem
import kotlinx.serialization.Serializable

/** Where a model can run. Each needs a key the user brings, except models on the user's own computer. */
@Serializable
enum class AiService(
    val label: String,
    /** Fixed for the known services; a suggestion where the user may enter another. */
    val address: String,
    /** Where the user gets a key. */
    val keyPage: String? = null,
    /** Chosen when the service offers it and the user has not picked one. */
    internal val preferredModel: String? = null,
) {
    Claude("Claude", "https://api.anthropic.com/v1", "https://platform.claude.com/settings/keys", "claude-opus-5-6"),
    OpenAi("OpenAI", "https://api.openai.com/v1", "https://platform.openai.com/api-keys"),
    Gemini("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey"),
    OnDevice("This computer", "http://localhost:11434/v1"),
    Other("Other", ""),
    ;

    val hasOwnAddress: Boolean get() = this == OnDevice || this == Other
    val needsKey: Boolean get() = !hasOwnAddress
}

/** One way to reach a model. */
@Serializable
data class AiChoice(
    val service: AiService = AiService.Claude,
    val address: String = service.address,
    val model: String = "",
    /** How much the model can take in at once, for services that do not say. */
    val contextTokens: Int = SMALL_CONTEXT,
) {
    val host: String get() = hostOf(address)

    /** Text sent to a server on this machine does not leave it. */
    val staysHere: Boolean get() = isLoopback(host)

    /** What the user is told about where text goes. */
    val destination: String get() = if (service.hasOwnAddress) host else "${service.label} ($host)"

    /** What is wrong with the address, or null when it can be used. */
    val addressProblem: AssistProblem? get() {
        val scheme = address.substringBefore("://", "").lowercase()
        return when {
            (scheme != "https" && scheme != "http") || host.isEmpty() || address.any { it.isWhitespace() } ->
                AssistProblem.AddressInvalid
            '@' in address.substringAfter("://").substringBefore('/') -> AssistProblem.AddressWithUserName
            scheme == "http" && !staysHere -> AssistProblem.AddressNotSecure
            else -> null
        }
    }

    internal fun at(path: String) = address.trimEnd('/') + path

    companion object {
        /** What Ollama gives a model unless told otherwise. */
        const val SMALL_CONTEXT = 4_096
    }
}

class AiModel(val id: String, val label: String = id)

private fun hostOf(address: String): String {
    val authority = address.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@')
    return (if (host.startsWith('[')) host.substringBefore(']') + "]" else host.substringBefore(':')).lowercase()
}

private fun isLoopback(host: String) = host == "localhost" || host == "127.0.0.1" || host == "[::1]"
