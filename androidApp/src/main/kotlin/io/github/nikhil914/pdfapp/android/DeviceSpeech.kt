package io.github.nikhil914.pdfapp.android

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.nikhil914.pdfapp.speech.SoundChange
import io.github.nikhil914.pdfapp.speech.SoundOutput
import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import android.speech.tts.Voice as DeviceVoice

/** The voices of the phone's text-to-speech service. */
class DeviceSpeech(private val context: Context) : SpeechEngine {
    private class Connection(context: Context) {
        val status = CompletableDeferred<Int>()

        // Without any speech service the answer comes before the constructor returns.
        val speech = TextToSpeech(context) { status.complete(it) }
        val service: String? = speech.defaultEngine
    }

    private var connection: Connection? = null

    /** By name. Kept when the connection ends, since the list is not asked for again before the next reading. */
    private var known = emptyMap<String, DeviceVoice>()
    private var utterances = 0
    private var isSpeaking = false

    override val sound: SoundOutput = DeviceSound(context)

    override val openVoiceSettings: () -> Unit = ::openSettings

    override suspend fun voices(): VoiceList {
        // The user may have chosen another speech service in the settings.
        connection?.let { if (!isSpeaking && it.speech.defaultEngine != it.service) release() }
        val current = connect() ?: return VoiceList(emptyList())
        val (all, list) = withContext(Dispatchers.Default) {
            val all = answer { current.speech.voices }.orEmpty()
            all to voiceList(all, answer { current.speech.defaultVoice ?: current.speech.voice })
        }
        // Reading ended while the service was answering, which took the connection away.
        if (connection !== current) return voices()
        known = all.filter { it.isLocal }.associateBy { it.name }
        return list
    }

    /** The services are made by many companies, and some fail at simple questions. */
    private fun <T> answer(ask: () -> T?): T? = try {
        ask()
    } catch (_: RuntimeException) {
        null
    }

    /** Null when the phone has no speech service, or one that does not start. */
    private suspend fun connect(): Connection? {
        val current = connection ?: Connection(context.applicationContext).also { connection = it }
        val status = withTimeoutOrNull(START_TIME) { current.status.await() }
        if (connection !== current) return connect()
        if (status == TextToSpeech.SUCCESS) return current
        release()
        return null
    }

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = callbackFlow {
        if (voice.id !in known) voices()
        val speech = connect()?.speech
            ?: throw SpeechException("The speech service of this device did not start. Check it in the settings.")
        val id = "${++utterances}"
        val parts = text.indices.step(TextToSpeech.getMaxSpeechInputLength()).associateBy { "$id-$it" }
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit

            override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
                parts[utteranceId]?.let { trySend(it + start) }
            }

            override fun onDone(utteranceId: String) {
                if (utteranceId == parts.keys.last()) close()
            }

            override fun onStop(utteranceId: String, interrupted: Boolean) = fail(utteranceId, STOPPED)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = fail(utteranceId, STOPPED)

            override fun onError(utteranceId: String, errorCode: Int) = fail(utteranceId, explain(errorCode))

            private fun fail(utteranceId: String, message: String) {
                if (utteranceId in parts) close(SpeechException(message))
            }
        })
        // Without a voice of its own a sentence is read by the standard one, which may send it to the internet.
        val chosen = known[voice.id]
        if (chosen == null || speech.setVoice(chosen) != TextToSpeech.SUCCESS) {
            throw SpeechException("This voice is no longer on the device. Choose another one.")
        }
        speech.setSpeechRate(speed)
        speech.setAudioAttributes(SPEECH_SOUND)
        isSpeaking = true
        for ((part, start) in parts) {
            val piece = text.substring(start, (start + TextToSpeech.getMaxSpeechInputLength()).coerceAtMost(text.length))
            val mode = if (start == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (speech.speak(piece, mode, OFFLINE, part) != TextToSpeech.SUCCESS) {
                release()
                throw SpeechException(STOPPED)
            }
        }
        // A service that crashes or is updated goes away without a word.
        val watch = launch {
            var silent = 0
            while (silent < 2) {
                delay(WATCH_TIME)
                if (speech.isSpeaking) silent = 0 else silent++
            }
            release()
            close(SpeechException(STOPPED))
        }
        awaitClose {
            isSpeaking = false
            watch.cancel()
            speech.stop()
        }
    }

    private fun explain(error: Int) = when (error) {
        TextToSpeech.ERROR_NETWORK, TextToSpeech.ERROR_NETWORK_TIMEOUT -> "This voice needs the internet. Choose another one."
        TextToSpeech.ERROR_NOT_INSTALLED_YET -> "This voice is still being downloaded. Try again later or choose another one."
        TextToSpeech.ERROR_SYNTHESIS, TextToSpeech.ERROR_INVALID_REQUEST ->
            "This voice could not read the sentence. Go on to the next one or choose another voice."
        else -> STOPPED
    }

    override fun release() {
        val ended = connection ?: return
        connection = null
        isSpeaking = false
        ended.speech.shutdown()
        ended.status.complete(TextToSpeech.STOPPED)
    }

    private fun openSettings() {
        for (action in listOf("com.android.settings.TTS_SETTINGS", TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) {
            try {
                return context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    private companion object {
        const val START_TIME = 10_000L
        const val WATCH_TIME = 5_000L
        const val STOPPED = "The speech service of this device stopped. Press play to go on."

        /** Asked for as well, in case a service does not keep to the voice that was set. */
        @Suppress("DEPRECATION")
        val OFFLINE = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true") }
    }
}

private class DeviceSound(private val context: Context) : SoundOutput {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var onChange: ((SoundChange) -> Unit)? = null

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(SPEECH_SOUND)
        // Words under a spoken direction are lost, so reading pauses where music would only turn down.
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(::focusChanged, handler)
        .build()

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            onChange?.invoke(SoundChange.Lost)
        }
    }

    override fun claim(onChange: (SoundChange) -> Unit): Boolean {
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        if (this.onChange == null) context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        this.onChange = onChange
        takeButtons()
        return true
    }

    /**
     * Android sends the buttons of headphones to the app that played last. The voice is played by the speech service,
     * so the app plays a moment of silence of its own.
     */
    private fun takeButtons() {
        val silence = ByteArray(SAMPLE_RATE / 5 * 2)
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(SPEECH_SOUND)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(silence.size)
                .build()
            track.write(silence, 0, silence.size)
            track.play()
            handler.postDelayed(track::release, 1_000)
        } catch (_: UnsupportedOperationException) {
        } catch (_: IllegalStateException) {
        }
    }

    override fun release() {
        manager.abandonAudioFocusRequest(request)
        if (onChange != null) context.unregisterReceiver(unplugged)
        onChange = null
    }

    private fun focusChanged(change: Int) {
        val meaning = when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> SoundChange.Returned
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> SoundChange.Interrupted
            AudioManager.AUDIOFOCUS_LOSS -> SoundChange.Lost
            else -> return
        }
        onChange?.invoke(meaning)
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
    }
}

private val SPEECH_SOUND = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

private val DeviceVoice.isLocal
    get() = !isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty()

/** Services name their voices like "en-gb-x-gba-local", so they are called by their language and numbered, the best one first. */
internal fun voiceList(all: Collection<DeviceVoice>, standard: DeviceVoice?): VoiceList {
    val local = all.filter { it.isLocal }.sortedWith(compareByDescending<DeviceVoice> { it.quality }.thenBy { it.name })
    val usual = local.find { it.name == standard?.name }
        ?: local.find { it.locale.tag() == standard?.locale?.tag() }
        ?: local.find { it.locale.tag().substringBefore('-') == standard?.locale?.tag()?.substringBefore('-') }
    val voices = local.groupBy { it.locale.title() }.toSortedMap().flatMap { (title, alike) ->
        alike.mapIndexed { index, voice ->
            Voice(
                id = voice.name,
                name = if (alike.size == 1) title else "$title ${index + 1}",
                language = voice.locale.tag(),
                standard = voice === usual,
            )
        }
    }
    return VoiceList(voices, onlineLeftOut = all.any { it.isNetworkConnectionRequired })
}

private fun Locale.title() = Locale.forLanguageTag(tag()).displayName.replaceFirstChar { it.titlecase() }

/** Some services still answer with the three-letter codes that Android once asked for. */
private fun Locale.tag(): String {
    if (language.length < 3 && country.length < 3) return toLanguageTag()
    val language = Locale.getISOLanguages().find { Locale.forLanguageTag(it).isO3Language == language } ?: language
    val country = Locale.getISOCountries().find { Locale.forLanguageTag("und-$it").isO3Country == country } ?: country
    return if (country.isEmpty()) language else "$language-$country"
}
