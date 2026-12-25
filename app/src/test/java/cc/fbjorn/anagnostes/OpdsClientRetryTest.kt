package cc.fbjorn.anagnostes

import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import cc.fbjorn.anagnostes.data.net.OpdsClient
import cc.fbjorn.anagnostes.data.net.OpdsError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OpdsClientRetryTest {
    private val server = MockWebServer()
    private val auth = AuthRegistry().apply { update(emptyList()) }
    private val http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
    private val client = OpdsClient(http, auth, retryDelaysMs = listOf(1, 1, 1))
    private val url get() = server.url("/opds").toString()

    private val feed = MockResponse().setBody("""<feed xmlns="http://www.w3.org/2005/Atom"><id>1</id><title>Catalog</title></feed>""")
    private val silence = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
    private fun code(code: Int) = MockResponse().setResponseCode(code)

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    private fun failure(block: suspend () -> Unit): Throwable? = runBlocking { runCatching { block() }.exceptionOrNull() }

    @Test
    fun `third retry after timeouts and an overloaded server succeeds`() {
        listOf(silence, code(502), silence, feed).forEach(server::enqueue)
        assertEquals("Catalog", runBlocking { client.fetchFeed(url) }.title)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `gives up after three retries`() {
        repeat(5) { server.enqueue(code(504)) }
        assertEquals(504, (failure { client.fetchFeed(url) } as OpdsError.Http).code)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `does not repeat answers that will not change`() {
        server.enqueue(code(404))
        assertTrue(failure { client.fetchFeed(url) } is OpdsError.Http)
        server.enqueue(code(401))
        assertTrue(failure { client.fetchFeed(url) } is OpdsError.AuthRequired)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `testing a server does not retry`() {
        repeat(2) { server.enqueue(code(502)) }
        failure { client.probe(url, null, null) }
        failure { client.fetchFeed(url, retry = false) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `cancelling during a request stops it and the retries`() = assertCancelStops(silence, waitMs = 50, pauseMs = 1)

    @Test
    fun `cancelling during a pause stops the retries`() = assertCancelStops(code(502), waitMs = 200, pauseMs = 500)

    /** Cancels [waitMs] after the first request arrives, then checks that no other one follows. */
    private fun assertCancelStops(first: MockResponse, waitMs: Long, pauseMs: Long) = runBlocking {
        server.enqueue(first)
        repeat(3) { server.enqueue(feed) }
        val job = launch(Dispatchers.Default) { OpdsClient(http, auth, List(3) { pauseMs }).fetchFeed(url) }
        server.takeRequest(5, TimeUnit.SECONDS)
        delay(waitMs)
        assertTrue(job.isActive)
        withTimeout(200) { job.cancelAndJoin() }
        delay(800)
        assertEquals(1, server.requestCount)
    }
}
