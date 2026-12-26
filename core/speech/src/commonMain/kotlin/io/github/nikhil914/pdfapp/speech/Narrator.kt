package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.domain.TextPosition
import io.github.nikhil914.pdfapp.domain.TextSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The document that is read out, one page at a time. */
interface SpokenDocument {
    val name: String
    val pageCount: Int

    /** The text of [page], real or recognised; null when the page cannot be read. */
    suspend fun page(page: Int): SpeechPage?
}

enum class NarrationStatus { Off, Preparing, Speaking, Paused }

sealed interface NarrationProblem {
    /** The device has no voice at all, or, when [onlineLeftOut], only ones that send the text away. */
    data class NoVoice(val onlineLeftOut: Boolean) : NarrationProblem

    /** The device has voices, but none for [language], a two-letter code. */
    data class NoVoiceFor(val language: String) : NarrationProblem

    /** From the chosen place on there are only pictures. */
    data object NoText : NarrationProblem

    /** A call or something else that matters more has the sound. */
    data object SoundTaken : NarrationProblem

    /** [message] is fit to show. */
    data class Failed(val message: String) : NarrationProblem
}

data class Narration(
    val status: NarrationStatus = NarrationStatus.Off,
    val document: SpokenDocument? = null,
    /** Only a selection is read, and nothing after it. */
    val isSelection: Boolean = false,
    /** What is spoken now, or next while paused. */
    val sentence: Sentence? = null,
    /** The word being spoken, as characters of [sentence], where the voice tells. */
    val word: IntRange? = null,
    /** Pages just before this one that were passed over because they have no text. */
    val skipped: IntRange? = null,
    /** The language of the text as a two-letter code, when it can be told. */
    val language: String? = null,
    val voice: Voice? = null,
    val problem: NarrationProblem? = null,
) {
    val isOn: Boolean get() = status != NarrationStatus.Off
    val isPlaying: Boolean get() = status == NarrationStatus.Speaking || status == NarrationStatus.Preparing
    val page: Int? get() = sentence?.start?.page
}

/** @param voices the chosen voice for each language, by its id */
@Serializable
data class SpeechSettings(val speed: Float = 1f, val voices: Map<String, String> = emptyMap())

/** Reads one document at a time aloud, sentence by sentence. [scope] must run on a single thread, that of the UI. */
class Narrator(val engine: SpeechEngine, private val storage: TextStorage, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(Narration())
    private val mutableSettings = MutableStateFlow(SpeechSettings())
    private val mutableVoices = MutableStateFlow<VoiceList?>(null)
    private var job: Job? = null
    private var track: Track? = null
    private var place = Place(0, 0)

    /** Reading goes on by itself once the sound comes back. */
    private var isInterrupted = false

    val state: StateFlow<Narration> = mutableState.asStateFlow()
    val settings: StateFlow<SpeechSettings> = mutableSettings.asStateFlow()

    /** Null until they were asked for the first time. */
    val voices: StateFlow<VoiceList?> = mutableVoices.asStateFlow()

    private val loaded = scope.launch {
        val stored = storage.read() ?: return@launch
        mutableSettings.value = runCatching { json.decodeFromString<SpeechSettings>(stored) }.getOrDefault(SpeechSettings())
    }

    /** Reads [document] from the top of [page] to its end. */
    fun start(document: SpokenDocument, page: Int) = begin(document, WholeTrack(document, page)) { Place(page, 0) }

    /** Reads on from the sentence at [position]. */
    fun startAt(document: SpokenDocument, position: TextPosition) {
        val whole = WholeTrack(document, position.page)
        begin(document, whole) { whole.placeOf(position) }
    }

    fun startSelection(document: SpokenDocument, selection: TextSelection) =
        begin(document, SelectionTrack(document, selection)) { Place(0, 0) }

    private fun begin(document: SpokenDocument, track: Track, from: suspend () -> Place) {
        this.track = track
        isInterrupted = false
        mutableState.value = Narration(NarrationStatus.Preparing, document, track is SelectionTrack)
        run {
            place = from()
            speak()
        }
    }

    fun play() {
        if (!state.value.isOn || state.value.isPlaying) return
        isInterrupted = false
        mutableState.update { it.copy(status = NarrationStatus.Preparing, problem = null) }
        run(::speak)
    }

    /** The sentence is begun again after a pause, since its first half is easily forgotten. */
    fun pause() {
        isInterrupted = false
        if (state.value.isPlaying) hush()
    }

    fun toggle() = if (state.value.isPlaying) pause() else play()

    fun next() = move(1)

    fun previous() = move(-1)

    fun stop() {
        if (!state.value.isOn) return
        isInterrupted = false
        track = null
        mutableState.value = Narration()
        run {
            engine.sound.release()
            engine.release()
        }
    }

    /** Stops, and waits until nothing is heard and [Narration.document] is no longer read. */
    suspend fun close() {
        stop()
        job?.join()
    }

    fun setSpeed(speed: Float) = change { it.copy(speed = speed.coerceIn(MIN_SPEED, MAX_SPEED)) }

    /** Uses [voice] from now on for texts in the language that is being read, whatever its own is. */
    fun setVoice(voice: Voice) {
        change { it.copy(voices = it.voices + (state.value.language.orEmpty() to voice.id)) }
    }

    fun refreshVoices() {
        scope.launch { mutableVoices.value = engine.voices() }
    }

    /** The voice that reads texts in [language]; null when the device has none. */
    fun voiceFor(language: String?): Voice? {
        val all = mutableVoices.value?.voices.orEmpty()
        val chosen = settings.value.voices[language.orEmpty()]
        all.find { it.id == chosen }?.let { return it }
        val standard = all.find { it.standard }
        if (language == null) return standard ?: all.firstOrNull()
        val fitting = all.filter { it.language.primary() == language }
        val region = standard?.language?.region()
        return fitting.find { it.standard } ?: fitting.find { it.language.region() == region } ?: fitting.firstOrNull()
    }

    /**
     * The pages of the open document have changed. [follow] tells the new number of a page, or null when it
     * is gone.
     */
    fun documentChanged(document: SpokenDocument, follow: (Int) -> Int?) {
        val current = state.value
        val whole = track as? WholeTrack
        if (current.document !== document) return
        val position = current.sentence?.start
        val page = follow(position?.page ?: place.page)
        if (whole == null || page == null) return stop()
        val changed = WholeTrack(document, page)
        track = changed
        val wasPlaying = current.isPlaying
        run {
            place = if (position == null) Place(page, 0) else changed.placeOf(TextPosition(page, position.index))
            if (wasPlaying) speak() else show()
        }
    }

    private fun change(change: (SpeechSettings) -> SpeechSettings) {
        val changed = change(settings.value)
        if (changed == settings.value) return
        mutableSettings.value = changed
        scope.launch {
            // A full disk must not stop the reading.
            try {
                storage.write(json.encodeToString(changed))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
        if (state.value.isPlaying) run(::speak)
    }

    private fun move(by: Int) {
        if (!state.value.isOn) return
        val wasPlaying = state.value.isPlaying
        isInterrupted = false
        run {
            val track = track ?: return@run
            val next = track.step(place, by)
            if (next != null) place = next
            if (wasPlaying) speak() else show()
        }
    }

    /** Stops the voice before anything else is begun. */
    private fun run(block: suspend () -> Unit) {
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            block()
        }
    }

    private fun hush(problem: NarrationProblem? = null) {
        mutableState.update { it.copy(status = NarrationStatus.Paused, word = null, problem = problem) }
        run { if (!isInterrupted) engine.sound.release() }
    }

    /** Ends in the middle of [run], so it must not wait for itself. */
    private fun giveUp(problem: NarrationProblem) {
        mutableState.update { it.copy(status = NarrationStatus.Paused, word = null, problem = problem) }
        engine.sound.release()
    }

    /** Moves the mark without speaking. */
    private suspend fun show() {
        val found = find() ?: return
        mutableState.update { it.copy(sentence = found.sentence, word = null, skipped = found.skipped) }
    }

    private suspend fun speak() {
        loaded.join()
        if (mutableVoices.value?.voices.isNullOrEmpty()) mutableVoices.value = engine.voices()
        val list = mutableVoices.value ?: return
        if (list.voices.isEmpty()) return giveUp(NarrationProblem.NoVoice(list.onlineLeftOut))
        if (!engine.sound.claim(::soundChanged)) return giveUp(NarrationProblem.SoundTaken)
        var isFirst = true
        while (true) {
            val found = find()
            if (found == null) {
                if (isFirst && state.value.sentence == null) return giveUp(NarrationProblem.NoText)
                return finish()
            }
            isFirst = false
            val language = found.language ?: state.value.language
            val voice = voiceFor(language)
            mutableState.update {
                it.copy(sentence = found.sentence, word = null, skipped = found.skipped, language = language, voice = voice, problem = null)
            }
            if (voice == null) return giveUp(NarrationProblem.NoVoiceFor(language.orEmpty()))
            mutableState.update { it.copy(status = NarrationStatus.Speaking) }
            try {
                engine.speak(found.sentence.text, voice, settings.value.speed).collect { at ->
                    mutableState.update { it.copy(word = found.sentence.wordAt(at) ?: it.word) }
                }
            } catch (failure: SpeechException) {
                return giveUp(NarrationProblem.Failed(failure.message.orEmpty()))
            }
            place = Place(place.page, place.index + 1)
        }
    }

    private fun finish() {
        track = null
        mutableState.value = Narration()
        engine.sound.release()
        engine.release()
    }

    private fun soundChanged(change: SoundChange) {
        when (change) {
            SoundChange.Interrupted -> if (state.value.isPlaying) {
                isInterrupted = true
                hush()
            }
            SoundChange.Returned -> if (isInterrupted) play()
            SoundChange.Lost -> pause()
        }
    }

    private class Found(val sentence: Sentence, val skipped: IntRange?, val language: String?)

    /** The sentence at [place], or the first one after it. Moves [place] there. */
    private suspend fun find(): Found? {
        val track = track ?: return null
        var page = place.page
        var index = place.index
        var emptyFrom: Int? = null
        while (page < track.pageCount) {
            val reading = track.reading(page)
            val sentence = reading.sentences.getOrNull(index)
            if (sentence != null) {
                place = Place(page, index)
                return Found(sentence, emptyFrom?.let { it until page }, track.language(page))
            }
            if (reading.hasText) emptyFrom = null else if (emptyFrom == null) emptyFrom = page
            page++
            index = 0
        }
        return null
    }

    companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 3f
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** A sentence, by its page and its number there. */
private data class Place(val page: Int, val index: Int)

private abstract class Track {
    abstract val pageCount: Int
    private val languages = HashMap<Int, String?>()

    abstract suspend fun reading(page: Int): PageReading

    suspend fun language(page: Int): String? {
        if (page in languages) return languages[page]
        val sample = StringBuilder()
        for (sentence in reading(page).sentences) {
            sample.append(sentence.text).append(' ')
            if (sample.length > ENOUGH) break
        }
        return languageOf(sample.toString()).also { languages[page] = it }
    }

    /** One sentence before or after [place]; null at either end. */
    suspend fun step(place: Place, by: Int): Place? {
        var page = place.page
        var index = place.index + by
        while (page in 0 until pageCount) {
            if (index in reading(page).sentences.indices) return Place(page, index)
            page += by
            if (page !in 0 until pageCount) return null
            index = if (by > 0) 0 else reading(page).sentences.lastIndex
        }
        return null
    }

    private companion object {
        const val ENOUGH = 1_500
    }
}

private class WholeTrack(private val document: SpokenDocument, private val startPage: Int) : Track() {
    private val pages = HashMap<Int, SpeechPage?>()
    private val readings = HashMap<Int, PageReading>()

    override val pageCount get() = document.pageCount

    override suspend fun reading(page: Int): PageReading {
        readings[page]?.let { return it }
        pages.keys.retainAll { it in page - KEPT..page + KEPT }
        readings.keys.retainAll { it in page - KEPT..page + KEPT }
        // A picture needs no neighbours, so long scans are passed over quickly.
        val nearby = if (load(page)?.text?.text.isNullOrBlank()) page..page else (page - REACH..page + REACH)
        val known = nearby.filter { it in 0 until pageCount }.mapNotNull { at -> load(at)?.let { at to it } }.toMap()
        val reading = withContext(Dispatchers.Default) { readPage(page, known, fromHere = page == startPage) }
        readings[page] = reading
        return reading
    }

    private suspend fun load(page: Int): SpeechPage? {
        if (page !in pages) pages[page] = document.page(page)
        return pages[page]
    }

    /** The sentence that holds [position], or the next one on its page. */
    suspend fun placeOf(position: TextPosition): Place {
        val sentences = reading(position.page).sentences
        val holding = sentences.indexOfFirst { sentence -> sentence.stretches()[position.page].orEmpty().any { position.index in it } }
        val index = if (holding >= 0) holding else sentences.indexOfFirst { it.start.page == position.page && it.start.index >= position.index }
        return Place(position.page, index.coerceAtLeast(0))
    }

    private companion object {
        const val REACH = 2
        const val KEPT = 4
    }
}

private class SelectionTrack(private val document: SpokenDocument, private val selection: TextSelection) : Track() {
    private var reading: PageReading? = null

    override val pageCount = 1

    override suspend fun reading(page: Int): PageReading = reading ?: run {
        val pages = selection.pages.mapNotNull { at -> document.page(at)?.let { at to it } }.toMap()
        val sentences = withContext(Dispatchers.Default) { readSelection(selection, pages) }
        PageReading(sentences, runsOn = false, hasText = sentences.isNotEmpty()).also { reading = it }
    }
}

/** "en" of "en-GB". */
fun String.primary(): String = when (val code = substringBefore('-').substringBefore('_').lowercase()) {
    // Two names for what is one language here.
    "nb" -> "no"
    "cmn" -> "zh"
    "iw" -> "he"
    "in" -> "id"
    else -> code
}

private fun String.region(): String = substringAfter('-', "")
