package io.github.nikhil914.pdfapp.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SentencesTest {
    /** Sentences are parted by "|", with the spaces around it left out. */
    private fun assertParted(marked: String) {
        val expected = marked.split('|').map { it.trim() }
        val text = expected.joinToString(" ")
        assertEquals(expected, sentencesIn(text).map(text::substring))
    }

    @Test
    fun endsAtMarks() {
        assertParted("It rains.|Does it?|Yes!|Well…|Then stay in.")
        assertParted("“It rains.”|(So they say.)|He wrote “no!”|And left.")
        assertParted("Wait... what?|No...|Come in?!|Good")
    }

    @Test
    fun goesOnBeforeASmallLetter() {
        assertParted("“Stop!” he said.|The town (pop. 300) sleeps.|It was, um... nothing.")
    }

    @Test
    fun abbreviationsDoNotEndASentence() {
        assertParted("Mr. Smith met Dr. Jones and Mrs. Hill, i.e. Ann, on St. Mary's Road.|They spoke.")
        assertParted("See Fig. 3 and pp. 12, cf. No. 7 vs. Eq. 2.|It is clear.")
        assertParted("Smith et al. Nature, Jan. 5.|Apples, pears, etc. are sold.")
        assertParted("Das gilt z.B. Montag bzw. Dienstag.|Am 3. Oktober ist frei.")
        assertParted("Voir p. ex. M. Dupont et Mme. Leroy.|El Sr. Ruiz y la Sra. Paz.")
    }

    @Test
    fun someAbbreviationsEndOne() {
        assertParted("She works at Acme Inc.|The company is old.")
        assertParted("They sell apples, pears, etc.|It opens at 9 a.m.|He goes at once.")
        assertParted("Is it far?|No.|That is good.")
    }

    @Test
    fun initialsNumbersAndNamesStayWhole() {
        assertParted("J. K. Rowling and J.R.R. Tolkien wrote 3.5 pages in version 2.0.1 of it.|Visit example.com now.")
        assertParted("1. Introduction to J. A. Smith")
        assertParted("It ended in 1990.|Then came 1991.")
    }

    @Test
    fun aNoteNumberBelongsToTheSentenceBeforeIt() {
        assertParted("This was the end.12|Next came the rest.[3]|Then nothing.")
    }

    @Test
    fun marksOfOtherScripts() {
        val unspaced = "今日は雨です。明日は？晴れ！"
        assertEquals(listOf("今日は雨です。", "明日は？", "晴れ！"), sentencesIn(unspaced).map(unspaced::substring))
        assertParted("यह पहला वाक्य है।|यह दूसरा है।")
        assertParted("هل هذا صحيح؟|نعم.")
        assertParted("یہ پہلا جملہ ہے۔|یہ دوسرا ہے۔")
        assertParted("« C’est fini ! »|Il partit.")
    }

    @Test
    fun longSentencesAreCutAtAPause() {
        val clause = "the water came over the fields and stayed for many days"
        val text = List(12) { clause }.joinToString(", ") + "."
        val parts = partsOf(text).map(text::substring)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length in 60..350 })
        assertTrue(parts.dropLast(1).all { it.endsWith(",") })
        assertEquals(text, parts.joinToString(" "))
    }

    @Test
    fun aSemicolonGoesBeforeAComma() {
        val half = List(3) { "the water came over the fields and stayed for days" }.joinToString(", ")
        val text = "$half; $half, $half."
        assertEquals("$half;", text.substring(partsOf(text).first()))
    }

    @Test
    fun textWithoutPausesIsCutAtASpaceOrAnywhere() {
        val words = List(120) { "water" }.joinToString(" ")
        assertEquals(words, partsOf(words).joinToString(" ") { words.substring(it) })
        val solid = "水".repeat(800)
        val parts = partsOf(solid)
        assertTrue(parts.all { it.last - it.first < 350 })
        assertEquals(solid, parts.joinToString("") { solid.substring(it) })
        val pairs = "x" + "😀".repeat(400) + "x"
        assertTrue(partsOf(pairs + "y".repeat(400)).none { pairs.getOrNull(it.first)?.isLowSurrogate() == true })
    }

    @Test
    fun nothingToSpeakGivesNothing() {
        assertTrue(sentencesIn("").isEmpty())
        assertTrue(sentencesIn(" ... * ").isEmpty())
    }
}
