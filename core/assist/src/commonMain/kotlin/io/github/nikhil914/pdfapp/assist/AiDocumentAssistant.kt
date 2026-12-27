package io.github.nikhil914.pdfapp.assist

import kotlinx.coroutines.flow.Flow

/** Answers questions about a document with a model the user chose and holds the key for. */
interface AiDocumentAssistant {
    val name: String

    /** Whether text leaves this device. The user must agree before one that does is used. */
    val sendsDataAway: Boolean

    /**
     * Sums up [pages] of [document]. The flow ends with the answer and fails with [AssistException].
     * Cancelling its collector stops the request.
     */
    fun summarize(document: AssistantDocument, pages: IntRange): Flow<AnswerPart>

    /**
     * Answers [question], given what was said before and the page on screen, [currentPage]. Fails and
     * cancels like [summarize].
     */
    fun ask(
        document: AssistantDocument,
        question: String,
        history: List<Exchange> = emptyList(),
        currentPage: Int? = null,
    ): Flow<AnswerPart>
}

/** What an assistant may see: the text, one page at a time, and never the file. */
interface AssistantDocument {
    val name: String
    val pageCount: Int

    suspend fun text(page: Int): String
}

class Exchange(val question: String, val answer: String)

sealed interface AnswerPart {
    /** The next piece of the answer. */
    data class Text(val text: String) : AnswerPart

    /** The page the text just before this rests on, counted from zero. */
    data class Source(val page: Int) : AnswerPart

    /** The pages the answer is made from. Not all of them when the document is too long to send. */
    data class PagesRead(val pages: List<Int>) : AnswerPart

    /** A long document is read in [steps] parts, and part [step], counted from one, has begun. */
    data class Progress(val step: Int, val steps: Int) : AnswerPart
}

/** [message] is the English text of [problem]. */
class AssistException(val problem: AssistProblem, cause: Throwable? = null) : Exception(problem.message, cause) {
    /** For what is only known in words. */
    constructor(message: String, cause: Throwable? = null) : this(AssistProblem.Unexplained(message), cause)
}
