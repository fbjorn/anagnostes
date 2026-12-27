@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.Context
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.download.BookStorage
import cc.fbjorn.anagnostes.formats.BookFiles
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.formats.Fb2Epub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.StringSearchService
import org.readium.r2.shared.publication.services.search.searchServiceFactory
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/**
 * Opens books on the shelf as Readium publications. One instance per process.
 *
 * Readium reads EPUB only: FB2 books are opened through an EPUB made from them ([Fb2Epub]), kept
 * next to the books and made again when the converter changes.
 */
class PublicationOpenerHolder(context: Context, private val storage: BookStorage) {
    private val converting = Mutex()

    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, httpClient, assetRetriever, pdfFactory = null),
    )

    /**
     * Passed to [PublicationOpener.open], not to its constructor: in Readium 3.4 `open`'s own
     * parameter of the same name shadows the constructor's, which is then never called.
     */
    private val onCreatePublication: Publication.Builder.() -> Unit = {
        container = SelectionHandleFix.apply(manifest, container)
        // Longer search snippets than the default, so results can show a couple of whole sentences.
        servicesBuilder.searchServiceFactory = StringSearchService.createDefaultFactory(
            snippetLength = 400,
            extractorFactory = XhtmlContentExtractorFactory(),
        )
    }

    suspend fun open(book: BookEntity, file: File): Result<Publication> {
        val readable = try {
            readableFile(book, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(ReaderOpenException(e.message ?: e.javaClass.simpleName))
        }
        return open(readable)
    }

    /** The file Readium opens for [book]: the book itself, or the EPUB made from an FB2 book. */
    private suspend fun readableFile(book: BookEntity, file: File): File = withContext(Dispatchers.IO) {
        // By content: catalogs sometimes label a plain FB2 as FB2.ZIP or the other way round.
        val format = BookFiles.detect(file)
        if (format != BookFormat.FB2 && format != BookFormat.FB2_ZIP) return@withContext file
        converting.withLock {
            val key = convertedKey(book)
            val target = storage.convertedFile(key, Fb2Epub.VERSION)
            if (target.isFile && target.length() > 0) return@withLock target
            storage.deleteConverted(key)
            val temp = File(target.path + ".part")
            try {
                Fb2Epub.convert(file, format, temp)
                if (!temp.renameTo(target)) throw ReaderOpenException("Cannot save the converted book")
            } finally {
                temp.delete()
            }
            target
        }
    }

    /** Opens an EPUB file as it is, e.g. the settings preview's [SampleBook]. */
    suspend fun open(file: File): Result<Publication> {
        val asset = assetRetriever.retrieve(file)
            .getOrElse { return Result.failure(ReaderOpenException(it.message)) }
        val publication = opener.open(asset, allowUserInteraction = false, onCreatePublication = onCreatePublication)
            .getOrElse {
                asset.close()
                return Result.failure(ReaderOpenException(it.message))
            }
        return Result.success(publication)
    }
}

/** Names the EPUB made from a book: by content, so it is found again after re-importing the same file. */
fun convertedKey(book: BookEntity): String = book.contentHash ?: "book-${book.id}"

class ReaderOpenException(message: String) : Exception(message)
