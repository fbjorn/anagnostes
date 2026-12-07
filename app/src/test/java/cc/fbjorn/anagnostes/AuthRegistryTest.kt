package cc.fbjorn.anagnostes

import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AuthRegistryTest {
    private val server = MockWebServer()
    private val other = MockWebServer()
    private val registry = AuthRegistry()
    private lateinit var client: OkHttpClient

    @Before fun setUp() {
        server.start()
        other.start()
        client = OkHttpClient.Builder()
            .addInterceptor(registry.preemptiveInterceptor)
            .authenticator(registry.authenticator)
            .build()
        registry.update(listOf(AuthRegistry.Entry(1, server.url("/opds/").toString(), "user", "secret")))
    }

    @After fun tearDown() {
        server.shutdown()
        other.shutdown()
    }

    private fun get(url: String) = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    @Test
    fun `answers basic challenge and then authenticates preemptively`() {
        server.enqueue(MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", "Basic realm=\"opds\""))
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("ok"))

        assertEquals(200, get(server.url("/opds/").toString()))
        assertNull(server.takeRequest().getHeader("Authorization"))
        assertEquals("Basic dXNlcjpzZWNyZXQ=", server.takeRequest().getHeader("Authorization"))

        assertEquals(200, get(server.url("/opds/new").toString()))
        assertEquals("Basic dXNlcjpzZWNyZXQ=", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `answers digest challenge`() {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .addHeader("WWW-Authenticate", "Digest realm=\"calibre\", nonce=\"abc\", qop=\"auth\", algorithm=\"MD5\""),
        )
        server.enqueue(MockResponse().setBody("ok"))
        assertEquals(200, get(server.url("/opds/").toString()))
        server.takeRequest()
        val auth = server.takeRequest().getHeader("Authorization")!!
        assert(auth.startsWith("Digest ")) { auth }
        assert(auth.contains("username=\"user\"")) { auth }
    }

    @Test
    fun `gives up on wrong credentials instead of looping`() {
        repeat(5) { server.enqueue(MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", "Basic realm=\"opds\"")) }
        assertEquals(401, get(server.url("/opds/").toString()))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `never sends credentials to other hosts`() {
        other.enqueue(MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", "Basic realm=\"x\""))
        assertEquals(401, get(other.url("/opds/").toString()))
        assertNull(other.takeRequest().getHeader("Authorization"))
        assertEquals(1, other.requestCount)
    }
}
