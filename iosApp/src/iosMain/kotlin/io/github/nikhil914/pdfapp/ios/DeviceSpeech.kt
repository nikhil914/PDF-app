package io.github.nikhil914.pdfapp.ios

import io.github.nikhil914.pdfapp.speech.SoundChange
import io.github.nikhil914.pdfapp.speech.SoundOutput
import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.setActive
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSRange
import platform.darwin.NSObject
import platform.darwin.NSObjectProtocol

/** The voices of iOS. All that it offers to apps work on the device. */
@OptIn(ExperimentalForeignApi::class)
class DeviceSpeech : SpeechEngine {
    private val synthesizer = AVSpeechSynthesizer()

    /** The synthesizer itself does not hold on to it. */
    private var listener: Listener? = null

    override val sound: SoundOutput = DeviceSound()

    override suspend fun voices(): VoiceList {
        val usual = AVSpeechSynthesisVoice.voiceWithLanguage(null)?.identifier
        val voices = AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>()
        return VoiceList(voices.map { Voice(it.identifier, it.name, it.language, it.identifier == usual) })
    }

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = callbackFlow {
        val chosen = AVSpeechSynthesisVoice.voiceWithIdentifier(voice.id)
            ?: throw SpeechException("This voice is no longer on the device. Choose another one.")
        val utterance = AVSpeechUtterance.speechUtteranceWithString(text)
        utterance.voice = chosen
        utterance.rate = rateFor(speed)
        listener = Listener(utterance, onWord = { trySend(it) }, onEnd = { close() })
        synthesizer.delegate = listener
        synthesizer.speakUtterance(utterance)
        awaitClose {
            synthesizer.delegate = null
            listener = null
            synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        }
    }

    /** The scale of iOS runs from 0 to 1 with the normal speed in the middle, and is steeper above it. */
    private fun rateFor(speed: Float): Float =
        if (speed <= 1f) AVSpeechUtteranceDefaultSpeechRate * speed else AVSpeechUtteranceDefaultSpeechRate + (speed - 1f) * RATE_STEP

    private companion object {
        const val RATE_STEP = 0.1f
    }
}

@OptIn(ExperimentalForeignApi::class)
private class Listener(
    private val utterance: AVSpeechUtterance,
    private val onWord: (Int) -> Unit,
    private val onEnd: () -> Unit,
) : NSObject(), AVSpeechSynthesizerDelegateProtocol {
    override fun speechSynthesizer(
        synthesizer: AVSpeechSynthesizer,
        willSpeakRangeOfSpeechString: CValue<NSRange>,
        utterance: AVSpeechUtterance,
    ) {
        if (utterance == this.utterance) onWord(willSpeakRangeOfSpeechString.useContents { location.toInt() })
    }

    @ObjCSignatureOverride
    override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
        if (didFinishSpeechUtterance == utterance) onEnd()
    }
}

/** Keeps the voice on while the screen is off, and gives way to calls. */
@OptIn(ExperimentalForeignApi::class)
private class DeviceSound : SoundOutput {
    private val observers = ArrayList<NSObjectProtocol>()

    override fun claim(onChange: (SoundChange) -> Unit): Boolean {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeSpokenAudio, 0u, null)
        if (!session.setActive(true, null)) return false
        forget()
        observe(AVAudioSessionInterruptionNotification) { note ->
            val began = note.number(AVAudioSessionInterruptionTypeKey) == AVAudioSessionInterruptionTypeBegan
            onChange(if (began) SoundChange.Interrupted else SoundChange.Returned)
        }
        observe(AVAudioSessionRouteChangeNotification) { note ->
            if (note.number(AVAudioSessionRouteChangeReasonKey) == AVAudioSessionRouteChangeReasonOldDeviceUnavailable) onChange(SoundChange.Lost)
        }
        return true
    }

    override fun release() {
        forget()
        AVAudioSession.sharedInstance().setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
    }

    private fun observe(name: String?, action: (NSNotification) -> Unit) {
        observers += NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { it?.let(action) }
    }

    private fun forget() {
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        observers.clear()
    }

    private fun NSNotification.number(key: String?): ULong? = (userInfo?.get(key) as? NSNumber)?.unsignedLongValue
}
