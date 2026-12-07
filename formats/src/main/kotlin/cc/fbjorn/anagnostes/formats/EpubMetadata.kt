package cc.fbjorn.anagnostes.formats

import java.net.URLDecoder
import java.util.zip.ZipFile

/**
 * Reads the OPF package of an EPUB (2 or 3): Dublin Core metadata, Calibre / EPUB 3 series,
 * and the cover image (EPUB 3 `properties="cover-image"`, EPUB 2 `<meta name="cover">`,
 * or an image item that looks like a cover).
 */
class FormatException(message: String) : Exception(message)

object EpubMetadata {
    private const val MAX_COVER_BYTES = 10L * 1024 * 1024

    private class Item(val id: String?, val href: String, val mediaType: String?, val properties: String?)
    private class Meta(val name: String?, val property: String?, val refines: String?, val content: String?, val id: String?)
    private class Creator(val name: String, val id: String?, val role: String?)

    fun read(zip: ZipFile): BookMetadata {
        val opfPath = findOpfPath(zip) ?: throw FormatException("EPUB has no package document")
        val opfEntry = zip.getEntry(opfPath) ?: throw FormatException("Missing $opfPath")
        val opfDir = opfPath.substringBeforeLast('/', "")

        val titles = mutableListOf<String>()
        val creators = mutableListOf<Creator>()
        val subjects = mutableListOf<String>()
        val identifiers = mutableListOf<String>()
        val metas = mutableListOf<Meta>()
        val items = mutableListOf<Item>()
        var description: String? = null
        var language: String? = null
        var publisher: String? = null
        var date: String? = null

        zip.getInputStream(opfEntry).use { input ->
            val parser = Xml.parser(input)
            if (!parser.moveToRoot()) throw FormatException("Empty package document")
            parser.forEachChild {
                when (parser.localName()) {
                    "metadata" -> parser.forEachChild {
                        when (parser.localName()) {
                            "title" -> parser.readText().clean()?.let(titles::add)
                            "creator" -> {
                                val id = parser.attr("id")
                                val role = parser.attr("role")
                                parser.readText().clean()?.let { creators += Creator(it, id, role) }
                            }
                            "description" -> description = description ?: parser.readText().clean()
                            "language" -> language = language ?: parser.readText().clean()
                            "publisher" -> publisher = publisher ?: parser.readText().clean()
                            "date" -> date = date ?: parser.readText().clean()
                            "subject" -> parser.readText().clean()?.let(subjects::add)
                            "identifier" -> parser.readText().clean()?.let(identifiers::add)
                            "meta" -> {
                                val name = parser.attr("name")
                                val property = parser.attr("property")
                                val refines = parser.attr("refines")?.removePrefix("#")
                                val id = parser.attr("id")
                                val contentAttr = parser.attr("content")
                                val text = parser.readText().clean()
                                metas += Meta(name, property, refines, contentAttr ?: text, id)
                            }
                            else -> parser.skip()
                        }
                    }
                    "manifest" -> parser.forEachChild {
                        if (parser.localName() == "item") {
                            parser.attr("href")?.let { href ->
                                items += Item(parser.attr("id"), href, parser.attr("media-type"), parser.attr("properties"))
                            }
                        }
                        parser.skip()
                    }
                    else -> parser.skip()
                }
            }
        }

        // EPUB 3 roles live in <meta refines="#creator-id" property="role">aut</meta>
        val refinedRoles = metas.filter { it.property == "role" && it.refines != null }.associate { it.refines to it.content }
        val authors = creators
            .filter { c -> (c.role ?: refinedRoles[c.id]).let { it == null || it == "aut" } }
            .ifEmpty { creators }
            .map { it.name }
            .distinct()

        // Series: Calibre metadata or EPUB 3 collections.
        var series = metas.firstOrNull { it.name == "calibre:series" }?.content.clean()
        var seriesIndex = metas.firstOrNull { it.name == "calibre:series_index" }?.content.clean()
        if (series == null) {
            metas.firstOrNull { it.property == "belongs-to-collection" }?.let { collection ->
                series = collection.content.clean()
                seriesIndex = metas.firstOrNull { it.refines != null && it.refines == collection.id && it.property == "group-position" }
                    ?.content.clean()
            }
        }
        seriesIndex = seriesIndex?.removeSuffix(".0")

        val cover = findCoverItem(items, metas)?.let { item ->
            val path = resolve(opfDir, item.href)
            zip.getEntry(path)?.takeIf { it.size in 1..MAX_COVER_BYTES || it.size == -1L }?.let { entry ->
                zip.getInputStream(entry).use { CoverImage(it.readBytes(), item.mediaType) }
            }
        }

        val desc = description
        return BookMetadata(
            title = titles.firstOrNull(),
            authors = authors,
            description = desc,
            descriptionIsHtml = desc != null && desc.contains(Regex("<[a-zA-Z/][^>]*>")),
            language = language,
            publisher = publisher,
            date = date,
            subjects = subjects.distinct(),
            series = series,
            seriesIndex = seriesIndex,
            identifiers = identifiers,
            cover = cover,
        )
    }

    private fun findOpfPath(zip: ZipFile): String? {
        zip.getEntry("META-INF/container.xml")?.let { entry ->
            zip.getInputStream(entry).use { input ->
                val parser = Xml.parser(input)
                var path: String? = null
                while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.localName() == "rootfile") {
                        val type = parser.attr("media-type")
                        val fullPath = parser.attr("full-path")
                        if (fullPath != null && (type == null || type.contains("oebps-package"))) {
                            path = fullPath
                            break
                        }
                    }
                }
                if (path != null) return path
            }
        }
        // Broken container: fall back to the first .opf file.
        return zip.entries().asSequence().firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }?.name
    }

    private fun findCoverItem(items: List<Item>, metas: List<Meta>): Item? {
        val images = items.filter { it.mediaType?.startsWith("image/") == true }
        items.firstOrNull { it.properties?.split(' ')?.contains("cover-image") == true }?.let { return it }
        metas.firstOrNull { it.name == "cover" }?.content?.let { ref ->
            (images.firstOrNull { it.id == ref } ?: images.firstOrNull { it.href == ref })?.let { return it }
        }
        return images.firstOrNull { it.id?.contains("cover", ignoreCase = true) == true }
            ?: images.firstOrNull { it.href.substringAfterLast('/').contains("cover", ignoreCase = true) }
    }

    /** Resolves an href relative to the OPF directory, normalizing `..` and URL escapes. */
    private fun resolve(baseDir: String, href: String): String {
        val decoded = runCatching { URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
        val parts = ArrayDeque<String>()
        (if (baseDir.isEmpty()) decoded else "$baseDir/$decoded").split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }
}
