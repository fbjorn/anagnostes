package cc.fbjorn.anagnostes.reader

import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.TransformingResource

/**
 * Works around a WebView bug: with automatic hyphenation, the handle of a selection starting at the
 * first letter of a paragraph is drawn at the paragraph's last hyphen instead.
 *
 * It looks like WebView takes the hyphens it adds, each a text of its own one character long, for
 * the first character of the paragraph. An empty isolated `::before` moves the paragraph's text two
 * (invisible) characters on, clear of them. Unlike invisible characters in `content`, it leaves
 * `::first-letter` drop caps alone; nothing moves on the page, and nothing gets into copied text.
 */
internal object SelectionHandleFix {

    /**
     * For all but hyphenation turned off in the settings: when it isn't set, justified text and the
     * book's own styles can still turn it on. As weak as possible, so the book's `::before` wins.
     */
    private const val CSS =
        ":where(:root:not([style*='--USER__bodyHyphens: none'])) p::before{content:'';unicode-bidi:isolate}"

    /**
     * The tab after `<link` is deliberate: Readium looks for `<link `, `<style` and ` style=` to tell
     * whether a book has styles, and leaves its default ones out if so.
     */
    private const val LINK = "<link\trel=\"stylesheet\" type=\"text/css\" href=\"data:text/css,$CSS\"/>"

    private val HEAD = Regex("<head(\\s[^>]*)?(?<!/)>", RegexOption.IGNORE_CASE)

    /** [container] with the fix in every HTML file of a book with reflowable text. */
    fun apply(manifest: Manifest, container: Container<Resource>): Container<Resource> {
        if (manifest.metadata.layout == Layout.FIXED) return container
        val pages = (manifest.readingOrder + manifest.resources)
            .filter { it.mediaType?.isHtml == true }
            .mapTo(HashSet()) { it.url().removeFragment().normalize() }
        return TransformingContainer(container) { url, resource ->
            if (url.removeFragment().normalize() in pages) TransformingResource(resource) { Try.success(inject(it)) }
            else resource
        }
    }

    /** First in the head, so that the book's own styles come after. Left as it is without a head. */
    fun inject(html: ByteArray): ByteArray {
        // Latin-1 keeps every byte as it is, whatever the file's own encoding.
        val text = String(html, Charsets.ISO_8859_1)
        val head = HEAD.find(text) ?: return html
        return text.replaceRange(head.range.last + 1, head.range.last + 1, LINK).toByteArray(Charsets.ISO_8859_1)
    }
}
