package io.github.nikhil914.pdfapp.ai

import io.github.nikhil914.pdfapp.assist.AssistException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith

class LiveCheck {
    private val connections = AiConnections(MemoryStorage(), MemorySecrets(), UrlConnectionHttp(), true)
    private val pages = List(30) {
        if (it == 17) "The lighthouse keeper was named Orla Finch. She kept the light for 31 years." else
            "Day ${it + 1}. The survey crew measured the coast and wrote the readings down in ink. ".repeat(12)
    }

    @Test
    fun ollama() = runBlocking {
        val choice = AiChoice(AiService.OnDevice)
        println("LIVE models " + connections.models(choice, "").map { it.id })
        val assistant = connections.assistant(choice.copy(model = "qwen2.5:1.5b"))
        val answer = assistant.ask(FakeDocument(pages), "What was the name of the lighthouse keeper?", currentPage = 0).toList()
        println("LIVE answer " + answer)
        println("LIVE summary " + assistant.summarize(FakeDocument(pages), 10..19).toList())
        println("LIVE wrong model " + assertFailsWith<AssistException> {
            connections.assistant(choice.copy(model = "nope")).ask(FakeDocument(pages), "?").toList()
        }.message)
    }

    @Test
    fun hosted() = runBlocking {
        for (service in listOf(AiService.Claude, AiService.OpenAi, AiService.Gemini)) {
            println("LIVE $service list " + assertFailsWith<AssistException> { connections.models(AiChoice(service), "sk-wrong") }.message)
            val choice = AiChoice(service, model = service.preferredModel ?: "some-model")
            connections.use(choice, "sk-wrong")
            println("LIVE $service ask " + assertFailsWith<AssistException> {
                connections.assistant(choice).ask(FakeDocument(listOf("text")), "Why?").toList()
            }.message)
        }
    }
}
