package cc.fbjorn.anagnostes.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** URL templates that search a catalog for one kind of thing, see [OpenSearch.expand]. */
data class TypedSearch(val booksTemplate: String, val authorsTemplate: String)

/**
 * Flibusta answers its advertised search with a page that only asks "authors or books?".
 * These searches go straight to the results.
 */
object Flibusta {
    /** Null when [catalogUrl] is not on a Flibusta host: `flibusta` itself or with any domain around it (`flibusta.is`). */
    fun typedSearch(catalogUrl: String): TypedSearch? {
        val host = catalogUrl.toHttpUrlOrNull()?.host ?: return null
        if ("flibusta" !in host.split('.')) return null
        return TypedSearch(booksTemplate = template("books", catalogUrl), authorsTemplate = template("authors", catalogUrl))
    }

    private fun template(type: String, catalogUrl: String) =
        OpenSearch.absolutizeTemplate("/opds/search?searchType=$type&searchTerm={searchTerms}", catalogUrl)
}
