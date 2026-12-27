package io.github.nikhil914.pdfapp.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.COMBindingBaseObject
import com.sun.jna.platform.win32.COM.COMException
import com.sun.jna.platform.win32.COM.COMUtils
import com.sun.jna.platform.win32.COM.Dispatch
import com.sun.jna.platform.win32.COM.IDispatch
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Guid.REFIID
import com.sun.jna.platform.win32.OaIdl
import com.sun.jna.platform.win32.OaIdl.DISPIDByReference
import com.sun.jna.platform.win32.OaIdl.EXCEPINFO
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.OleAuto
import com.sun.jna.platform.win32.OleAuto.DISPPARAMS
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.Variant.VARIANT
import com.sun.jna.platform.win32.WinDef.WORD
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * The Speech API of Windows. Everything happens on one thread, which belongs to the multithreaded apartment
 * of COM, because only there nobody has to handle window messages for it.
 */
internal class WindowsSpeech : SpeechEngine {
    private val executor = Executors.newSingleThreadExecutor { thread(start = false, isDaemon = true, name = "Speech", block = it::run) }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var ready = false
    private var speaker: Speaker? = null

    override suspend fun voices(): VoiceList = withContext(dispatcher) {
        try {
            initialise()
            installedVoices()
        } catch (_: COMException) {
            VoiceList(emptyList())
        } catch (_: LinkageError) {
            VoiceList(emptyList())
        }
    }

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = flow {
        try {
            val speaker = speaker()
            speaker.choose(voice.id)
            speaker.speed(speed)
            val stream = speaker.start(text)
            var ended = false
            try {
                var word = -1
                while (!ended) {
                    ended = speaker.ended()
                    val at = speaker.word(stream)
                    if (at != null && at != word && at in text.indices) {
                        word = at
                        emit(at)
                    }
                    if (!ended) delay(POLL)
                    if (this@WindowsSpeech.speaker !== speaker) throw CancellationException("The voice was released")
                }
            } finally {
                if (!ended && this@WindowsSpeech.speaker === speaker) speaker.silence()
            }
            if (speaker.failed()) throw SpeechException(FAILED)
        } catch (failure: COMException) {
            drop()
            throw SpeechException(FAILED, failure)
        } catch (failure: LinkageError) {
            throw SpeechException(FAILED, failure)
        }
    }.flowOn(dispatcher)

    override val openVoiceSettings: () -> Unit = {
        try {
            Shell32.INSTANCE.ShellExecute(null, "open", "ms-settings:speech", null, null, WinUser.SW_SHOWNORMAL)
        } catch (_: LinkageError) {
            // The settings can still be opened by hand.
        }
    }

    override fun release() = executor.execute(::drop)

    private fun initialise() {
        if (ready) return
        COMUtils.checkRC(Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_MULTITHREADED))
        ready = true
    }

    private fun speaker(): Speaker {
        initialise()
        return speaker ?: Speaker().also { speaker = it }
    }

    private fun drop() {
        val dropped = speaker ?: return
        speaker = null
        dropped.silence()
        dropped.close()
    }

    private companion object {
        const val POLL = 30L
        const val FAILED = "Windows could not speak with this voice. Choose another one, or check the sound of this computer."
    }
}

/** A voice as Windows describes it. [language] holds numbers of languages, such as "409;9". */
internal class WindowsVoice(val id: String, val description: String, val language: String)

private class Speaker : AutoCloseable {
    private val api = Automation("SAPI.SpVoice")
    private var chosen: String? = null

    fun choose(id: String) {
        if (id == chosen) return
        Automation("SAPI.SpObjectToken").use { token ->
            withText(id) { token.call("SetId", it) }
            api.refer("Voice", token)
        }
        chosen = id
    }

    fun speed(speed: Float) = api.put("Rate", windowsRate(speed))

    /** Returns the number of the text among those given to the voice. */
    fun start(text: String): Int = speak(text, ASYNC or NOT_XML)

    fun silence() {
        try {
            speak("", ASYNC or PURGE)
        } catch (_: COMException) {
            // The voice has failed, which silences it as well.
        }
    }

    fun ended(): Boolean = api.call("WaitUntilDone", VARIANT(0)).booleanValue()

    /** Where in the text the voice is, once it has begun with the text numbered [stream]. */
    fun word(stream: Int): Int? = api.read("Status").use { status ->
        val speaking = status.number("RunningState") == SPEAKING && status.number("CurrentStreamNumber") == stream
        if (speaking && status.number("InputWordLength") > 0) status.number("InputWordPosition") else null
    }

    fun failed(): Boolean = api.read("Status").use { COMUtils.FAILED(it.number("LastHResult")) }

    /** The text is passed as a string that ends at the first zero. */
    private fun speak(text: String, flags: Int): Int =
        withText(text.replace('\u0000', ' ')) { api.call("Speak", it, VARIANT(flags)).intValue() }

    override fun close() = api.close()

    private companion object {
        const val ASYNC = 1
        const val PURGE = 2
        const val NOT_XML = 16
        const val SPEAKING = 2
    }
}

/** Asks a new object, because the one that speaks takes the voice it was given for the standard one. */
private fun installedVoices(): VoiceList = Automation("SAPI.SpVoice").use { api ->
    val standard = try {
        api.read("Voice").use { it.text("Id") }
    } catch (_: COMException) {
        null
    }
    windowsVoices(api.read("GetVoices").use { it.voices() } + newerVoices(), standard)
}

/** The voices that came with Windows 10 and later, which the Speech API can use but does not list. */
private fun newerVoices(): List<WindowsVoice> = try {
    Automation("SAPI.SpObjectTokenCategory").use { category ->
        withText("HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech_OneCore\\Voices") { category.call("SetId", it, VARIANT(false)) }
        category.read("EnumerateTokens").use { it.voices() }
    }
} catch (_: COMException) {
    emptyList()
}

private fun Automation.voices(): List<WindowsVoice> = (0 until number("Count")).mapNotNull { index ->
    try {
        read("Item", VARIANT(index)).use { token ->
            WindowsVoice(token.text("Id"), token.text("GetDescription"), withText("Language") { token.text("GetAttribute", it) })
        }
    } catch (_: COMException) {
        // Left behind by a voice that was removed, or without a language, which leaves nothing to choose it by.
        null
    }
}

/** An object that scripts can use, called by the names of its members. */
private class Automation : COMBindingBaseObject, AutoCloseable {
    constructor(program: String) : super(program, false)
    constructor(dispatch: IDispatch) : super(dispatch)

    fun call(name: String, vararg arguments: VARIANT): VARIANT {
        val result = VARIANT.ByReference()
        oleMethod(OleAuto.DISPATCH_METHOD, result, name, arguments)
        return result
    }

    fun read(name: String, vararg arguments: VARIANT) =
        Automation(call(name, *arguments).value as? Dispatch ?: throw COMException("$name gave nothing"))

    fun number(name: String): Int = call(name).intValue()

    fun text(name: String, vararg arguments: VARIANT): String {
        val result = call(name, *arguments)
        return try {
            result.stringValue().orEmpty()
        } finally {
            OleAuto.INSTANCE.VariantClear(result)
        }
    }

    fun put(name: String, value: Int) {
        oleMethod(OleAuto.DISPATCH_PROPERTYPUT, null, name, VARIANT(value))
    }

    /** Sets a property that holds an object. [oleMethod] leaves out the name of the argument, which this needs like any other property. */
    fun refer(name: String, value: Automation) {
        val id = DISPIDByReference()
        val none = REFIID(Guid.IID_NULL)
        COMUtils.checkRC(iDispatch.GetIDsOfNames(none, arrayOf(WString(name)), 1, LOCALE_USER_DEFAULT, id))
        val parameters = DISPPARAMS.ByReference().apply {
            setRgdispidNamedArgs(arrayOf(OaIdl.DISPID_PROPERTYPUT))
            setArgs(arrayOf(VARIANT(value.iDispatch as Dispatch)))
            write()
        }
        val problem = EXCEPINFO.ByReference()
        val argument = IntByReference()
        val flags = WORD(OleAuto.DISPATCH_PROPERTYPUTREF.toLong())
        val result = iDispatch.Invoke(id.value, none, LOCALE_SYSTEM_DEFAULT, flags, parameters, null, problem, argument)
        COMUtils.checkRC(result, problem, argument)
    }

    override fun close() = release()
}

private inline fun <T> withText(text: String, block: (VARIANT) -> T): T {
    val value = VARIANT(text)
    try {
        return block(value)
    } finally {
        OleAuto.INSTANCE.VariantClear(value)
    }
}

/**
 * Leaves out voices that an adapter gets from a service on the internet, and the second copy of a voice that is
 * there both for older programs, as "Microsoft David Desktop", and for newer ones, as "Microsoft David".
 */
internal fun windowsVoices(
    voices: List<WindowsVoice>,
    standard: String?,
    nameOfLanguage: (Int) -> String? = ::localeName,
): VoiceList {
    val (online, local) = voices.partition(::isOnline)
    val listed = local.groupBy { windowsVoiceName(it.description) to windowsLanguage(it.language, nameOfLanguage) }
        .map { (key, copies) ->
            Voice(copies.first().id, key.first, key.second, standard = copies.any { it.id.equals(standard, ignoreCase = true) })
        }
    return VoiceList(listed, onlineLeftOut = online.isNotEmpty())
}

private fun isOnline(voice: WindowsVoice): Boolean {
    val key = voice.id.substringAfterLast('\\')
    return key.startsWith("Edge-") || key.startsWith("Azure-") || Regex("\\bOnline\\b").containsMatchIn(voice.description)
}

/** "Microsoft David Desktop - English (United States)" is "Microsoft David". Voices of others keep their whole name. */
internal fun windowsVoiceName(description: String): String =
    Regex("""^(Microsoft .+?)(?: Desktop| Mobile)?(?: - .+)?$""").find(description)?.groupValues?.get(1) ?: description

/** The first of the numbers in [attribute] as a language tag. */
internal fun windowsLanguage(attribute: String, nameOf: (Int) -> String?): String {
    val name = attribute.substringBefore(';').trim().toIntOrNull(16)?.let(nameOf)
    // Some names go on with the way of sorting, such as "es-ES_tradnl".
    return Locale.forLanguageTag(name.orEmpty().substringBefore('_')).toLanguageTag()
}

/** From -10, a third of the usual speed, to 10, three times as fast. */
internal fun windowsRate(speed: Float): Int = (10 * ln(speed) / ln(3f)).roundToInt().coerceIn(-10, 10)

private interface Locales : StdCallLibrary {
    @Suppress("FunctionName")
    fun LCIDToLocaleName(locale: Int, name: CharArray, size: Int, flags: Int): Int
}

private val locales by lazy { Native.load("kernel32", Locales::class.java, W32APIOptions.DEFAULT_OPTIONS) }

private fun localeName(number: Int): String? {
    val name = CharArray(85)
    return if (locales.LCIDToLocaleName(number, name, name.size, 0) > 0) Native.toString(name) else null
}
