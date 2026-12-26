package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AiDocumentAssistant
import io.github.nikhil914.pdfapp.assist.AssistException
import io.github.nikhil914.pdfapp.data.TextStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AiSettings(
    /** Null until the user has set one up. Nothing is sent anywhere before. */
    val choice: AiChoice? = null,
    /** Hosts that may be sent text without asking for each document. */
    val trustedHosts: Set<String> = emptySet(),
)

/** The model the user set up, its key, and where text may go. Shared by all tabs. */
class AiConnections(
    private val storage: TextStorage,
    private val secrets: SecretStore,
    private val http: AiHttp,
    /** Whether a model can run on this machine. */
    canRunHere: Boolean,
) {
    private val lock = Mutex()

    /** Keys the system could not keep. They are gone when the app closes. */
    private val unsavedKeys = HashMap<String, String>()
    private val mutableSettings = MutableStateFlow(AiSettings())

    val settings: StateFlow<AiSettings> = mutableSettings.asStateFlow()
    val services: List<AiService> = AiService.entries.filter { it != AiService.OnDevice || canRunHere }

    suspend fun load() = lock.withLock {
        val stored = storage.read() ?: return@withLock
        mutableSettings.value = runCatching { json.decodeFromString<AiSettings>(stored) }.getOrDefault(AiSettings())
    }

    suspend fun hasKey(choice: AiChoice): Boolean = try {
        key(choice.host) != null
    } catch (_: SecretException) {
        false
    }

    /**
     * The models the service offers, which also shows that the key works. An empty [key] stands for
     * the stored one.
     *
     * @throws AssistException when it does not answer with any
     */
    suspend fun models(choice: AiChoice, key: String): List<AiModel> {
        choice.addressProblem?.let { throw AssistException(it) }
        val models = chatModel(choice.copy(model = ""), usable(choice, key), http).models()
        if (models.isEmpty()) throw AssistException("${choice.destination} offers no models. Enter the name of one yourself.")
        return models.sortedByDescending { it.id == choice.service.preferredModel }
    }

    /**
     * Uses [choice] from now on. An empty [key] keeps the stored one. Returns a warning when the key
     * could not be stored safely and has to be entered again next time.
     *
     * @throws AssistException when something is missing
     */
    suspend fun use(choice: AiChoice, key: String): String? {
        choice.addressProblem?.let { throw AssistException(it) }
        if (choice.model.isBlank()) throw AssistException("Choose a model.")
        val entered = usable(choice, key)
        var warning: String? = null
        if (key.isNotBlank()) {
            try {
                secrets.write(choice.host, entered)
                unsavedKeys -= choice.host
            } catch (failure: SecretException) {
                unsavedKeys[choice.host] = entered
                warning = "${failure.message} The key is kept only until you close the app."
            }
        }
        update { it.copy(choice = choice) }
        return warning
    }

    /** @throws AssistException when this cannot be stored */
    suspend fun trust(host: String) = update { it.copy(trustedHosts = it.trustedHosts + host) }

    /**
     * Takes back what [trust] allowed.
     *
     * @throws AssistException when this cannot be stored
     */
    suspend fun askAgain(host: String) = update { it.copy(trustedHosts = it.trustedHosts - host) }

    /**
     * Removes the key of [choice] and the permission to send text there without asking.
     *
     * @throws AssistException when the system keeps the key
     */
    suspend fun forget(choice: AiChoice) {
        unsavedKeys -= choice.host
        try {
            secrets.delete(choice.host)
        } catch (failure: SecretException) {
            throw AssistException(failure.message.orEmpty(), failure)
        }
        update {
            it.copy(choice = it.choice?.takeIf { used -> used.host != choice.host }, trustedHosts = it.trustedHosts - choice.host)
        }
    }

    /**
     * The assistant for [choice].
     *
     * @throws AssistException when its key is missing
     */
    suspend fun assistant(choice: AiChoice): AiDocumentAssistant = ModelAssistant(
        name = choice.model,
        sendsDataAway = !choice.staysHere,
        model = chatModel(choice, usable(choice, ""), http),
        // The rest is for the instructions, the answer and what counting by guess gets wrong.
        budget = if (choice.service.hasOwnAddress) choice.contextTokens * 6 / 10 else LARGE_BUDGET,
    )

    private suspend fun usable(choice: AiChoice, entered: String): String {
        val key = entered.trim().ifEmpty {
            try {
                key(choice.host).orEmpty()
            } catch (failure: SecretException) {
                throw AssistException(failure.message.orEmpty(), failure)
            }
        }
        if (key.isEmpty() && choice.service.needsKey) throw AssistException("Enter your key for ${choice.service.label}.")
        // Anything else cannot be part of a key, and a line break would end the header it is sent in.
        if (key.any { it !in '!'..'~' }) throw AssistException("The key contains a character that keys never have. Copy it again.")
        return key
    }

    private suspend fun key(host: String): String? = unsavedKeys[host] ?: secrets.read(host)

    private suspend fun update(change: (AiSettings) -> AiSettings) = lock.withLock {
        val next = change(mutableSettings.value)
        mutableSettings.value = next
        try {
            storage.write(json.encodeToString(next))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw AssistException("The AI settings could not be saved: ${failure.message}", failure)
        }
    }

    private companion object {
        /** Fits every current model of the known services, and keeps one request from costing much. */
        const val LARGE_BUDGET = 100_000
        val json = Json { ignoreUnknownKeys = true }
    }
}
