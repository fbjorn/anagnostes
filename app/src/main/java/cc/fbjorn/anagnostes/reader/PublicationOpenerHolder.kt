@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.content.Context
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

/** Opens local book files as Readium publications. One instance per process. */
class PublicationOpenerHolder(context: Context) {
    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, httpClient, assetRetriever, pdfFactory = null),
        // Longer search snippets than the default, so results can show a couple of whole sentences.
        onCreatePublication = {
            servicesBuilder.searchServiceFactory = StringSearchService.createDefaultFactory(snippetLength = 400)
        },
    )

    suspend fun open(file: File): Result<Publication> {
        val asset = assetRetriever.retrieve(file)
            .getOrElse { return Result.failure(ReaderOpenException(it.message)) }
        val publication = opener.open(asset, allowUserInteraction = false)
            .getOrElse {
                asset.close()
                return Result.failure(ReaderOpenException(it.message))
            }
        return Result.success(publication)
    }
}

class ReaderOpenException(message: String) : Exception(message)
