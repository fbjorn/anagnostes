package cc.fbjorn.anagnostes.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder

data class OpenSearchUrl(val template: String, val type: String?)

data class OpenSearchDescription(val shortName: String?, val urls: List<OpenSearchUrl>) {
    /** The template returning an OPDS/Atom feed, preferring `profile=opds-catalog`. */
    val bestTemplate: String?
        get() = (urls.firstOrNull { it.type.isAtom() && it.type!!.contains("opds-catalog") }
            ?: urls.firstOrNull { it.type.isAtom() }
            ?: urls.firstOrNull { it.type == null }
            ?: urls.firstOrNull())?.template
}

object OpenSearch {
    private val placeholder = Regex("""\{([^}]+)\}""")

    /**
     * Makes a (possibly relative) URL template absolute without mangling the `{...}` placeholders,
     * which a URL resolver would otherwise percent-encode.
     */
    fun absolutizeTemplate(template: String, baseUrl: String): String {
        val names = mutableListOf<String>()
        val masked = placeholder.replace(template.trim()) {
            names += it.value
            "zzopdsph${names.size - 1}zz"
        }
        val resolved = baseUrl.toHttpUrlOrNull()?.resolve(masked)?.toString() ?: return template.trim()
        var result = resolved
        names.forEachIndexed { i, name -> result = result.replace("zzopdsph${i}zz", name) }
        return result
    }

    /** Fills an OpenSearch URL template. Optional parameters (`{name?}`) are left empty. */
    fun expand(template: String, searchTerms: String): String =
        placeholder.replace(template) { match ->
            val raw = match.groupValues[1]
            val optional = raw.endsWith("?")
            when (raw.removeSuffix("?").substringAfter(':')) {
                "searchTerms" -> encode(searchTerms)
                "startPage" -> if (optional) "" else "1"
                "startIndex" -> if (optional) "" else "1"
                "inputEncoding", "outputEncoding" -> if (optional) "" else "UTF-8"
                "language" -> if (optional) "" else "*"
                else -> ""
            }
        }

    /** Percent-encodes with `%20` for spaces (works both in query strings and in path segments). */
    private fun encode(s: String): String = URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20")
}
