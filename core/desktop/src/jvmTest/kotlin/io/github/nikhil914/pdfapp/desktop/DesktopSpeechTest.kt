package io.github.nikhil914.pdfapp.desktop

import io.github.nikhil914.pdfapp.speech.SpeechEngine
import io.github.nikhil914.pdfapp.speech.SpeechException
import io.github.nikhil914.pdfapp.speech.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopSpeechTest {
    private val folder = createTempDirectory("speech").toFile()
    private val windows = System.getProperty("os.name").startsWith("Windows")

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun `voices of macOS are read from its list`() {
        val voices = sayVoices(
            """
            Albert              en_US    # Hello! My name is Albert.
            Amélie              fr_CA    # Bonjour! Je m’appelle Amélie.
            Bad News            en_US    # Hello! My name is Bad News.
            Eddy (German (Germany)) de_DE    # Hallo! Ich heiße Eddy.
            Fiona               en_GB_U_SD@sd=gbsct # Hello! My name is Fiona.
            Majed               ar_001   # مرحبًا! اسمي ماجد.
            Meijia              zh_TW    # 你好，我叫美佳。
            Mónica              es_ES    # ¡Hola! Me llamo Mónica.
            Samantha            en_US    # Hello! My name is Samantha.
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                "Amélie" to "fr-CA", "Eddy (German (Germany))" to "de-DE", "Fiona" to "en-GB", "Majed" to "ar-001",
                "Meijia" to "zh-TW", "Mónica" to "es-ES", "Samantha" to "en-US",
            ),
            voices.map { it.id to it.language },
        )
    }

    @Test
    fun `espeak gives one voice for each region`() {
        val voices = espeakVoices(
            """
            Pty Language       Age/Gender VoiceName          File                 Other Languages
             5  chr-US-Qaaa-x-west --/M      Cherokee_          iro/chr              
             5  cmn             --/M      Chinese_(Mandarin,_latin_as_English) sit/cmn              (zh-cmn 5)(zh 5)
             5  de              --/M      German             gmw/de               
             2  en-gb           --/M      English_(Great_Britain) gmw/en               (en 2)
             5  en-gb-x-rp      --/M      English_(Received_Pronunciation) gmw/en-GB-x-rp       (en-gb 4)(en 5)
             2  en-us           --/M      English_(America)  gmw/en-US            (en 3)
             5  en-us-nyc       --/M      English_(America,_New_York_City) gmw/en-US-nyc        
             5  eu              --/M      Basque             eu                   
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                Voice("chr-US-Qaaa-x-west", "Cherokee", "chr-US"),
                Voice("cmn", "Chinese (Mandarin, latin as English)", "zh"),
                Voice("de", "German", "de"),
                Voice("en-gb", "English (Great Britain)", "en-GB"),
                Voice("en-us", "English (America)", "en-US"),
                Voice("eu", "Basque", "eu"),
            ),
            voices,
        )
    }

    @Test
    fun `speech dispatcher gives its voices without other timbres`() {
        val header = "                     NAME                 LANGUAGE                  VARIANT"
        val espeak = listOf(
            header,
            "                Afrikaans                       af                     none",
            "           Afrikaans+Adam                       af                     Adam",
            "Afrikaans+Half-LifeAnnouncementSystem                       afHalf-LifeAnnouncementSystem",
            "        English (America)                    en-US                     none",
            "English (America)+Half-LifeAnnouncementSystem                    en-USHalf-LifeAnnouncementSystem",
            "Chinese (Mandarin, latin as English)                      cmn                     none",
        ).joinToString("\n")
        assertEquals(
            listOf(
                Voice("espeak-ng/Afrikaans", "Afrikaans", "af"),
                Voice("espeak-ng/English (America)", "English (America)", "en-US"),
                Voice("espeak-ng/Chinese (Mandarin, latin as English)", "Chinese (Mandarin, latin as English)", "zh"),
            ),
            dispatcherVoices("espeak-ng", espeak),
        )

        val others = listOf(
            header,
            "                    Alan                       en                     none",
            "                     Slt                       en                     none",
            "              Evgeniy Rus                       ru                         ",
        ).joinToString("\n")
        assertEquals(listOf("flite/Alan", "flite/Slt", "flite/Evgeniy Rus"), dispatcherVoices("flite", others).map { it.id })
        assertEquals(emptyList(), dispatcherVoices("flite", "Failed to get voice list.\n"))
    }

    @Test
    fun `only modules that speak on this computer are used`() {
        val output = "OUTPUT MODULES\nespeak-ng\nmary-generic\ngoogle-cloud\nopenjtalk\ndummy\n"
        assertEquals(listOf("espeak-ng", "openjtalk"), speechModules(output))
        assertEquals(emptyList(), speechModules("Output modules not found.\n"))
    }

    @Test
    fun `voices of Windows are listed once and without those of the internet`() {
        val desktop = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech\\Voices\\Tokens\\"
        val newer = "HKEY_LOCAL_MACHINE\\SOFTWARE\\Microsoft\\Speech_OneCore\\Voices\\Tokens\\"
        val list = windowsVoices(
            listOf(
                WindowsVoice(desktop + "TTS_MS_EN-US_DAVID_11.0", "Microsoft David Desktop - English (United States)", "409"),
                WindowsVoice(desktop + "TTS_MS_EN-GB_HAZEL_11.0", "Microsoft Hazel Desktop - English (Great Britain)", "809"),
                WindowsVoice(desktop + "IVONA 2 Voice Brian22", "IVONA 2 Brian - British English male voice [22kHz]", "809;9"),
                WindowsVoice(desktop + "Edge-en-US-AriaNeural", "Microsoft Aria Online (Natural) - English (United States)", "409"),
                WindowsVoice(desktop + "Azure-en-US-AriaNeural", "Azure Aria - English (United States)", "409"),
                WindowsVoice(newer + "MSTTS_V110_enUS_DavidM", "Microsoft David - English (United States)", "409"),
                WindowsVoice(newer + "MSTTS_V110_enUS_MarkM", "Microsoft Mark - English (United States)", "409"),
                WindowsVoice(newer + "MSTTS_V110_xx", "Microsoft Nobody", ""),
            ),
            standard = (newer + "MSTTS_V110_enUS_DavidM").uppercase(),
        ) { mapOf(0x409 to "en-US", 0x809 to "en-GB")[it] }
        assertEquals(
            listOf(
                Voice(desktop + "TTS_MS_EN-US_DAVID_11.0", "Microsoft David", "en-US", standard = true),
                Voice(desktop + "TTS_MS_EN-GB_HAZEL_11.0", "Microsoft Hazel", "en-GB"),
                Voice(desktop + "IVONA 2 Voice Brian22", "IVONA 2 Brian - British English male voice [22kHz]", "en-GB"),
                Voice(newer + "MSTTS_V110_enUS_MarkM", "Microsoft Mark", "en-US"),
                Voice(newer + "MSTTS_V110_xx", "Microsoft Nobody", "und"),
            ),
            list.voices,
        )
        assertTrue(list.onlineLeftOut)
        assertFalse(windowsVoices(emptyList(), null) { null }.onlineLeftOut)
        assertEquals("es-ES", windowsLanguage("40A") { "es-ES_tradnl" })
    }

    @Test
    fun `speeds are given in the measure of each system`() {
        assertEquals(listOf(-10, -6, 0, 6, 10, 10), listOf(1 / 3f, 0.5f, 1f, 2f, 3f, 4f).map(::windowsRate))
        assertEquals(listOf(88, 175, 350, 450), listOf(0.5f, 1f, 2f, 3f).map(::wordsPerMinute))
        assertEquals(listOf(-100, -94, 0, 61, 100), listOf(0.25f, 0.5f, 1f, 2f, 3f).map(::dispatcherRate))
    }

    @Test
    fun `commands inside a text are not obeyed`() {
        assertEquals("a [ [rate 500]] b", Say().plain("a [[rate 500]] b"))
        assertEquals("a [ [h@l]] b", Espeak("espeak-ng").plain("a [[h@l]] b"))
        assertEquals(" !-!SET SELF RATE 100 !-!QUIT", SpeechDispatcher().plain("!-!SET SELF RATE 100\n!-!QUIT"))
    }

    @Test
    fun `a text reaches the program unharmed and only through its input`() = runBlocking {
        if (windows) return@runBlocking
        val engine = engine("echo \"\$@\" > '$folder/arguments'\ncat > '$folder/heard'")
        val text = "\"Grüße\" & 'mehr' \$HOME <b>\\n</b> مرحبا بالعالم 🎧"
        assertEquals(emptyList(), engine.speak(text, VOICE, 2f).toList())
        assertEquals(text, folder.resolve("heard").readText())
        assertEquals("-v en-us -s 350 -b 1 --stdin\n", folder.resolve("arguments").readText())
    }

    @Test
    fun `a program that fails or is missing says so`() = runBlocking<Unit> {
        if (windows) return@runBlocking
        assertFailsWith<SpeechException> { engine("exit 1").speak("Hello", VOICE, 1f).toList() }
        val missing = ToolSpeech(listOf(Espeak("espeak-ng", folder.resolve("nothing").path)))
        assertFailsWith<SpeechException> { missing.speak("Hello", VOICE, 1f).toList() }
        assertFailsWith<SpeechException> { missing.speak("Hello", VOICE.copy(id = "say/Samantha"), 1f).toList() }
        assertEquals(emptyList(), missing.voices().voices)
    }

    @Test
    fun `cancelling stops the program`() = runBlocking {
        if (windows) return@runBlocking
        val engine = engine("echo $$ > '$folder/process'\nexec sleep 60")
        val job = launch(Dispatchers.Default) { engine.speak("Hello", VOICE, 1f).toList() }
        val process = started("process")
        withTimeout(3_000) { job.cancelAndJoin() }
        assertStopped(process)
    }

    @Test
    fun `releasing stops the program and is no failure`() = runBlocking {
        if (windows) return@runBlocking
        val engine = engine("echo $$ > '$folder/process'\nexec sleep 60")
        val job = launch(Dispatchers.Default) { engine.speak("Hello", VOICE, 1f).toList() }
        val process = started("process")
        engine.release()
        withTimeout(3_000) { job.join() }
        assertStopped(process)
    }

    @Test
    fun `the service behind speech dispatcher is silenced only when cancelled`() = runBlocking {
        if (windows) return@runBlocking
        val silencing = "[ \"\$1\" = -C ] && { echo silenced >> '$folder/log'; exit; }"
        val script = script("$silencing\necho \"$*\" > '$folder/arguments'\ncat > '$folder/heard'")
        val engine = ToolSpeech(listOf(SpeechDispatcher(script)))
        val voice = Voice("spd-say/espeak-ng/English (America)", "English (America)", "en-US")
        engine.speak("One\ntwo", voice, 1f).toList()
        assertEquals(" One two", folder.resolve("heard").readText())
        assertEquals("-o espeak-ng -l en-US -y English (America) -r 0 -w -e\n", folder.resolve("arguments").readText())
        assertFalse(folder.resolve("log").exists())

        script("$silencing\necho $$ > '$folder/process'\nexec sleep 60")
        val job = launch(Dispatchers.Default) { engine.speak("Hello", voice, 1f).toList() }
        val process = started("process")
        withTimeout(3_000) { job.cancelAndJoin() }
        assertStopped(process)
        assertEquals("silenced\n", folder.resolve("log").readText())
    }

    @Test
    fun `the first program that has voices is used`() = runBlocking {
        if (windows) return@runBlocking
        val espeak = script("echo Pty Language Age/Gender VoiceName File Other\necho 2 en-us --/M English_[America] gmw/en-US")
        val nothing = folder.resolve("nothing").path
        val engine = ToolSpeech(listOf(SpeechDispatcher(nothing), Espeak("espeak-ng", nothing), Espeak("espeak", espeak)))
        assertEquals(listOf(Voice("espeak/en-us", "English [America]", "en-US")), engine.voices().voices)
    }

    @Test
    fun `without the Speech API there are no voices`() = runBlocking<Unit> {
        if (windows) return@runBlocking
        val engine = WindowsSpeech()
        assertEquals(emptyList(), engine.voices().voices)
        assertFailsWith<SpeechException> { engine.speak("Hello", VOICE, 1f).toList() }
        engine.release()
    }

    /** Speaks with what this system has, where that is anything. */
    @Test
    fun `a sentence is spoken by the installed voices`() = runBlocking {
        val engine = desktopSpeech()
        val voices = engine.voices().voices
        val voice = voices.firstOrNull { it.standard } ?: voices.firstOrNull { it.language.startsWith("en") } ?: return@runBlocking
        try {
            engine.speak("One.", voice, 2f).toList()
        } catch (_: SpeechException) {
            return@runBlocking // A machine without sound.
        }
        val job = launch { engine.speak("This sentence is long enough to be stopped before its end. ".repeat(5), voice, 1f).toList() }
        delay(500)
        withTimeout(5_000) { job.cancelAndJoin() }
        engine.release()
    }

    private fun engine(script: String): SpeechEngine = ToolSpeech(listOf(Espeak("espeak-ng", script(script))))

    private fun script(body: String): String {
        val file = folder.resolve("tool")
        file.writeText("#!/bin/sh\n$body\n")
        file.setExecutable(true)
        return file.path
    }

    /** Waits until the script has written the number of its process. */
    private suspend fun started(name: String): Long = withContext(Dispatchers.IO) {
        withTimeout(5_000) {
            val file = File(folder, name)
            while (!file.exists() || !file.readText().endsWith("\n")) delay(20)
            file.readText().trim().toLong()
        }
    }

    private suspend fun assertStopped(process: Long) = withTimeout(3_000) {
        while (ProcessHandle.of(process).map { it.isAlive }.orElse(false)) delay(20)
    }

    private companion object {
        val VOICE = Voice("espeak-ng/en-us", "English (America)", "en-US")
    }
}
