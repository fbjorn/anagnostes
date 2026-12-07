package cc.fbjorn.anagnostes.data.net

import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import cc.fbjorn.anagnostes.opds.MimeTypes
import cc.fbjorn.anagnostes.opds.NotOpdsException
import cc.fbjorn.anagnostes.opds.OpdsFeed
import cc.fbjorn.anagnostes.opds.OpdsLink
import cc.fbjorn.anagnostes.opds.OpdsParseException
import cc.fbjorn.anagnostes.opds.OpdsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Errors shown to the user when talking to a catalog. */
sealed class OpdsError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidUrl(val url: String) : OpdsError("Invalid URL: $url")
    class AuthRequired(val url: String, val hadCredentials: Boolean) : OpdsError("Authentication required")
    class Http(val code: Int, val url: String) : OpdsError("HTTP $code")
    class NotACatalog(val url: String) : OpdsError("Not an OPDS catalog")
    class Malformed(cause: Throwable) : OpdsError(cause.message ?: "Malformed feed", cause)
    class Network(cause: IOException) : OpdsError(cause.message ?: cause.javaClass.simpleName, cause)
}

class OpdsClient(private val http: OkHttpClient, private val auth: AuthRegistry) {

    suspend fun fetchFeed(url: String): OpdsFeed = fetchFeed(url, http)

    /**
     * Fetches a feed with credentials that are not stored yet (used to test a server before saving).
     * Stored credentials for the same host are deliberately not used.
     */
    suspend fun probe(url: String, username: String?, password: String?): OpdsFeed {
        val builder = http.newBuilder().apply { interceptors().remove(auth.preemptiveInterceptor) }
        val temp = username?.takeIf { it.isNotBlank() }?.let { AuthRegistry.temporaryAuthenticator(url, it, password.orEmpty()) }
        builder.authenticator(temp ?: okhttp3.Authenticator.NONE)
        return fetchFeed(url, builder.build())
    }

    private suspend fun fetchFeed(url: String, client: OkHttpClient): OpdsFeed {
        val (bytes, finalUrl) = get(url, ACCEPT_FEED, client)
        return withContext(Dispatchers.Default) {
            try {
                OpdsParser.parseFeed(bytes, finalUrl)
            } catch (e: NotOpdsException) {
                throw OpdsError.NotACatalog(finalUrl)
            } catch (e: OpdsParseException) {
                throw OpdsError.Malformed(e)
            }
        }
    }

    /**
     * Turns a feed's search link into an absolute URL template with a `{searchTerms}` placeholder.
     * OpenSearch description documents are downloaded and parsed.
     */
    suspend fun resolveSearchTemplate(link: OpdsLink, client: OkHttpClient = http): String? {
        if (link.href.contains("{searchTerms}")) return link.href
        if (MimeTypes.normalize(link.type) != MimeTypes.OPENSEARCH && link.type != null) return null
        val (bytes, finalUrl) = get(link.href, "application/opensearchdescription+xml, application/xml;q=0.9, */*;q=0.5", client)
        return withContext(Dispatchers.Default) {
            try {
                OpdsParser.parseOpenSearch(bytes, finalUrl).bestTemplate
            } catch (e: OpdsParseException) {
                null
            }
        }
    }

    private suspend fun get(url: String, accept: String, client: OkHttpClient): Pair<ByteArray, String> {
        auth.awaitReady()
        val request = try {
            Request.Builder().url(url).header("Accept", accept).build()
        } catch (e: IllegalArgumentException) {
            throw OpdsError.InvalidUrl(url)
        }
        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            throw OpdsError.Network(e)
        }
        return response.use {
            when {
                it.code == 401 || it.code == 403 ->
                    throw OpdsError.AuthRequired(url, hadCredentials = it.request.header("Authorization") != null)
                !it.isSuccessful -> throw OpdsError.Http(it.code, url)
            }
            val bytes = withContext(Dispatchers.IO) {
                try {
                    it.body.bytes()
                } catch (e: IOException) {
                    throw OpdsError.Network(e)
                }
            }
            bytes to it.request.url.toString()
        }
    }

    private companion object {
        const val ACCEPT_FEED =
            "application/atom+xml;profile=opds-catalog, application/atom+xml;q=0.9, application/xml;q=0.8, text/xml;q=0.7, */*;q=0.5"
    }
}
