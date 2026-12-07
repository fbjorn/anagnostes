package cc.fbjorn.anagnostes.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.data.net.await
import cc.fbjorn.anagnostes.opds.BookFormat
import cc.fbjorn.anagnostes.opds.MimeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Downloads one book (and its cover) into [BookStorage] and marks it READY on the shelf. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as AnagnostesApp).container

    override suspend fun doWork(): Result {
        val bookId = inputData.getLong(KEY_BOOK_ID, -1)
        val dao = container.database.books()
        val book = dao.get(bookId) ?: return Result.failure()
        val storage = container.bookStorage
        val temp = storage.tempFile(bookId)
        setProgress(workDataOf(KEY_BOOK_ID to bookId, KEY_PROGRESS to -1f))

        return try {
            container.authRegistry.awaitReady()
            val request = Request.Builder().url(book.downloadUrl).build()
            val response = container.httpClient.newCall(request).await()
            val (format, size) = response.use {
                if (!it.isSuccessful) throw DownloadException(
                    if (it.code == 401 || it.code == 403) "Authentication failed (HTTP ${it.code})" else "HTTP ${it.code}",
                    retryable = it.code >= 500,
                )
                val responseMime = it.header("Content-Type")
                val serverName = FileNames.fromContentDisposition(it.header("Content-Disposition"))
                val format = FileNames.detectFormat(serverName, book.declaredMime, responseMime, it.request.url.toString())
                if (format == BookFormat.HTML && MimeTypes.formatOf(book.declaredMime) != BookFormat.HTML) {
                    // Typically a login page or a captcha instead of the book.
                    throw DownloadException("The server returned a web page instead of the book", retryable = false)
                }
                val total = it.body.contentLength()
                val written = withContext(Dispatchers.IO) {
                    it.body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            var lastReport = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                done += n
                                if (done - lastReport > 128 * 1024) {
                                    lastReport = done
                                    val p = if (total > 0) done.toFloat() / total else -1f
                                    setProgress(workDataOf(KEY_BOOK_ID to bookId, KEY_PROGRESS to p))
                                }
                            }
                            done
                        }
                    }
                }
                format to written
            }

            val target = storage.uniqueBookFile(FileNames.bookBaseName(book.authors, book.title), format.extension)
            withContext(Dispatchers.IO) {
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }
            val coverPath = book.coverUrl?.let { downloadCover(it, storage.coverFile(bookId)) }
            dao.update(
                book.copy(
                    state = BookState.READY,
                    filePath = target.absolutePath,
                    fileName = target.name,
                    format = format.name,
                    fileSize = size,
                    coverPath = coverPath,
                    error = null,
                ),
            )
            Result.success()
        } catch (e: CancellationException) {
            temp.delete()
            throw e
        } catch (e: Exception) {
            temp.delete()
            val retryable = (e as? DownloadException)?.retryable ?: (e is IOException)
            if (retryable && runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                dao.get(bookId)?.let { dao.update(it.copy(state = BookState.FAILED, error = e.message ?: e.javaClass.simpleName)) }
                Result.failure()
            }
        }
    }

    private suspend fun downloadCover(url: String, target: File): String? = try {
        container.httpClient.newCall(Request.Builder().url(url).build()).await().use { r ->
            if (!r.isSuccessful) return null
            withContext(Dispatchers.IO) { target.outputStream().use { out -> r.body.byteStream().copyTo(out) } }
            target.absolutePath
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, applicationContext.getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.downloading_book))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        val id = NOTIFICATION_BASE + inputData.getLong(KEY_BOOK_ID, 0).toInt()
        return ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private class DownloadException(message: String, val retryable: Boolean) : Exception(message)

    companion object {
        const val TAG = "book-download"
        const val KEY_BOOK_ID = "bookId"
        const val KEY_PROGRESS = "progress"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_BASE = 1000
        private const val MAX_ATTEMPTS = 3
        fun uniqueName(bookId: Long) = "download-$bookId"
    }
}
