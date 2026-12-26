package io.github.nikhil914.pdfapp.ai

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UrlConnectionHttpTest {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val threads = Executors.newCachedThreadPool()
    private val http = UrlConnectionHttp()

    @AfterTest
    fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    private fun serve(answer: (HttpExchange) -> Unit): String {
        server.executor = threads
        server.createContext("/", answer)
        server.start()
        return "http://localhost:${server.address.port}/v1"
    }

    @Test
    fun sendsTheBodyAndReadsLines() = runBlocking {
        val address = serve { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write("${exchange.requestHeaders.getFirst("x-api-key")}\n$body\n".toByteArray()) }
        }
        assertEquals(listOf("secret", "schön"), http.post(address, mapOf("x-api-key" to "secret"), "schön").toList())
    }

    @Test
    fun reportsRefusalsAndDoesNotFollowRedirects() = runBlocking {
        val status = AtomicInteger()
        val address = serve { exchange ->
            exchange.requestBody.readBytes()
            val body = """{"error":{"message":"no"}}""".toByteArray()
            exchange.responseHeaders.add("Location", "/elsewhere")
            exchange.sendResponseHeaders(status.get(), body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        for (code in listOf(302, 400, 401, 429, 529)) {
            status.set(code)
            assertEquals(code, assertFailsWith<HttpFailure> { http.post(address, emptyMap(), "{}").toList() }.status)
            val refused = assertFailsWith<HttpFailure> { http.get(address, emptyMap()) }
            assertEquals(code, refused.status)
            if (code >= 400) assertContains(refused.body, "\"no\"")
        }
    }

    @Test
    fun saysWhenNobodyAnswersAndSendsOnlyOnce() = runBlocking {
        val asked = AtomicInteger()
        val address = serve { exchange ->
            asked.incrementAndGet()
            exchange.requestBody.readBytes()
            exchange.close()
        }
        assertEquals(null, assertFailsWith<HttpFailure> { http.post(address, emptyMap(), "{}").toList() }.status)
        assertEquals(1, asked.get())
        server.stop(0)
        assertEquals(null, assertFailsWith<HttpFailure> { http.get(address, emptyMap()) }.status)
    }

    @Test
    fun stoppingDropsTheConnectionAtOnce() = runBlocking {
        val dropped = CountDownLatch(1)
        val address = serve { exchange ->
            exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(200, 0)
            try {
                while (true) {
                    exchange.responseBody.write("data: x\n\n".toByteArray())
                    exchange.responseBody.flush()
                    Thread.sleep(50)
                }
            } catch (_: IOException) {
                dropped.countDown()
            }
        }
        val start = System.nanoTime()
        assertEquals("data: x", http.post(address, emptyMap(), "{}").first())
        assertTrue(System.nanoTime() - start < 5_000_000_000)
        assertTrue(dropped.await(10, TimeUnit.SECONDS), "the server was still sending")
    }
}
