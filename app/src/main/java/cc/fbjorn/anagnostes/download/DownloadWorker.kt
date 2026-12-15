package cc.fbjorn.anagnostes.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.data.net.await
import cc.fbjorn.anagnostes.formats.BookFiles
import cc.fbjorn.anagnostes.formats.BookFormat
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
            val url = book.downloadUrl ?: return Result.failure()
            val request = Request.Builder().url(url).build()
            val response = container.httpClient.newCall(request).await()
            val (format, size) = response.use {
                if (!it.isSuccessful) throw DownloadException(
                    if (it.code == 401 || it.code == 403) applicationContext.getString(R.string.download_error_auth, it.code)
                    else applicationContext.getString(R.string.download_error_http, it.code),
                    retryable = it.code >= 500,
                )
                val responseMime = it.header("Content-Type")
                val serverName = FileNames.fromContentDisposition(it.header("Content-Disposition"))
                val format = FileNames.detectFormat(serverName, book.declaredMime, responseMime, it.request.url.toString())
                if (format == BookFormat.HTML && MimeTypes.formatOf(book.declaredMime) != BookFormat.HTML) {
                    // Typically a login page or a captcha instead of the book.
                    throw DownloadException(applicationContext.getString(R.string.download_error_web_page), retryable = false)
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

            val finished = withContext(Dispatchers.IO) {
                // The content has the last word: catalogs label FB2.ZIP as plain ZIP, FB2 as FB2.ZIP and so on.
                val actual = BookFiles.detect(temp).takeIf { it.supported } ?: format
                BookFinalizer(storage).finalize(temp, book, actual, preferFileMetadata = false).copy(fileSize = size)
            }
            val hash = finished.contentHash
            val existing = hash?.let { dao.findOtherByHash(it, bookId) }
            if (existing != null) {
                keepExisting(existing, book, finished)
                return Result.success()
            }
            // Embedded cover first (works offline, matches the file); the catalog's cover otherwise.
            val coverPath = finished.coverPath ?: book.coverUrl?.let { downloadCover(it, storage.newCoverFile()) }
            dao.update(finished.copy(coverPath = coverPath))
            // The same file read before and taken off the shelf: bring back its reading time, bookmarks and position.
            container.history.restore(bookId, hash)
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

    /**
     * The downloaded file is already on the shelf (imported, or downloaded from another link): keep
     * that book and drop this one. An imported book takes this catalog link, so the catalog shows
     * it as on the shelf.
     */
    private suspend fun keepExisting(existing: BookEntity, download: BookEntity, finished: BookEntity) {
        val dao = container.database.books()
        withContext(Dispatchers.IO) {
            finished.filePath?.let { File(it).delete() }
            finished.coverPath?.let { File(it).delete() }
        }
        if (existing.downloadUrl == null) {
            dao.update(
                existing.copy(
                    serverId = download.serverId,
                    entryId = download.entryId,
                    downloadUrl = download.downloadUrl,
                    declaredMime = download.declaredMime,
                    coverUrl = existing.coverUrl ?: download.coverUrl,
                ),
            )
        }
        dao.delete(download)
        val message = applicationContext.getString(R.string.import_duplicate_one, existing.title)
        Handler(Looper.getMainLooper()).post { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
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
