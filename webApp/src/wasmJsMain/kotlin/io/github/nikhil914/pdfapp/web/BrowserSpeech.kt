package io.github.nikhil914.pdfapp.web

import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withTimeoutOrNull

/** The voices of the browser that are on the device. Chrome and Edge offer others that send the text to Google or Microsoft. */
class BrowserSpeech : SpeechEngine {
    init {
        // Chrome talks on after the page is gone.
        silenceWhenLeaving()
    }

    override suspend fun voices(): VoiceList {
        // Some browsers look for them only when asked for the first time.
        withTimeoutOrNull(PATIENCE) { while (browserVoices().length == 0) delay(100) }
        val all = browserVoices().toList()
        val local = all.filter { it.localService }
        return VoiceList(
            local.map { Voice(it.voiceURI, it.name, it.lang.replace('_', '-'), it.default) }.distinctBy { it.id },
            onlineLeftOut = local.size < all.size,
        )
    }

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = callbackFlow {
        val chosen = browserVoices().toList().find { it.localService && it.voiceURI == voice.id }
            ?: throw SpeechException("This voice is no longer there. Choose another one.")
        val utterance = startSpeaking(
            text,
            chosen,
            speed.toDouble(),
            onWord = { trySend(it) },
            onEnd = { close() },
            onError = { close(SpeechException(explain(it))) },
        )
        awaitClose { stopSpeaking(utterance) }
    }

    private fun explain(error: String) = when (error) {
        "not-allowed" -> "The browser does not let this page speak yet. Press play again."
        "voice-unavailable", "language-unavailable" -> "This voice does not work here. Choose another one."
        "audio-busy", "audio-hardware" -> "The browser has no sound to speak with. Check the loudspeaker."
        else -> "The browser stopped speaking. Press play to go on."
    }

    private companion object {
        const val PATIENCE = 1_500L
    }
}

private external interface BrowserVoice : JsAny {
    val voiceURI: String
    val name: String
    val lang: String
    val localService: Boolean
    val default: Boolean
}

private fun browserVoices(): JsArray<BrowserVoice> = js("(window.speechSynthesis ? window.speechSynthesis.getVoices() : [])")

/** Returns the utterance, which some browsers forget halfway unless it is held on to. */
private fun startSpeaking(
    text: String,
    voice: BrowserVoice,
    rate: Double,
    onWord: (Int) -> Unit,
    onEnd: () -> Unit,
    onError: (String) -> Unit,
): JsAny = js(
    """
    (() => {
        const utterance = new SpeechSynthesisUtterance(text);
        utterance.voice = voice;
        utterance.lang = voice.lang;
        utterance.rate = rate;
        utterance.onboundary = event => { if (event.name !== 'sentence') onWord(event.charIndex); };
        utterance.onend = () => onEnd();
        utterance.onerror = event => onError(event.error);
        window.speechSynthesis.cancel();
        window.speechSynthesis.resume();
        window.speechSynthesis.speak(utterance);
        return utterance;
    })()
    """,
)

private fun stopSpeaking(utterance: JsAny): Unit = js(
    """
    (() => {
        utterance.onboundary = utterance.onend = utterance.onerror = null;
        window.speechSynthesis.cancel();
    })()
    """,
)

private fun silenceWhenLeaving(): Unit =
    js("window.addEventListener('pagehide', () => { if (window.speechSynthesis) window.speechSynthesis.cancel(); })")
