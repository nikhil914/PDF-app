package io.github.nikhil914.pdfapp.assistant

import io.github.nikhil914.pdfapp.ai.AiChoice
import io.github.nikhil914.pdfapp.ai.AiConnections
import io.github.nikhil914.pdfapp.ai.AiHttp
import io.github.nikhil914.pdfapp.ai.AiService
import io.github.nikhil914.pdfapp.ai.SecretStore
import io.github.nikhil914.pdfapp.assist.AssistProblem
import io.github.nikhil914.pdfapp.assist.AssistantDocument
import io.github.nikhil914.pdfapp.data.TextStorage
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantStoreTest {
    private object Nowhere : TextStorage, SecretStore {
        override suspend fun read(): String? = null
        override suspend fun write(text: String) = Unit
        override suspend fun read(name: String): String? = null
        override suspend fun write(name: String, secret: String) = Unit
        override suspend fun delete(name: String) = Unit
    }

    /** Begins an answer and never ends it. */
    private class Endless : AiHttp {
        var asked = 0
        var stopped = 0

        override suspend fun get(url: String, headers: Map<String, String>) = "{}"

        override fun post(url: String, headers: Map<String, String>, body: String) = flow {
            asked++
            emit("""data: {"choices":[{"delta":{"content":"So far"}}]}""")
            emit("")
            try {
                awaitCancellation()
            } finally {
                stopped++
            }
        }
    }

    private object Report : AssistantDocument {
        override val name = "Report.pdf"
        override val pageCount = 3
        override suspend fun text(page: Int) = "Text of page $page"
    }

    private val http = Endless()

    private suspend fun TestScope.store(address: String): AssistantStore {
        val connections = AiConnections(Nowhere, Nowhere, http, canRunHere = true)
        connections.use(AiChoice(AiService.Other, address, "m"), "")
        return AssistantStore(connections, Report, { 0 }, backgroundScope)
    }

    @Test
    fun declinedQuestionsAreNotSent() = runTest {
        val store = store("https://example.com/v1")
        store.ask("Why?")
        assertEquals("example.com", store.state.value.consent?.host)
        store.decline()
        advanceUntilIdle()
        assertTrue(store.state.value.turns.isEmpty() && http.asked == 0)
    }

    @Test
    fun lastingConsentCanBeTakenBack() = runTest {
        val store = store("https://example.com/v1")
        store.ask("Why?")
        store.agree(always = true)
        testScheduler.runCurrent()
        store.stop()
        store.ask("And then?")
        assertNull(store.state.value.consent)
        testScheduler.runCurrent()
        store.stop()
        assertEquals(2, http.asked)

        store.connections.askAgain("example.com")
        store.ask("Really?")
        assertEquals("example.com", store.state.value.consent?.host)
        testScheduler.runCurrent()
        assertEquals(2, http.asked)
    }

    @Test
    fun aModelOnThisComputerNeedsNoConsentAndCanBeStopped() = runTest {
        val store = store("http://localhost:11434/v1")
        store.summarize(0..2)
        assertNull(store.state.value.consent)
        testScheduler.runCurrent()
        assertTrue(store.state.value.running)
        store.ask("Another")
        assertEquals(1, store.state.value.turns.size, "a second question began before the first was answered")
        store.stop()
        testScheduler.runCurrent()
        assertFalse(store.state.value.running)
        assertEquals(AssistProblem.Stopped, store.state.value.turns.single().problem)
        assertEquals("So far", plainText(store.state.value.turns.single().answer))
        assertEquals(1, http.stopped)
    }
}
