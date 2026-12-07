package cc.fbjorn.anagnostes.data.auth

import com.burgstaller.okhttp.basic.BasicAuthenticator
import com.burgstaller.okhttp.digest.CachingAuthenticator
import com.burgstaller.okhttp.digest.Credentials
import com.burgstaller.okhttp.digest.DigestAuthenticator
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * In-memory view of which credentials belong to which catalog, used by OkHttp for every request
 * (feeds, covers, downloads). Credentials are only ever sent to the scheme/host/port of the
 * server they were configured for, never to third-party hosts we get redirected to.
 */
class AuthRegistry {

    class ServerAuth(val serverId: Long, val baseUrl: HttpUrl, val username: String, val password: String) {
        private val credentials = Credentials(username, password)
        val basic = BasicAuthenticator(credentials)
        val digest = DigestAuthenticator(credentials)

        /** The scheme that worked last time; used to authenticate preemptively. */
        @Volatile var lastSuccessful: CachingAuthenticator? = null

        fun matches(url: HttpUrl): Boolean =
            url.scheme == baseUrl.scheme && url.host == baseUrl.host && url.port == baseUrl.port
    }

    @Volatile private var servers: List<ServerAuth> = emptyList()
    private val ready = CompletableDeferred<Unit>()

    data class Entry(val serverId: Long, val url: String, val username: String, val password: String)

    fun update(entries: List<Entry>) {
        val old = servers.associateBy { it.serverId }
        servers = entries.mapNotNull { e ->
            val url = e.url.toHttpUrlOrNull() ?: return@mapNotNull null
            // Keep existing authenticators (and their digest nonce state) when nothing changed.
            old[e.serverId]?.takeIf { it.baseUrl == url && it.username == e.username && it.password == e.password }
                ?: ServerAuth(e.serverId, url, e.username, e.password)
        }
        ready.complete(Unit)
    }

    /** Suspends until the credentials were loaded from the database once. */
    suspend fun awaitReady() = ready.await()

    /** Most specific server (longest matching path) for a URL. */
    fun find(url: HttpUrl): ServerAuth? = servers
        .filter { it.matches(url) }
        .maxByOrNull { s ->
            val path = s.baseUrl.encodedPath.substringBeforeLast('/') + "/"
            if (url.encodedPath.startsWith(path)) path.length else 0
        }

    /** Answers 401 challenges for the stored servers. */
    val authenticator: Authenticator = challengeResponder { find(it) }

    /** Adds credentials up-front to requests for servers that we have already authenticated with. */
    val preemptiveInterceptor = Interceptor { chain ->
        val request = chain.request()
        val cached = if (request.header("Authorization") == null) find(request.url)?.lastSuccessful else null
        val authorized: Request = cached?.let { runCatching { it.authenticateWithState(null, request) }.getOrNull() } ?: request
        chain.proceed(authorized)
    }

    companion object {
        /** Authenticator for credentials that are not saved yet (the "test connection" button). */
        fun temporaryAuthenticator(url: String, username: String, password: String): Authenticator? {
            val base = url.toHttpUrlOrNull() ?: return null
            val auth = ServerAuth(-1, base, username, password)
            return challengeResponder { if (auth.matches(it)) auth else null }
        }

        /** Answers 401 challenges with Digest (preferred) or Basic. */
        private fun challengeResponder(lookup: (HttpUrl) -> ServerAuth?) = Authenticator { route: Route?, response: Response ->
            val auth = lookup(response.request.url) ?: return@Authenticator null
            if (response.priorCount() >= 3) return@Authenticator null
            val challenges = response.challenges()
            val schemes = challenges.map { it.scheme.lowercase() }
            val chosen: CachingAuthenticator = when {
                "digest" in schemes -> auth.digest
                "basic" in schemes -> auth.basic
                else -> return@Authenticator null
            }
            // If we already sent credentials with this scheme and the server still answers 401
            // (and the digest nonce is not just stale), the credentials are wrong: give up.
            val alreadyTried = response.request.header("Authorization")
                ?.startsWith(if (chosen === auth.digest) "Digest" else "Basic", ignoreCase = true) == true
            val stale = challenges.any { it.authParams["stale"].equals("true", ignoreCase = true) }
            if (alreadyTried && !stale) {
                auth.lastSuccessful = null
                return@Authenticator null
            }
            chosen.authenticate(route, response)?.also { auth.lastSuccessful = chosen }
        }

        private fun Response.priorCount(): Int {
            var count = 0
            var r = priorResponse
            while (r != null) { count++; r = r.priorResponse }
            return count
        }
    }
}
