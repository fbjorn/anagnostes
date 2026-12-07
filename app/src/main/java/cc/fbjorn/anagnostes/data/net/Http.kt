package cc.fbjorn.anagnostes.data.net

import cc.fbjorn.anagnostes.BuildConfig
import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val USER_AGENT = "Anagnostes/${BuildConfig.VERSION_NAME} (Android; OPDS)"

fun createHttpClient(auth: AuthRegistry): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    // Some catalogs (big Calibre libraries, Flibusta mirrors) take a long time to render a page.
    .readTimeout(90, TimeUnit.SECONDS)
    .followRedirects(true)
    .followSslRedirects(true)
    .addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
    }
    .addInterceptor(auth.preemptiveInterceptor)
    .authenticator(auth.authenticator)
    .build()

/** Executes the call asynchronously; cancelling the coroutine cancels the HTTP request. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}
