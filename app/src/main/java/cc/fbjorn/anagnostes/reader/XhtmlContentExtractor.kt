@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.content.ResourceContentExtractor

/**
 * Text of (X)HTML resources for full-text search, read through [Xhtml].
 *
 * Readium's own extractor feeds the raw XHTML to jsoup's HTML parser, so a `<title/>` in the head
 * (every book converted by FB2EPUB has one) swallows the whole chapter and search finds nothing.
 */
class XhtmlContentExtractorFactory : ResourceContentExtractor.Factory {
    override suspend fun createExtractor(resource: Resource, mediaType: MediaType): ResourceContentExtractor? =
        if (mediaType.matches(MediaType.HTML) || mediaType.matches(MediaType.XHTML)) XhtmlContentExtractor else null
}

private object XhtmlContentExtractor : ResourceContentExtractor {
    override suspend fun extractText(resource: Resource): Try<String, ReadError> =
        withContext(Dispatchers.IO) {
            resource.read().map { bytes -> Xhtml.parse(bytes).body().text() }
        }
}
