package io.github.nikhil914.pdfapp.speech

import io.github.nikhil914.pdfapp.domain.TextPosition

/** Text put together for speaking, with the place of each character; null for one that was put in. */
internal class Passage(val text: String, val places: List<TextPosition?>) {
    /** Joins what goes on in [next], which may be the second half of a hyphenated word. */
    operator fun plus(next: Passage): Passage = PassageBuilder().apply { add(this@Passage); add(next) }.build()

    fun slice(range: IntRange) = Passage(text.substring(range), places.subList(range.first, range.last + 1))

    fun sentences(): List<Passage> = sentencesIn(text).map(::slice)

    fun toSentences(): List<Sentence> =
        partsOf(text.trimEnd(SOFT_HYPHEN)).map { range -> Sentence(text.substring(range), places.slice(range)) }
}

internal class PassageBuilder {
    private val text = StringBuilder()
    private val places = ArrayList<TextPosition?>()

    fun build() = Passage(text.toString(), places)

    fun add(char: Char, place: TextPosition?) {
        text.append(char)
        places += place
    }

    /** Adds the next line or the next part of one. */
    fun add(next: Passage) {
        if (next.text.isEmpty()) return
        if (text.isNotEmpty()) join(next.text)
        text.append(next.text)
        places += next.places
    }

    private fun join(next: String) {
        val last = text.last()
        val before = text.getOrNull(text.length - 2) ?: ' '
        val first = next.first()
        when {
            last == SOFT_HYPHEN -> if (first.isLetter()) dropLast() else endHyphen()
            last !in HYPHENS || before.isWhitespace() -> if (!joinsWithoutSpace(last, before, first)) add(' ', null)
            // "Haupt- und Nebensatz"
            next.firstWord() in LINKING_WORDS -> add(' ', null)
            first.isLowerCase() && before.isLetter() && !isCompound(next) -> dropLast()
            !first.isLetterOrDigit() -> add(' ', null)
        }
    }

    private fun joinsWithoutSpace(last: Char, before: Char, first: Char) =
        last in TIGHT_MARKS && !before.isWhitespace() || last.isUnspaced() && first.isUnspaced()

    private fun endHyphen() {
        dropLast()
        add(' ', null)
    }

    private fun dropLast() {
        text.setLength(text.length - 1)
        places.removeAt(places.lastIndex)
    }

    /** "state-of-the-art" and "e-mail" keep the hyphen at which the line happened to end. */
    private fun isCompound(next: String): Boolean {
        var start = text.length - 1
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        return text.length - 1 - start == 1 || '-' in text.substring(start, text.length - 1) || '-' in next.firstWord()
    }

    private fun String.firstWord() = takeWhile { !it.isWhitespace() }
}

/** The sentences of a paragraph without the spaces between them. */
internal fun sentencesIn(text: String): List<IntRange> {
    val sentences = ArrayList<IntRange>()
    var start = 0
    var index = 0
    while (index < text.length) {
        val end = if (text[index] in END_MARKS) endAt(text, index) else null
        if (end == null) {
            if (text[index++] in END_MARKS) while (index < text.length && text[index] in END_MARKS) index++
        } else {
            trimmed(text, start, end)?.let(sentences::add)
            start = end
            index = end
        }
    }
    trimmed(text, start, text.length)?.let(sentences::add)
    return sentences
}

/** The sentences with long ones cut where a speaker would pause. */
internal fun partsOf(text: String): List<IntRange> = sentencesIn(text).flatMap { sentence ->
    val parts = ArrayList<IntRange>()
    var start = sentence.first
    while (sentence.last + 1 - start > LONGEST) {
        val cut = pauseIn(text, start + SHORTEST, minOf(start + LONGEST, sentence.last + 1 - SHORTEST))
        trimmed(text, start, cut)?.let(parts::add)
        start = cut
    }
    trimmed(text, start, sentence.last + 1)?.let(parts::add)
    parts
}

/** Null when nothing in it can be spoken. */
private fun trimmed(text: String, start: Int, end: Int): IntRange? {
    var first = start
    var last = end - 1
    while (first <= last && text[first].isWhitespace()) first++
    while (last >= first && text[last].isWhitespace()) last--
    return (first..last).takeIf { range -> range.any { text[it].isLetterOrDigit() } }
}

/** The best place between [from] and [until] to go on after. */
private fun pauseIn(text: String, from: Int, until: Int): Int {
    for (marks in PAUSES) {
        for (index in until - 1 downTo from) {
            if (text[index] in marks && (text[index].isUnspaced() || text[index + 1].isWhitespace())) return index + 1
        }
    }
    for (index in until downTo from) if (text[index].isWhitespace()) return index
    return if (text[until].isLowSurrogate()) until - 1 else until
}

/** The end of the sentence, behind the quotes and brackets that belong to it; null when it goes on after [mark]. */
private fun endAt(text: String, mark: Int): Int? {
    var end = mark + 1
    while (end < text.length && (text[end] in END_MARKS || text[end] in CLOSERS)) end++
    val isFirm = (mark until end).any { text[it] in FIRM_MARKS }
    if (text.startsWith(" »", end) && text.getOrNull(end + 2)?.isLetterOrDigit() != true) end += 2
    if (isFirm || end == text.length) return end
    end = behindReference(text, mark, end)
    if (end < text.length && !text[end].isWhitespace()) return null
    var next = end
    while (next < text.length && !text[next].isLetterOrDigit()) next++
    if (next == text.length) return end
    if (text[next].isLowerCase()) return null
    val isFullStop = text[mark] == '.' && text.getOrNull(mark - 1) != '.' && text.getOrNull(mark + 1) != '.'
    return if (isFullStop && isAbbreviation(text, mark, next)) null else end
}

/** Skips the number of a note, as in "the end.12 Next" or "the end.[3] Next". */
private fun behindReference(text: String, mark: Int, end: Int): Int {
    if (wordBefore(text, mark).count { it.isLetter() } < MIN_NOTED_WORD) return end
    var after = end
    while (after < text.length && after - end < LONGEST_REFERENCE && (text[after].isDigit() || text[after] in REFERENCE_MARKS)) after++
    return if (after == text.length || text[after].isWhitespace()) after else end
}

private fun isAbbreviation(text: String, stop: Int, next: Int): Boolean {
    val word = wordBefore(text, stop)
    val following = wordFrom(text, next)
    val isBeforeNumber = text[next].isDigit()
    val isBeforeInitial = following.length == 1 && text.getOrNull(next + 1) == '.'
    val opens = following.lowercase() in FIRST_WORDS && !isBeforeInitial
    val key = word.lowercase()
    return when {
        word.isEmpty() -> false
        // The number of a heading or a list item belongs to its text, and so does the day to a date.
        word.all { it.isDigit() || it == '.' } ->
            word.length == stop && stop <= LONGEST_NUMBER || word.length <= 2 && following in MONTHS
        word.length == 1 && word[0].isLowerCase() -> isBeforeNumber || following.length == 1 || stop == 1
        word.length == 1 && word[0].isLetter() -> !opens
        key in OPEN_ABBREVIATIONS -> true
        key in NUMBER_ABBREVIATIONS -> isBeforeNumber || following.length == 1
        key in ABBREVIATIONS || word.split('.').all { it.length == 1 } -> !opens
        else -> false
    }
}

private fun wordBefore(text: String, end: Int): String {
    var start = end
    while (start > 0 && end - start < LONGEST_WORD && !text[start - 1].isWhitespace() && text[start - 1] !in OPENERS) start--
    return text.substring(start, end)
}

private fun wordFrom(text: String, start: Int): String {
    var end = start
    while (end < text.length && end - start < LONGEST_WORD && text[end].isLetter()) end++
    return text.substring(start, end)
}

internal fun String.endsSentence(): Boolean {
    val last = indexOfLast { !it.isWhitespace() && it !in CLOSERS }
    if (last < 0 || this[last] !in END_MARKS) return false
    val word = if (this[last] == '.') wordBefore(this, last).lowercase() else ""
    return word !in OPEN_ABBREVIATIONS && word !in NUMBER_ABBREVIATIONS
}

private fun words(list: String): Set<String> = list.split(' ').toHashSet()

internal const val SOFT_HYPHEN = '\u00AD'
internal const val HYPHENS = "-\u2010"
private const val TIGHT_MARKS = "/–—"

/** Marks that end a sentence with or without a space after them. */
private const val FIRM_MARKS = "。！？｡।॥۔؟።។။"
private const val END_MARKS = ".!?…\u037E։$FIRM_MARKS"
private const val CLOSERS = "\"'”’“‘»«)]}›‹」』】）》"
private const val OPENERS = "\"'“‘„«»([{‹›"
private const val REFERENCE_MARKS = "[],–-"
private val PAUSES = listOf(";:；：؛", ",，、،")

/** What engines take without trouble and a listener can skip without losing the thread. */
private const val LONGEST = 350
private const val SHORTEST = 80

private const val LONGEST_WORD = 24
private const val LONGEST_REFERENCE = 12
private const val LONGEST_NUMBER = 10

/** A number behind a shorter one is more likely a power, as in "km2". */
internal const val MIN_NOTED_WORD = 3

private val LINKING_WORDS = words("and or und oder bzw. et ou y o e of en i och og")

/** Never at the end of a sentence. */
private val OPEN_ABBREVIATIONS = words(
    "mr mrs ms messrs dr dres prof rev hon gen col sgt capt lt gov sen rep vs viz cf e.g i.e eg ie approx resp incl excl eq eqs figs " +
        "ca ex bzw vgl ggf evtl inkl exkl zzgl hr z.b d.h u.a s.o sog geb mme mlle mgr p.ex sr sra srta dra ud uds p.ej sig",
)

/** Words of their own unless a number follows. */
private val NUMBER_ABBREVIATIONS = words(
    "no nos nr num fig figs sec sect ch chap vol art abs abb tab p pp pg ed op cap pop pág págs núm mar may sat sun",
)

/** These may end a sentence as well. */
private val ABBREVIATIONS = words(
    "etc al inc ltd co corp jr sr st ave blvd dept est jan feb apr jun jul aug sep sept oct nov dec usw ph.d a.m p.m u.s " +
        "gmbh cie av janv févr juil déc ene abr ago dic",
)

/** Common first words of a sentence, which tell "Acme Inc. The" from "Acme Inc. Holdings". */
private val FIRST_WORDS = words(
    "the a an in it its he she we they this that these those there " +
        "but and if when while however his her their our my you as at for on after " +
        "der die das ein eine er sie es wir im dies diese " +
        "le les un une il elle ils elles nous vous ce cette ces mais el los las una se pero esta este",
)

private val MONTHS = words("Januar Februar März April Mai Juni Juli August September Oktober November Dezember")
