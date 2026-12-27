package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import io.github.nikhil914.pdfapp.speech.VoiceList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** The voices of this system that speak without the internet. */
fun desktopSpeech(): SpeechEngine {
    val system = System.getProperty("os.name").lowercase()
    return when {
        system.startsWith("windows") -> WindowsSpeech()
        system.startsWith("mac") -> ToolSpeech(listOf(Say()), openVoiceSettings = ::openMacVoiceSettings)
        else -> ToolSpeech(listOf(SpeechDispatcher(), Espeak("espeak-ng"), Espeak("espeak")))
    }
}

/** A program that speaks what it reads from its input. Other programs can see its arguments, so the text is never among them. */
internal interface SpeechTool {
    val name: String

    /** Without any where the program is not installed or does not work. */
    suspend fun voices(): List<Voice>

    fun command(voice: Voice, speed: Float): List<String>

    /** [text] without what the program would take for an instruction. */
    fun plain(text: String): String = text

    /** Needed where the sound goes on after the program has been stopped. */
    val silence: List<String>? get() = null

    val environment: Map<String, String> get() = emptyMap()
}

/** Uses the first of [tools] that has voices. None of them tells which word it is at. */
internal class ToolSpeech(
    private val tools: List<SpeechTool>,
    override val openVoiceSettings: (() -> Unit)? = null,
) : SpeechEngine {
    private class Speaking(val process: Process, val tool: SpeechTool)

    private val current = AtomicReference<Speaking?>()

    override suspend fun voices(): VoiceList {
        for (tool in tools) {
            val voices = tool.voices()
            if (voices.isNotEmpty()) return VoiceList(voices.map { it.copy(id = "${tool.name}/${it.id}") })
        }
        return VoiceList(emptyList())
    }

    override fun speak(text: String, voice: Voice, speed: Float): Flow<Int> = flow {
        val tool = tools.firstOrNull { voice.id.startsWith("${it.name}/") }
            ?: throw SpeechException("This voice is not on this computer. Choose another one.")
        val command = tool.command(voice.copy(id = voice.id.removePrefix("${tool.name}/")), speed)
        runInterruptible(Dispatchers.IO) { run(tool, command, tool.plain(text), voice.name) }
    }

    private fun run(tool: SpeechTool, command: List<String>, text: String, voice: String) {
        val process = try {
            ProcessBuilder(command).apply { environment() += tool.environment }
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (failure: IOException) {
            throw SpeechException("The program that speaks could not be started. Check that ${tool.name} is still installed.", failure)
        }
        val speaking = Speaking(process, tool)
        current.set(speaking)
        var ended = false
        try {
            try {
                process.outputStream.use { it.write(text.encodeToByteArray()) }
            } catch (_: IOException) {
                // It ended without reading, which its code tells.
            }
            val code = process.waitFor()
            ended = true
            if (!current.compareAndSet(speaking, null)) throw CancellationException("The voice was released")
            if (code != 0) throw SpeechException("\"$voice\" could not speak. Choose another voice, or check the sound of this computer.")
        } finally {
            if (!ended) {
                current.compareAndSet(speaking, null)
                // Waited for, so that it does not silence what is spoken next.
                speaking.silence()?.let { if (!it.waitFor(2, TimeUnit.SECONDS)) it.destroyForcibly() }
            }
        }
    }

    override fun release() {
        current.getAndSet(null)?.silence()
    }

    private fun Speaking.silence(): Process? {
        process.destroyForcibly()
        return try {
            tool.silence?.let {
                ProcessBuilder(it)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            }
        } catch (_: IOException) {
            null
        }
    }
}

/** The voices of macOS, without those of Siri, which it keeps to itself. */
internal class Say(private val program: String = "/usr/bin/say") : SpeechTool {
    override val name = "say"

    /** An app started from the Finder has no language in its environment, and `say` then reads and writes another encoding. */
    override val environment = mapOf("LC_ALL" to "en_US.UTF-8")

    override suspend fun voices() = sayVoices(output(program, "-v", "?"))

    override fun command(voice: Voice, speed: Float) =
        listOf(program, "-v", voice.id, "-r", wordsPerMinute(speed).toString(), "-f", "-")

    /** Commands to the voice stand in double brackets. */
    override fun plain(text: String) = text.replace("[[", "[ [")
}

/**
 * What the screen reader of most Linux desktops uses. It asks a service to speak, which goes on when the
 * program is stopped, and can only be told to drop everything it has to say.
 */
internal class SpeechDispatcher(private val program: String = "spd-say") : SpeechTool {
    override val name = "spd-say"

    override val silence = listOf(program, "-C")

    override suspend fun voices() = speechModules(output(program, "-O")).flatMap { module ->
        dispatcherVoices(module, output(program, "-o", module, "-L"))
    }

    override fun command(voice: Voice, speed: Float): List<String> {
        val (module, id) = voice.id.split('/', limit = 2)
        return listOf(program, "-o", module, "-l", voice.language, "-y", id, "-r", dispatcherRate(speed).toString(), "-w", "-e")
    }

    /** Each line is spoken by itself, and those that begin with "!-!" are commands. */
    override fun plain(text: String) = " " + text.replace(Regex("\\s+"), " ")
}

/** @param name espeak-ng, or the older espeak, which takes the same arguments */
internal class Espeak(override val name: String, private val program: String = name) : SpeechTool {
    override suspend fun voices() = espeakVoices(output(program, "--voices"))

    override fun command(voice: Voice, speed: Float) =
        listOf(program, "-v", voice.id, "-s", wordsPerMinute(speed).toString(), "-b", "1", "--stdin")

    /** Double brackets hold phonemes. */
    override fun plain(text: String) = text.replace("[[", "[ [")
}

/** Lines such as `Eddy (German (Germany)) de_DE    # Hallo! Ich heiße Eddy.` */
internal fun sayVoices(output: String): List<Voice> = output.lineSequence()
    .mapNotNull { Regex("""^(.+?)\s+([a-z]{2,3}(?:[_-]\S+)?)\s+#""").find(it)?.destructured }
    .filter { (name) -> name !in SOUND_EFFECTS }
    .map { (name, language) -> Voice(name, name, languageTag(language)) }
    .toList()

/** Voices that sing, laugh or ring, which come before the useful ones in the alphabet. */
private val SOUND_EFFECTS = setOf(
    "Albert", "Bad News", "Bahh", "Bells", "Boing", "Bubbles", "Cellos", "Deranged", "Good News", "Hysterical",
    "Jester", "Organ", "Pipe Organ", "Superstar", "Trinoids", "Whisper", "Wobble", "Zarvox",
)

/** A table with the columns priority, language, age and gender, name, file and other languages. */
internal fun espeakVoices(output: String): List<Voice> = output.lineSequence().drop(1)
    .map { it.trim().split(Regex("\\s+")) }
    .filter { it.size >= 5 }
    .map { Voice(it[1], it[3].replace('_', ' ').trim(), languageTag(it[1])) }
    .onePerRegion()

/**
 * Only modules known to speak on this computer. Others may use a service on the internet, and all whose name
 * ends in "generic" run a shell command with the text in it.
 */
internal fun speechModules(output: String): List<String> = output.lines().filter { it in LOCAL_MODULES }

private val LOCAL_MODULES = setOf(
    "baratinoo", "cicero", "espeak", "espeak-mbrola", "espeak-ng", "espeak-ng-mbrola", "flite", "ibmtts", "kali",
    "openjtalk", "pico", "rhvoice", "voxin",
)

/** Three columns, 25 characters wide or as wide as they need. A name with a plus is a voice with another timbre. */
internal fun dispatcherVoices(module: String, output: String): List<Voice> {
    val voices = output.lineSequence()
        .dropWhile { !it.trim().startsWith("NAME") }.drop(1)
        .filter { '+' !in it }
        .mapNotNull { Regex("""^\s*(\S.*?)\s+(\S+)(?:\s+\S+|\s{25})$""").find(it)?.destructured }
        .map { (name, language) -> Voice("$module/$name", name, languageTag(language)) }
    return if (module.startsWith("espeak")) voices.onePerRegion() else voices.toList()
}

/** Espeak has more than a hundred voices, many of them for the accent of one city. */
private fun Sequence<Voice>.onePerRegion(): List<Voice> =
    distinctBy { Locale.forLanguageTag(it.language).run { listOf(language, script, country) } }.toList()

/** [raw] as systems write it, such as "en_US", "en_GB_U_SD@sd=gbsct" or "en-GB-X-RP". */
internal fun languageTag(raw: String): String {
    val tag = Locale.forLanguageTag(raw.substringBefore('@').substringBefore("_U_").replace('_', '-')).toLanguageTag()
    // Documents and settings speak of Chinese, not of Mandarin.
    return if (tag == "cmn" || tag.startsWith("cmn-")) "zh" + tag.removePrefix("cmn") else tag
}

internal fun wordsPerMinute(speed: Float): Int = (175 * speed).roundToInt().coerceIn(80, 450)

/** From -100 to 100, which espeak takes for 80 to 449 words a minute, with 170 in the middle. */
internal fun dispatcherRate(speed: Float): Int {
    val change = 170 * (speed - 1)
    return (100 * change / if (change < 0) 170 - 80 else 449 - 170).roundToInt().coerceIn(-100, 100)
}

/** What a program prints; nothing when it is missing or fails. */
private suspend fun SpeechTool.output(vararg command: String): String = runInterruptible(Dispatchers.IO) {
    val process = try {
        ProcessBuilder(*command).apply { environment() += environment }.redirectError(ProcessBuilder.Redirect.DISCARD).start()
    } catch (_: IOException) {
        return@runInterruptible ""
    }
    try {
        process.outputStream.close()
        var output = ""
        val reader = thread(isDaemon = true) { output = runCatching { process.inputStream.readBytes().decodeToString() }.getOrDefault("") }
        if (!process.waitFor(20, TimeUnit.SECONDS)) return@runInterruptible ""
        // A service that it started may hold on to its output.
        reader.join(1000)
        if (process.exitValue() == 0) output else ""
    } finally {
        process.destroyForcibly()
    }
}

private fun openMacVoiceSettings() {
    try {
        ProcessBuilder("/usr/bin/open", "x-apple.systempreferences:com.apple.preference.universalaccess?SpokenContent").start()
    } catch (_: IOException) {
        // The settings can still be opened by hand.
    }
}
