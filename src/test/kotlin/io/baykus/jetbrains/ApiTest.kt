package io.baykus.jetbrains

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetSocketAddress

class FakeServer(private val handle: (HttpExchange) -> Pair<Int, String>) : AutoCloseable {
    val requests = mutableListOf<String>()
    var authorization: String? = null
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            requests += exchange.requestURI.toString()
            authorization = exchange.requestHeaders.getFirst("Authorization")
            val (status, body) = handle(exchange)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    val base = "http://127.0.0.1:${server.address.port}/api/v1"
    override fun close() = server.stop(0)
}

class ApiTest {
    private val servers = mutableListOf<FakeServer>()

    @After
    fun stop() = servers.forEach { it.close() }

    private fun server(status: Int, body: String = "{}") = FakeServer { status to body }.also { servers += it }

    private fun failure(status: Int, body: String = "{}"): ApiError {
        val s = server(status, body)
        return assertThrows(ApiError::class.java) { Api(s.base, "t").session() }
    }

    @Test
    fun theRequestCarriesTheTokenAndAnEncodedRemote() {
        val s = server(200, """{"repositoryId":"r1","name":"shop"}""")
        assertEquals("shop", Api(s.base, "bpat_x").project("git@github.com:acme/a b.git").name)
        assertEquals("Bearer bpat_x", s.authorization)
        assertEquals("/api/v1/plugin/v1/project?remoteUrl=git%40github.com%3Aacme%2Fa%20b.git", s.requests.single())
    }

    @Test
    fun aRedirectIsNotFollowed() {
        val other = server(200)
        val s = FakeServer { it.responseHeaders.add("Location", other.base); 302 to "" }.also { servers += it }
        assertThrows(ApiError::class.java) { Api(s.base, "t").session() }
        assertEquals(emptyList<String>(), other.requests)
    }

    @Test
    fun failuresAreExplained() {
        assertEquals("The token is not valid any more; sign in again", failure(401).message)
        assertEquals("This project is not in Baykus", failure(404).message)
        assertEquals("The Baykus server answered 500", failure(500).message)
        assertEquals("That address did not answer like a Baykus server", failure(200, "<html>").message)
        val closed = assertThrows(ApiError::class.java) { Api("http://127.0.0.1:1/api/v1", "t").session() }
        assertEquals("Could not reach the Baykus server", closed.message)
        assertEquals(0, closed.status)
    }

    @Test
    fun anAnswerThatStopsHalfWayTimesOut() {
        val s = FakeServer {
            it.sendResponseHeaders(200, 100)
            it.responseBody.write("{".toByteArray())
            it.responseBody.flush()
            Thread.sleep(3000)
            200 to ""
        }.also { servers += it }
        val error = assertThrows(ApiError::class.java) { Api(s.base, "t", seconds = 1).session() }
        assertEquals("Could not reach the Baykus server", error.message)
    }

    @Test
    fun anOlderServerWithoutDependenciesStillAnswers() {
        val s = server(200, """{"findings":[{"id":"f1","ruleId":null,"startLine":null}],"truncated":false}""")
        val found = Api(s.base, "t").findings("r1")
        assertEquals("f1", found.findings.single().id)
        assertNull(found.dependencies)
    }
}
