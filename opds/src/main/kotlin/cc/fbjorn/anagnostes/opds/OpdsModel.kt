package cc.fbjorn.anagnostes.opds

/**
 * OPDS 1.x catalog model (an Atom feed with OPDS extensions).
 *
 * All `href`s are already resolved to absolute URLs by the parser.
 */
data class OpdsFeed(
    val id: String?,
    val title: String,
    val subtitle: String?,
    val updated: String?,
    val iconUrl: String?,
    val links: List<OpdsLink>,
    val entries: List<OpdsEntry>,
    val totalResults: Int? = null,
    val itemsPerPage: Int? = null,
) {
    /** URL of the next page (`rel="next"`), if the feed is paginated. */
    val nextPageUrl: String? get() = links.firstOrNull { it.rel == Rel.NEXT }?.href

    /** Search link: either an OpenSearch description document or a direct Atom template. */
    val searchLink: OpdsLink?
        get() = links.filter { it.rel == Rel.SEARCH }.let { search ->
            search.firstOrNull { it.type.isAtom() && it.href.contains("{searchTerms}") }
                ?: search.firstOrNull { MimeTypes.normalize(it.type) == MimeTypes.OPENSEARCH }
                ?: search.firstOrNull()
        }

    /** Facets (`rel="http://opds-spec.org/facet"`) grouped by `opds:facetGroup`. */
    val facetGroups: List<FacetGroup>
        get() = links.filter { it.rel == Rel.FACET }
            .groupBy { it.facetGroup.orEmpty() }
            .map { (group, links) -> FacetGroup(group.ifBlank { null }, links) }

    /** Link to the catalog root (`rel="start"`). */
    val startUrl: String? get() = links.firstOrNull { it.rel == Rel.START }?.href
}

data class FacetGroup(val title: String?, val facets: List<OpdsLink>)

data class OpdsLink(
    val href: String,
    val rel: String? = null,
    val type: String? = null,
    val title: String? = null,
    /** `opds:facetGroup` attribute, only for facet links. */
    val facetGroup: String? = null,
    /** `opds:activeFacet="true"`. */
    val activeFacet: Boolean = false,
    /** `thr:count`: number of items behind a navigation/facet link, when the server provides it. */
    val count: Int? = null,
    /** Media types of `opds:indirectAcquisition` children, outermost first. */
    val indirectTypes: List<String> = emptyList(),
) {
    val isAcquisition: Boolean get() = rel?.startsWith(Rel.ACQUISITION_PREFIX) == true

    /**
     * The media type of the file you get by following this link: for an indirect
     * acquisition it is the innermost declared type.
     */
    val effectiveType: String? get() = indirectTypes.lastOrNull() ?: type

    val isImage: Boolean get() = rel in Rel.IMAGE_RELS || rel in Rel.THUMBNAIL_RELS

    /** True if this link points to another OPDS feed. */
    val isCatalogLink: Boolean get() = type.isAtom() && !isAcquisition && !isImage
}

data class OpdsAuthor(val name: String, val uri: String? = null)

data class OpdsEntry(
    val id: String,
    val title: String,
    val authors: List<OpdsAuthor>,
    val updated: String?,
    val summary: OpdsText?,
    val content: OpdsText?,
    val categories: List<String>,
    val language: String?,
    val publisher: String?,
    val issued: String?,
    val links: List<OpdsLink>,
) {
    val acquisitionLinks: List<OpdsLink> get() = links.filter { it.isAcquisition }

    /** Acquisitions in formats the app can read (EPUB, FB2, FB2.ZIP): the only ones offered for download. */
    val readableAcquisitionLinks: List<OpdsLink> get() = acquisitionLinks.filter { MimeTypes.formatOf(it).supported }

    /** An entry is a book (publication) when it offers at least one acquisition link. */
    val isPublication: Boolean get() = acquisitionLinks.isNotEmpty()

    /** For navigation entries: the feed it points to. */
    val navigationLink: OpdsLink?
        get() = links.filter { it.isCatalogLink && it.rel != Rel.SELF && it.rel != Rel.ALTERNATE }
            .let { catalog ->
                catalog.firstOrNull { it.rel == Rel.SUBSECTION }
                    ?: catalog.firstOrNull { it.rel == null }
                    ?: catalog.firstOrNull()
            }

    /** Related catalogs for a publication (e.g. other books by the author, series). */
    val relatedLinks: List<OpdsLink>
        get() = links.filter { it.isCatalogLink && it.rel != Rel.SELF }

    val coverUrl: String?
        get() = (links.firstOrNull { it.rel in Rel.IMAGE_RELS } ?: links.firstOrNull { it.rel in Rel.THUMBNAIL_RELS })?.href

    val thumbnailUrl: String?
        get() = (links.firstOrNull { it.rel in Rel.THUMBNAIL_RELS } ?: links.firstOrNull { it.rel in Rel.IMAGE_RELS })?.href

    /** Best available description: content if present, otherwise summary. */
    val description: OpdsText? get() = content?.takeIf { it.value.isNotBlank() } ?: summary?.takeIf { it.value.isNotBlank() }

    val authorNames: String get() = authors.joinToString(", ") { it.name }
}

/** Atom text construct. For [isHtml] texts [value] contains HTML markup. */
data class OpdsText(val value: String, val isHtml: Boolean)

object Rel {
    const val SELF = "self"
    const val ALTERNATE = "alternate"
    const val START = "start"
    const val UP = "up"
    const val NEXT = "next"
    const val PREVIOUS = "previous"
    const val SEARCH = "search"
    const val SUBSECTION = "subsection"
    const val RELATED = "related"
    const val FACET = "http://opds-spec.org/facet"
    const val ACQUISITION_PREFIX = "http://opds-spec.org/acquisition"
    const val ACQUISITION = "http://opds-spec.org/acquisition"
    const val ACQUISITION_OPEN_ACCESS = "http://opds-spec.org/acquisition/open-access"

    val IMAGE_RELS = setOf(
        "http://opds-spec.org/image",
        "http://opds-spec.org/cover",
        "x-stanza-cover-image",
    )
    val THUMBNAIL_RELS = setOf(
        "http://opds-spec.org/image/thumbnail",
        "http://opds-spec.org/thumbnail",
        "x-stanza-cover-image-thumbnail",
    )
}

internal fun String?.isAtom(): Boolean = this != null && contains("atom+xml", ignoreCase = true)
