package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AssistException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiConnectionsTest {
    private val claude = AiChoice(AiService.Claude, model = "claude-opus-5-6")

    @Test
    fun keepsTheKeyApartFromTheSettings() = runTest {
        val storage = MemoryStorage()
        val secrets = MemorySecrets()
        assertNull(AiConnections(storage, secrets, FakeHttp(), true).use(claude, " sk-secret\n"))
        assertFalse("sk-secret" in storage.text.orEmpty())
        val again = AiConnections(storage, secrets, FakeHttp(), true).apply { load() }
        assertEquals(claude, again.settings.value.choice)
        assertTrue(again.hasKey(claude))
        again.trust(claude.host)
        again.forget(claude)
        assertNull(again.settings.value.choice)
        assertTrue(again.settings.value.trustedHosts.isEmpty() && secrets.kept.isEmpty())
    }

    @Test
    fun keepsTheKeyOnlyInMemoryWithoutASafePlace() = runTest {
        val storage = MemoryStorage()
        val connections = AiConnections(storage, MemorySecrets(works = false), FakeHttp(), true)
        assertNotNull(connections.use(claude, "sk-secret"))
        connections.assistant(claude)
        assertFalse("sk-secret" in storage.text.orEmpty())
    }

    @Test
    fun givesAKeyOnlyToTheHostItWasEnteredFor() = runTest {
        val http = FakeHttp({ listOf("""{"data":[{"id":"m"}]}""") })
        val connections = AiConnections(MemoryStorage(), MemorySecrets(), http, true)
        val first = AiChoice(AiService.Other, "https://one.example/v1", "m")
        connections.use(first, "sk-one")
        connections.models(first.copy(address = "https://two.example/v1"), "")
        assertTrue(http.sent.single().headers.isEmpty())
        connections.models(first, "")
        assertEquals("Bearer sk-one", http.sent.last().headers["Authorization"])
    }

    @Test
    fun refusesUnsafeAddressesAndBrokenKeys() = runTest {
        fun problem(address: String) = AiChoice(AiService.Other, address, "m").addressProblem
        assertNull(problem("https://example.com/v1"))
        assertNull(problem("http://127.0.0.1:1234/v1"))
        for (bad in listOf("", "example.com", "http://example.com/v1", "http://localhost.example.com", "ftp://example.com", "http://localhost@example.com/v1", "https://")) {
            assertNotNull(problem(bad), bad)
        }
        val connections = AiConnections(MemoryStorage(), MemorySecrets(), FakeHttp(), true)
        assertFailsWith<AssistException> { connections.use(claude, "sk\r\nHost: evil") }
        assertFailsWith<AssistException> { connections.assistant(claude) }
        assertFalse(AiService.OnDevice in AiConnections(MemoryStorage(), MemorySecrets(), FakeHttp(), false).services)
    }

    @Test
    fun listsModelsThatChat() = runTest {
        val http = FakeHttp(
            { listOf("""{"data":[{"id":"claude-haiku-5-5","display_name":"Claude Haiku 5.5"},{"id":"claude-opus-5-6","display_name":"Claude Opus 5.6"}]}""") },
            { listOf("""{"data":[{"id":"models/gemini-3.8-flash"},{"id":"models/gemini-embedding-2"}]}""") },
            { throw HttpFailure(401) },
        )
        val connections = AiConnections(MemoryStorage(), MemorySecrets(), http, true)
        assertEquals("Claude Opus 5.6", connections.models(claude, "k").first().label)
        assertEquals(listOf("gemini-3.8-flash"), connections.models(AiChoice(AiService.Gemini), "k").map { it.id })
        assertContains(assertFailsWith<AssistException> { connections.models(claude, "k") }.message.orEmpty(), "did not accept")
    }
}
