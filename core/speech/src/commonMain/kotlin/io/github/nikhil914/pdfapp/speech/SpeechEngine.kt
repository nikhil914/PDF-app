package io.github.nikhil914.pdfapp.speech

import kotlinx.coroutines.flow.Flow

/**
 * A voice of this device that works without the internet.
 *
 * @param language a BCP 47 tag such as "en-GB"
 * @param standard the one the system uses unless the user chose otherwise, if it says so
 */
data class Voice(val id: String, val name: String, val language: String, val standard: Boolean = false)

/** @param onlineLeftOut there are more voices, but they would send the text to a service on the internet */
class VoiceList(val voices: List<Voice>, val onlineLeftOut: Boolean = false)

/** The voices of the system. All calls come from the UI thread. */
interface SpeechEngine {
    /** Asked again each time the user looks at the voices, so newly installed ones appear. */
    suspend fun voices(): VoiceList

    /**
     * Speaks [text], a sentence or a part of one, and completes when it has been heard. Emits the place
     * in [text] of each word as it is spoken, where the system tells. Cancelling silences it at once.
     *
     * @param speed 1 is the normal speed of the voice, 2 is twice as fast
     * @throws SpeechException when it cannot be spoken
     */
    fun speak(text: String, voice: Voice, speed: Float): Flow<Int>

    val sound: SoundOutput get() = FreeSound

    /** Opens the place where voices are added; null where the app cannot do that. */
    val openVoiceSettings: (() -> Unit)? get() = null

    /** Lets go of what the system holds for speaking. The next call starts it again. */
    fun release() = Unit
}

/** [message] is fit to show. */
class SpeechException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Sharing the loudspeaker with calls and other apps. */
interface SoundOutput {
    /** Asks for the sound before reading starts or goes on. False while something more important has it, such as a call. */
    fun claim(onChange: (SoundChange) -> Unit): Boolean

    fun release()
}

enum class SoundChange {
    /** Something else needs the sound for a moment, such as a call or a spoken direction. [Returned] follows. */
    Interrupted,

    /** The sound is ours again after an interruption. */
    Returned,

    /** Another app has started playing, or the headphones were pulled out. */
    Lost,
}

/** For systems that mix the sound of all programs. */
object FreeSound : SoundOutput {
    override fun claim(onChange: (SoundChange) -> Unit) = true

    override fun release() = Unit
}
