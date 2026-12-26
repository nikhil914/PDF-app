package io.github.nikhil914.pdfapp.editing.exchange

/** An element and what is inside it, in order. Names keep their prefix. */
internal class XmlElement(val name: String, val attributes: Map<String, String>) {
    private val content = ArrayList<Any>()
    val children: List<XmlElement> get() = content.filterIsInstance<XmlElement>()
    val text: String get() = content.filterIsInstance<String>().joinToString("")

    fun child(name: String): XmlElement? = children.find { it.name == name }

    fun append(text: String) {
        content += text
    }

    fun append(element: XmlElement) {
        content += element
    }

    /** The words of rich text, with each paragraph on its own line. */
    fun plainText(): String = content.joinToString("") { piece ->
        if (piece is XmlElement) piece.plainText() + if (piece.name == "p" || piece.name == "br") "\n" else "" else piece as String
    }
}

/**
 * Reads the part of XML that comment files use. Document types are skipped and only the built-in
 * entities are known, so a file cannot pull in other files or grow without end.
 */
internal class XmlReader(private val source: String) {
    private var at = 0

    fun read(): XmlElement {
        val open = ArrayList<XmlElement>()
        var root: XmlElement? = null
        while (at < source.length) {
            if (source[at] != '<') {
                val end = source.indexOf('<', at).let { if (it < 0) source.length else it }
                open.lastOrNull()?.append(decode(source.substring(at, end)))
                at = end
                continue
            }
            when {
                source.startsWith("<!--", at) -> skipPast("-->")
                source.startsWith("<![CDATA[", at) -> {
                    val start = at + 9
                    skipPast("]]>")
                    open.lastOrNull()?.append(source.substring(start, at - 3))
                }
                source.startsWith("<?", at) -> skipPast("?>")
                source.startsWith("<!", at) -> skipDeclaration()
                source.startsWith("</", at) -> {
                    val start = at + 2
                    skipPast(">")
                    val name = source.substring(start, at - 1).trim()
                    if (open.isEmpty() || open.removeAt(open.lastIndex).name != name) fail()
                }
                else -> {
                    val (element, closed) = tag()
                    val parent = open.lastOrNull()
                    if (parent != null) parent.append(element) else if (root == null) root = element else fail()
                    if (!closed) open += element
                    if (open.size > MAX_DEPTH) fail()
                }
            }
        }
        if (open.isNotEmpty()) fail()
        return root ?: fail()
    }

    private fun tag(): Pair<XmlElement, Boolean> {
        at++
        val name = name()
        val attributes = LinkedHashMap<String, String>()
        while (true) {
            skipSpace()
            when (current()) {
                '>' -> {
                    at++
                    return XmlElement(name, attributes) to false
                }
                '/' -> {
                    at++
                    if (current() != '>') fail()
                    at++
                    return XmlElement(name, attributes) to true
                }
                else -> {
                    val key = name()
                    skipSpace()
                    if (current() != '=') fail()
                    at++
                    skipSpace()
                    val quote = current()
                    if (quote != '"' && quote != '\'') fail()
                    val end = source.indexOf(quote, at + 1)
                    if (end < 0) fail()
                    attributes[key] = decode(source.substring(at + 1, end))
                    at = end + 1
                }
            }
        }
    }

    private fun current(): Char = if (at < source.length) source[at] else fail()

    private fun name(): String {
        val start = at
        while (at < source.length && (source[at].isLetterOrDigit() || source[at] in ":_-.")) at++
        if (at == start) fail()
        return source.substring(start, at)
    }

    private fun skipSpace() {
        while (at < source.length && source[at].isWhitespace()) at++
    }

    private fun skipPast(end: String) {
        val found = source.indexOf(end, at)
        if (found < 0) fail()
        at = found + end.length
    }

    private fun skipDeclaration() {
        var depth = 0
        while (true) {
            when (current()) {
                '[' -> depth++
                ']' -> depth--
                '>' -> if (depth <= 0) {
                    at++
                    return
                }
            }
            at++
        }
    }

    private fun decode(text: String): String {
        if ('&' !in text) return text
        return ENTITY.replace(text) { match ->
            val name = match.groupValues[1]
            when (name) {
                "lt" -> "<"
                "gt" -> ">"
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.removePrefix("#").toIntOrNull()
                    if (name.startsWith("#") && code != null) character(code) else match.value
                }
            }
        }
    }

    private fun character(code: Int): String = when (code) {
        in 1..0xD7FF, in 0xE000..0xFFFF -> code.toChar().toString()
        in 0x10000..0x10FFFF -> (code - 0x10000).let { charArrayOf(Char(0xD800 + (it shr 10)), Char(0xDC00 + (it and 0x3FF))).concatToString() }
        else -> "\uFFFD"
    }

    private fun fail(): Nothing = throw ExchangeException("This comment file is damaged.")

    private companion object {
        const val MAX_DEPTH = 100
        val ENTITY = Regex("&(#?[A-Za-z0-9]+);")
    }
}

internal fun escapeXml(text: String): String = buildString {
    for (char in text) {
        when (char) {
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '&' -> append("&amp;")
            '"' -> append("&quot;")
            '\n' -> append("&#10;")
            '\r' -> append("&#13;")
            '\t' -> append("&#9;")
            // Other control characters are not allowed in XML at all.
            else -> if (char >= ' ') append(char)
        }
    }
}
