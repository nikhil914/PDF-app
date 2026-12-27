package io.github.nikhil914.pdfapp.speech

/** The language of [text] as a two-letter code such as "en", or null when it cannot be told. */
fun languageOf(text: String): String? {
    val sample = text.take(SAMPLE)
    val letters = sample.filter { it.isLetter() && it !in SHARED_LETTERS }
    if (letters.length < MIN_LETTERS) return null
    val script = Script.entries.maxBy { script -> letters.count { it in script } }
    if (letters.count { it in script } < letters.length * MIN_SHARE) return null
    return when (script) {
        Script.Latin -> latinLanguage(sample)
        Script.Cyrillic -> byLetters(letters, CYRILLIC, orElse = null)
        Script.Arabic -> byLetters(letters, ARABIC, orElse = "ar")
        Script.EastAsian -> when {
            letters.count { it in '\uAC00'..'\uD7A3' } * 2 > letters.length -> "ko"
            letters.count { it in '\u3040'..'\u30FF' } * KANA_SHARE > letters.length -> "ja"
            else -> "zh"
        }
        else -> script.language
    }
}

private enum class Script(val language: String?, private vararg val letters: CharRange) {
    Latin(null, 'A'..'\u024F', '\u1E00'..'\u1EFF'),
    Greek("el", '\u0370'..'\u03FF', '\u1F00'..'\u1FFF'),
    Cyrillic(null, '\u0400'..'\u052F'),
    Armenian("hy", '\u0530'..'\u058F'),
    Hebrew("he", '\u0590'..'\u05FF', '\uFB1D'..'\uFB4F'),
    Arabic(null, '\u0600'..'\u077F', '\u08A0'..'\u08FF', '\uFB50'..'\uFDFF', '\uFE70'..'\uFEFC'),

    // Marathi and Nepali share it, but few devices have a voice for them, and Hindi voices read their letters.
    Devanagari("hi", '\u0900'..'\u097F'),
    Bengali("bn", '\u0980'..'\u09FF'),
    Gurmukhi("pa", '\u0A00'..'\u0A7F'),
    Gujarati("gu", '\u0A80'..'\u0AFF'),
    Tamil("ta", '\u0B80'..'\u0BFF'),
    Telugu("te", '\u0C00'..'\u0C7F'),
    Kannada("kn", '\u0C80'..'\u0CFF'),
    Malayalam("ml", '\u0D00'..'\u0D7F'),
    Sinhala("si", '\u0D80'..'\u0DFF'),
    Thai("th", '\u0E00'..'\u0E7F'),
    Georgian("ka", '\u10A0'..'\u10FF'),
    Khmer("km", '\u1780'..'\u17FF'),
    EastAsian(null, '\u3040'..'\u30FF', '\u3400'..'\u9FFF', '\uAC00'..'\uD7A3', '\uF900'..'\uFAFF'),
    ;

    operator fun contains(letter: Char) = letters.any { letter in it }
}

/** The first language with a letter of its own that turns up more than by accident, such as in a name. */
private fun byLetters(letters: String, languages: List<Pair<String, String>>, orElse: String?): String? =
    languages.firstOrNull { (_, own) -> letters.count { it in own } * OWN_LETTER_SHARE > letters.length }?.first ?: orElse

private fun latinLanguage(text: String): String? {
    val scores = HashMap<String, Int>()
    var words = 0
    var start = -1
    for (index in 0..text.length) {
        if (index < text.length && text[index].isLetter()) {
            if (start < 0) start = index
        } else if (start >= 0) {
            val word = text.substring(start, index).lowercase()
            words++
            for (language in LANGUAGES_OF[word].orEmpty()) scores[language] = (scores[language] ?: 0) + 2
            for ((language, own) in LATIN_LETTERS) {
                if (word.any { it in own }) scores[language] = (scores[language] ?: 0) + 1
            }
            start = -1
        }
    }
    val ranked = scores.entries.sortedByDescending { it.value }
    val best = ranked.firstOrNull() ?: return null
    val second = ranked.getOrNull(1)?.value ?: 0
    // Related languages share many short words, so the best has to be ahead of the next.
    val isClear = best.value >= MIN_SCORE && best.value >= words * MIN_WORD_SCORE && best.value >= second * MIN_LEAD
    return if (isClear) best.key else null
}

private const val SAMPLE = 4000
private const val MIN_LETTERS = 6
private const val MIN_SHARE = 0.6f
private const val KANA_SHARE = 10
private const val OWN_LETTER_SHARE = 200

/** Two for a frequent word, one for a letter the language is known by. */
private const val MIN_SCORE = 5
private const val MIN_WORD_SCORE = 0.3f
private const val MIN_LEAD = 1.2f

private const val SHARED_LETTERS = "ªºµ"

/** By letters the languages listed later do not have. */
private val CYRILLIC = listOf("be" to "ўЎ", "uk" to "іїєґІЇЄҐ", "sr" to "јљњћђџЈЉЊЋЂЏ", "ru" to "ыэёЫЭЁ", "bg" to "ъЪ")
private val ARABIC = listOf("ur" to "ٹڈڑںےہھ", "fa" to "پچژگکی")

private val LATIN_LETTERS = listOf(
    "de" to "äöüß",
    "fr" to "çèêœùû",
    "es" to "ñ¿óí",
    "it" to "òìù",
    "pt" to "ãõç",
    "pl" to "łżźęąśćń",
    "tr" to "ğışç",
    "sv" to "åäö",
    "da" to "åøæ",
    "no" to "åøæ",
    "vi" to "ăđơưạảấầậắằặẹẻếềệịọỏốồộớờợụủứừựỳỷỹ",
    "cs" to "řěůčšž",
    "hu" to "őűöüó",
    "ro" to "ățșşţâ",
    "fi" to "äö",
)

private val WORDS = mapOf(
    "en" to "the of and to in is that for it as was with be by on not this are from which have has an they you were their been we his",
    "de" to "der die und in den von zu das mit sich des auf für ist im dem nicht ein eine auch es an werden aus er hat dass sie wird",
    "fr" to "de la le et les des en un du une que est pour qui dans par plus pas au sur ne se ce il sont avec aux être cette ou elle",
    "es" to "de la que el en y a los se del las un por con no una su para es al lo como más pero sus le ha o este sí porque esta son",
    "it" to "di e il la che in a per un è del una sono non con si da dei le al nel alla della come più anche ha gli lo i questo",
    "pt" to "de a o que e do da em um para é com não uma os no se na por mais as dos como mas foi ao ele das à seu sua ou são",
    "nl" to "de van het een en in is dat op te zijn met voor niet aan er om ook als dan maar bij uit nog naar heeft worden door ze hij",
    "pl" to "w i na z do się nie jest to że o jak po co od przez dla ale są był tym za czy tak jego przy które oraz może",
    "tr" to "ve bir bu da de için ile çok olarak daha gibi olan en ne kadar sonra ama var o ki her değil ise veya olduğu",
    "sv" to "och i att det som en på är av för med den till inte har de om ett men var jag från vi så kan när ska eller hade",
    "da" to "og i at det er en til af på den der de med for ikke som et har om jeg var men han vi fra kan ved efter eller blev",
    "no" to "og i det er på en av til som å for at med de ikke har den et om jeg var men han vi fra kan ved etter eller ble",
    "id" to "yang dan di untuk dengan dari pada ini itu dalam tidak adalah akan ke oleh juga sebagai atau dapat ada telah lebih karena",
    "vi" to "và của là có được cho trong không với các một người này để những khi đã từ về ở đến như ra cũng tại sẽ",
    "cs" to "a se v na je že s z do o to i jako za pro by ale si po jsou od které k ve podle který už jeho nebo",
    "hu" to "a az és hogy nem is egy ez meg volt de ha csak már el mint vagy még van azt lehet után között ki",
    "ro" to "și de în la a cu pe care este nu din că un o pentru mai se sau prin fi sunt ce au al fost lui ca",
    "fi" to "ja on ei että se oli hän ovat mutta kun myös niin kuin sen jos tai joka ole olla sekä mukaan vain hänen",
)

private val LANGUAGES_OF: Map<String, List<String>> by lazy {
    val languages = HashMap<String, MutableList<String>>()
    for ((language, words) in WORDS) for (word in words.split(' ')) languages.getOrPut(word) { ArrayList() } += language
    languages
}
