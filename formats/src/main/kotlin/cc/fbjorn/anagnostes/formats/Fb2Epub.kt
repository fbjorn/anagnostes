package cc.fbjorn.anagnostes.formats

import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.IdentityHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Converts a FictionBook 2 file into an EPUB 3 for the reader, which reads EPUB only.
 *
 * The markup is made for the reader's own features, so they work as well as or better than in
 * books converted by other tools:
 * - every top-level section, and every titled section one level down, is its own XHTML file
 *   starting with an `<hN>` title: the table of contents, chapter progress and page counts are per
 *   chapter; deeper titled sections stay in their chapter's file and are listed by fragment;
 * - `<subtitle>` becomes `<p class="subtitle">`, which the reader lists as sub-chapters;
 * - notes (`<body name="notes">`) become `<aside epub:type="footnote">`, and links to them
 *   `epub:type="noteref"`, so they open in the notes sheet;
 * - files are well-formed XHTML with a non-empty `<title>`.
 *
 * The output depends only on the FB2 and [VERSION]: file names and ids stay the same when the EPUB
 * is made again, so saved reading positions and bookmarks keep pointing at the same text.
 */
object Fb2Epub {

    /**
     * Bump when the output changes. Positions saved in an older output may then point elsewhere,
     * so change file names and splitting only when it's worth it.
     */
    const val VERSION = 2

    /** Top-level sections and titled sections down to this depth get files of their own. */
    private const val SPLIT_DEPTH = 2

    /** Long stretches without sections are cut into files of about this many characters of text. */
    private const val MAX_PART_TEXT = 120_000

    private const val TEXT_DIR = "OEBPS"

    /** Converts an FB2 or FB2.ZIP file into an EPUB at [target]. */
    fun convert(source: File, format: BookFormat, target: File) {
        when (format) {
            BookFormat.FB2 -> source.inputStream().buffered().use { input -> target.outputStream().buffered().use { convert(input, it) } }
            BookFormat.FB2_ZIP -> ZipFile(source).use { zip ->
                val entry = zip.entries().asSequence().firstOrNull { !it.isDirectory && it.name.endsWith(".fb2", ignoreCase = true) }
                    ?: throw FormatException("No .fb2 file in the archive")
                zip.getInputStream(entry).buffered().use { input -> target.outputStream().buffered().use { convert(input, it) } }
            }
            else -> throw FormatException("Not an FB2 book: $format")
        }
    }

    /** Reads an FB2 document from [input] and writes the EPUB to [output] (not closed). */
    fun convert(input: InputStream, output: OutputStream) {
        val doc = Fb2Parser.parse(input)
        Converter(doc).write(output)
    }

    // ---------------------------------------------------------------------------------------------
    // Document model

    internal class Node(val name: String, val attrs: Map<String, String>) {
        val children = ArrayList<Any>(4) // Node or String

        fun attr(name: String): String? = attrs[name]?.trim()?.takeIf { it.isNotEmpty() }
        fun elements(): List<Node> = children.filterIsInstance<Node>()
        fun child(name: String): Node? = children.firstOrNull { it is Node && it.name == name } as Node?

        /** All text, whitespace collapsed. */
        fun text(): String = StringBuilder().also { appendText(it) }.toString().replace(WHITESPACE, " ").trim()

        private fun appendText(sb: StringBuilder) {
            for (c in children) when (c) {
                is String -> sb.append(c)
                is Node -> { c.appendText(sb); if (c.name == "p" || c.name == "v") sb.append(' ') }
            }
        }

        /** Length of the text inside, for cutting long stretches into files. */
        fun textLength(): Int = children.sumOf { if (it is String) it.length else (it as Node).textLength() }
    }

    internal class Binary(val contentType: String?, val bytes: ByteArray)

    internal class Document(val root: Node, val binaries: Map<String, Binary>)

    private val WHITESPACE = Regex("\\s+")

    internal object Fb2Parser {
        /** HTML entities seen in sloppy FB2 files; XML itself knows only five. */
        private val ENTITIES = mapOf(
            "nbsp" to " ", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»",
            "hellip" to "…", "bdquo" to "„", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’",
            "copy" to "©", "reg" to "®", "shy" to "­", "middot" to "·", "bull" to "•", "deg" to "°",
            "times" to "×", "minus" to "−", "sect" to "§", "euro" to "€", "trade" to "™", "thinsp" to " ",
        )

        fun parse(input: InputStream): Document {
            val parser = Xml.parser(input)
            for ((name, value) in ENTITIES) runCatching { parser.defineEntityReplacementText(name, value) }
            if (!parser.moveToRoot() || parser.localName() != "FictionBook") throw FormatException("Not a FictionBook file")
            val root = Node("FictionBook", attrs(parser))
            val stack = ArrayList<Node>().apply { add(root) }
            val binaries = LinkedHashMap<String, Binary>()
            while (stack.isNotEmpty()) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.localName()
                        if (name == "binary") {
                            val id = parser.attr("id")?.trim()
                            val type = parser.attr("content-type")?.trim()
                            val data = parser.readRawText()
                            if (id != null && id !in binaries) {
                                runCatching { Base64.getMimeDecoder().decode(data.trim()) }.getOrNull()
                                    ?.takeIf { it.isNotEmpty() }
                                    ?.let { binaries[id] = Binary(type, it) }
                            }
                            continue
                        }
                        val node = Node(name, attrs(parser))
                        stack.last().children += node
                        stack += node
                    }
                    XmlPullParser.END_TAG -> stack.removeAt(stack.size - 1)
                    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> parser.text?.let { text ->
                        val children = stack.last().children
                        val last = children.lastOrNull()
                        if (last is String) children[children.size - 1] = last + text else children += text
                    }
                    XmlPullParser.END_DOCUMENT -> break
                }
            }
            return Document(root, binaries)
        }

        private fun attrs(parser: XmlPullParser): Map<String, String> {
            if (parser.attributeCount == 0) return emptyMap()
            val map = HashMap<String, String>(parser.attributeCount * 2)
            for (i in 0 until parser.attributeCount) {
                map[parser.getAttributeName(i).substringAfter(':')] = parser.getAttributeValue(i)
            }
            return map
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Conversion

    /** [id] is the FB2 id of the element the entry points at inside [part], if not the part's start. */
    private class TocItem(val title: String, val part: Part, val id: String? = null) {
        val children = ArrayList<TocItem>()
    }

    private sealed class Block {
        /** A section's title; [id] is the section's (or one made for the TOC). */
        class Heading(val title: Node, val level: Int, val id: String?, val cssClass: String? = null) : Block()
        /** An element rendered as is; nested sections inside get headings one level below [depth]. */
        class Content(val node: Node, val depth: Int) : Block()
        /** Where an untitled section began, shown as a blank line. */
        object Break : Block()
        /** A section without a title: only its id is kept, for links. */
        class Anchor(val id: String) : Block()
    }

    private class Part(val notes: Boolean = false) {
        /** Set once planning is done, so dropped parts leave no gaps in the numbering. */
        lateinit var file: String
        val blocks = ArrayList<Block>()
        var textLength = 0
        var title: String? = null
        val hasContent: Boolean get() = blocks.any { it !is Block.Anchor }
    }

    private class Image(val file: String, val mediaType: String, val bytes: ByteArray)

    private class Converter(private val doc: Document) {
        private val description = doc.root.child("description")
        private val titleInfo = description?.child("title-info")
        private val bookTitle = titleInfo?.child("book-title")?.text()?.ifBlank { null } ?: "Untitled"
        private val authors = titleInfo?.elements().orEmpty().filter { it.name == "author" }.mapNotNull(::authorName)
        private val language = titleInfo?.child("lang")?.text()?.takeIf { LANG.matches(it) } ?: "und"

        private val parts = ArrayList<Part>()
        private val toc = ArrayList<TocItem>()
        private lateinit var current: Part

        /** Ids made for sections the TOC links to by fragment. */
        private val madeIds = IdentityHashMap<Node, String>()
        private var madeIdCount = 0

        /** FB2 id → file it ended up in, and the id as written in the XHTML. */
        private val fileOfId = HashMap<String, String>()
        private val safeIds = HashMap<String, String>()
        private val usedSafeIds = HashSet<String>()
        private val noteFiles = HashSet<String>()

        private val images = LinkedHashMap<String, Image>()
        private var coverImage: Image? = null

        fun write(output: OutputStream) {
            plan()
            collectIds()
            val zip = ZipOutputStream(output)
            // The mimetype entry goes first and uncompressed.
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                compressedSize = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            zip.closeEntry()
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            put("META-INF/container.xml", CONTAINER.toByteArray())
            put("$TEXT_DIR/style.css", CSS.toByteArray())
            val rendered = parts.map { it to renderPart(it).toByteArray() }
            val cover = coverPage()
            cover?.let { put("$TEXT_DIR/cover.xhtml", it.toByteArray()) }
            for ((part, bytes) in rendered) put("$TEXT_DIR/${part.file}", bytes)
            for (image in images.values) put("$TEXT_DIR/${image.file}", image.bytes)
            put("$TEXT_DIR/nav.xhtml", nav().toByteArray())
            put("$TEXT_DIR/content.opf", opf(hasCover = cover != null).toByteArray())
            zip.finish()
        }

        // ---- Planning: which section goes into which file.

        private fun newPart(notes: Boolean = false): Part {
            return Part(notes).also { parts += it; current = it }
        }

        private fun plan() {
            val bodies = doc.root.elements().filter { it.name == "body" }
            var mainStarted = false
            for (body in bodies) {
                val name = body.attr("name")?.lowercase()
                if (name != null && (name.contains("note") || name.contains("comment"))) {
                    planNotes(body)
                } else {
                    planMainBody(body, first = !mainStarted)
                    mainStarted = true
                }
            }
            if (parts.isEmpty()) newPart().blocks += Block.Content(Node("empty-line", emptyMap()), 0)
            // Notes go after the main text even when the file lists them first.
            val (notes, main) = parts.partition { it.notes }
            parts.clear()
            parts += main
            parts += notes
            main.forEachIndexed { i, part -> part.file = "part%04d.xhtml".format(i) }
            notes.forEachIndexed { i, part -> part.file = "notes$i.xhtml" }
            notes.mapTo(noteFiles) { it.file }        }

        private fun planMainBody(body: Node, first: Boolean) {
            newPart()
            body.child("title")?.takeIf { it.text().isNotEmpty() }?.let { title ->
                current.blocks += Block.Heading(title, 1, null, if (first) "book-title" else null)
                current.title = title.text()
                if (!first) toc += TocItem(plainTitle(title), current)
            }
            val bodyPart = current
            var mine = current
            for (child in body.elements()) {
                when (child.name) {
                    "title" -> Unit
                    "section" -> planSection(child, 1, toc)
                    else -> {
                        // Text after a section: continue in a new file.
                        if (current !== mine) newPart()
                        addContent(Block.Content(child, 0))
                        mine = current
                    }
                }
            }
            // A title page with nothing on it (the book has only sections) is dropped.
            if (!bodyPart.hasContent) parts.remove(bodyPart)
        }

        private fun planSection(section: Node, depth: Int, tocList: MutableList<TocItem>) {
            val title = section.child("title")?.takeIf { it.text().isNotEmpty() }
            val split = depth == 1 || (depth <= SPLIT_DEPTH && title != null)
            if (!split) {
                if (depth <= SPLIT_DEPTH) {
                    // An untitled section a level down: a scene break, its sections may still need files.
                    if (current.hasContent) current.blocks += Block.Break
                    section.attr("id")?.let { current.blocks += Block.Anchor(it) }
                    planSectionChildren(section, depth, tocList)
                } else {
                    addInlineToc(section, depth, tocList, current)
                    addContent(Block.Content(section, depth - 1))
                }
                return
            }
            newPart()
            var children = tocList
            if (title != null) {
                val item = TocItem(plainTitle(title), current)
                tocList += item
                children = item.children
                current.title = item.title
                current.blocks += Block.Heading(title, depth, section.attr("id"))
            } else {
                section.attr("id")?.let { current.blocks += Block.Anchor(it) }
            }
            planSectionChildren(section, depth, children)
        }

        private fun planSectionChildren(section: Node, depth: Int, tocList: MutableList<TocItem>) {
            var mine = current
            for (child in section.elements()) {
                when (child.name) {
                    "title" -> Unit
                    "section" -> planSection(child, depth + 1, tocList)
                    else -> {
                        // Text after a sub-section that got its own file: continue in a new file.
                        if (current !== mine) newPart()
                        addContent(Block.Content(child, depth))
                        mine = current
                    }
                }
            }
        }

        /** TOC entries (by fragment) for titled sections that stay inside a chapter's file. */
        private fun addInlineToc(section: Node, depth: Int, tocList: MutableList<TocItem>, part: Part) {
            val title = section.child("title")?.takeIf { it.text().isNotEmpty() }
            var children = tocList
            if (title != null) {
                val id = section.attr("id") ?: madeIds.getOrPut(section) { "toc-${++madeIdCount}" }
                val item = TocItem(plainTitle(title), part, id)
                tocList += item
                children = item.children
            }
            for (child in section.elements()) if (child.name == "section") addInlineToc(child, depth + 1, children, part)
        }

        private fun addContent(block: Block.Content) {
            val length = block.node.textLength()
            if (current.textLength > 0 && current.textLength + length > MAX_PART_TEXT && !current.notes) newPart()
            current.blocks += block
            current.textLength += length
        }

        private fun planNotes(body: Node) {
            newPart(notes = true)
            val title = body.child("title")?.takeIf { it.text().isNotEmpty() }
            val heading = title?.let(::plainTitle) ?: if (language.startsWith("ru")) "Примечания" else "Notes"
            toc += TocItem(heading, current)
            current.title = heading
            if (title != null) current.blocks += Block.Heading(title, 1, null) else current.blocks += Block.Heading(textTitle(heading), 1, null)
            for (child in body.elements()) {
                if (child.name != "title") current.blocks += Block.Content(child, 1)
            }
        }

        // ---- Ids: where each FB2 id ended up, and how it's written in XHTML.

        private fun collectIds() {
            for (part in parts) {
                for (block in part.blocks) when (block) {
                    is Block.Heading -> block.id?.let { register(it, part.file) }
                    is Block.Anchor -> register(block.id, part.file)
                    is Block.Content -> collectIds(block.node, part.file)
                    Block.Break -> Unit
                }
            }
        }

        private fun collectIds(node: Node, file: String) {
            node.attr("id")?.let { register(it, file) }
            madeIds[node]?.let { register(it, file) }
            for (child in node.children) if (child is Node) collectIds(child, file)
        }

        private fun register(id: String, file: String) {
            fileOfId.putIfAbsent(id, file)
            safeId(id)
        }

        private fun safeId(id: String): String = safeIds.getOrPut(id) {
            var base = id.replace(Regex("[^A-Za-z0-9_.-]"), "_")
            if (base.isEmpty() || !base[0].isLetter() && base[0] != '_') base = "id_$base"
            var candidate = base
            var n = 2
            while (!usedSafeIds.add(candidate)) candidate = "${base}_${n++}"
            candidate
        }

        private fun tocHref(item: TocItem): String = item.id?.let { "${item.part.file}#${safeId(it)}" } ?: item.part.file

        // ---- Rendering

        private fun renderPart(part: Part): String {
            val out = StringBuilder(part.textLength + 1024)
            out.append(xhtmlStart(part.title ?: bookTitle))
            for (block in part.blocks) when (block) {
                is Block.Heading -> heading(out, block.title, block.level, block.id?.let(::safeId), block.cssClass)
                is Block.Anchor -> out.append("<div id=\"").append(safeId(block.id)).append("\"></div>\n")
                is Block.Content -> renderBlock(out, block.node, block.depth, part.notes)
                Block.Break -> out.append("<p class=\"empty-line\">&#160;</p>\n")
            }
            out.append("</body>\n</html>\n")
            return out.toString()
        }

        private fun idAttr(node: Node): String {
            val id = node.attr("id") ?: madeIds[node] ?: return ""
            return " id=\"${safeId(id)}\""
        }

        private fun heading(out: StringBuilder, title: Node, level: Int, id: String?, cssClass: String?) {
            val tag = "h${level.coerceIn(1, 6)}"
            out.append('<').append(tag)
            id?.let { out.append(" id=\"").append(it).append('"') }
            cssClass?.let { out.append(" class=\"").append(it).append('"') }
            out.append('>')
            var first = true
            for (line in title.elements()) {
                if (line.name == "empty-line") continue
                if (!first) out.append("<br/>")
                first = false
                inline(out, line)
            }
            if (first) inline(out, title)
            out.append("</").append(tag).append(">\n")
        }

        /** Renders a block-level FB2 element; [depth] is the depth of the section it is in. */
        private fun renderBlock(out: StringBuilder, node: Node, depth: Int, notes: Boolean) {
            when (node.name) {
                "p" -> paragraph(out, node, null)
                "subtitle" -> paragraph(out, node, "subtitle")
                "text-author" -> paragraph(out, node, "text-author")
                "v" -> paragraph(out, node, "v")
                "date" -> paragraph(out, node, "date")
                "empty-line" -> out.append("<p class=\"empty-line\">&#160;</p>\n")
                "image" -> blockImage(out, node)
                "epigraph" -> container(out, "blockquote", "epigraph", node, depth, notes)
                "cite" -> container(out, "blockquote", "cite", node, depth, notes)
                "annotation" -> container(out, "div", "annotation", node, depth, notes)
                "poem" -> container(out, "div", "poem", node, depth, notes)
                "stanza" -> container(out, "div", "stanza", node, depth, notes)
                "table" -> table(out, node)
                "title" -> {
                    // Titles of poems and stanzas (section titles are headings).
                    out.append("<div class=\"poem-title\"").append(idAttr(node)).append(">\n")
                    for (line in node.elements()) renderBlock(out, line, depth, notes)
                    out.append("</div>\n")
                }
                "section" -> section(out, node, depth + 1, notes)
                else -> {
                    // Unknown element: keep its text.
                    if (node.elements().any { it.name in BLOCKS }) {
                        out.append("<div").append(idAttr(node)).append(">\n")
                        blockChildren(out, node, depth, notes)
                        out.append("</div>\n")
                    } else if (node.text().isNotEmpty()) {
                        paragraph(out, node, null)
                    }
                }
            }
        }

        private fun section(out: StringBuilder, node: Node, depth: Int, notes: Boolean) {
            val title = node.child("title")?.takeIf { it.text().isNotEmpty() }
            if (notes && node.attr("id") != null) {
                // One note: titles are just numbers, shown in bold rather than as headings.
                out.append("<aside epub:type=\"footnote\" class=\"note\"").append(idAttr(node)).append(">\n")
                title?.let {
                    out.append("<p class=\"note-title\"><strong>")
                    var first = true
                    for (line in it.elements()) {
                        if (line.name == "empty-line") continue
                        if (!first) out.append(' ')
                        first = false
                        inline(out, line)
                    }
                    out.append("</strong></p>\n")
                }
                for (child in node.elements()) if (child.name != "title") renderBlock(out, child, depth, true)
                out.append("</aside>\n")
                return
            }
            out.append("<div class=\"section\"").append(idAttr(node)).append(">\n")
            title?.let { heading(out, it, depth, null, null) }
            for (child in node.elements()) if (child.name != "title") renderBlock(out, child, depth, notes)
            out.append("</div>\n")
        }

        private fun container(out: StringBuilder, tag: String, cssClass: String, node: Node, depth: Int, notes: Boolean) {
            out.append('<').append(tag).append(" class=\"").append(cssClass).append('"').append(idAttr(node)).append(">\n")
            blockChildren(out, node, depth, notes)
            out.append("</").append(tag).append(">\n")
        }

        private fun blockChildren(out: StringBuilder, node: Node, depth: Int, notes: Boolean) {
            for (child in node.children) when (child) {
                is Node -> renderBlock(out, child, depth, notes)
                // Stray text right inside a block container.
                is String -> if (child.isNotBlank()) out.append("<p>").append(escape(child.trim())).append("</p>\n")
            }
        }

        private fun paragraph(out: StringBuilder, node: Node, cssClass: String?) {
            out.append("<p")
            cssClass?.let { out.append(" class=\"").append(it).append('"') }
            out.append(idAttr(node)).append('>')
            inline(out, node)
            out.append("</p>\n")
        }

        /** The children of [node] as inline XHTML. */
        private fun inline(out: StringBuilder, node: Node) {
            for (child in node.children) when (child) {
                is String -> out.append(escape(child))
                is Node -> inlineElement(out, child)
            }
        }

        private fun inlineElement(out: StringBuilder, node: Node) {
            val tag = when (node.name) {
                "emphasis" -> "em"
                "strong" -> "strong"
                "strikethrough" -> "s"
                "sub" -> "sub"
                "sup" -> "sup"
                "code" -> "code"
                "style" -> "span"
                "a" -> return link(out, node)
                "image" -> return inlineImage(out, node)
                "empty-line" -> {
                    out.append("<br/>")
                    return
                }
                else -> null
            }
            if (tag == null) {
                // Blocks inside a paragraph (bad files) and unknown inline elements: keep the text.
                if (node.name in BLOCKS && node.name != "p") out.append(' ')
                inline(out, node)
                return
            }
            out.append('<').append(tag).append(idAttr(node)).append('>')
            inline(out, node)
            out.append("</").append(tag).append('>')
        }

        private fun link(out: StringBuilder, node: Node) {
            val href = node.attr("href")
            if (href == null) {
                out.append("<span").append(idAttr(node)).append('>')
                inline(out, node)
                out.append("</span>")
                return
            }
            val target: String
            var noteref = false
            // Some files leave out the "#": `l:href="Head2_1"` is a link to the note with that id.
            val bareId = href.takeIf { !it.startsWith("#") && it in fileOfId && ':' !in it && '/' !in it }
            if (href.startsWith("#") || bareId != null) {
                val id = bareId ?: href.substring(1)
                val file = fileOfId[id]
                if (file == null) {
                    // A link to nothing: keep the text only.
                    inline(out, node)
                    return
                }
                target = "$file#${safeId(id)}"
                noteref = node.attr("type") == "note" || file in noteFiles
            } else {
                target = href
            }
            out.append("<a href=\"").append(escapeAttr(target)).append('"')
            if (noteref) out.append(" epub:type=\"noteref\" class=\"noteref\"")
            out.append(idAttr(node)).append('>')
            inline(out, node)
            out.append("</a>")
        }

        private fun imageFor(node: Node): Image? {
            val id = node.attr("href")?.removePrefix("#") ?: return null
            images[id]?.let { return it }
            val binary = doc.binaries[id] ?: return null
            val mediaType = imageType(binary) ?: return null
            val name = id.replace(Regex("[^A-Za-z0-9_.-]"), "_").substringBeforeLast('.').ifEmpty { "image" }
            var file = "images/$name.${EXTENSIONS.getValue(mediaType)}"
            var n = 2
            while (images.values.any { it.file == file }) file = "images/${name}_${n++}.${EXTENSIONS.getValue(mediaType)}"
            return Image(file, mediaType, binary.bytes).also { images[id] = it }
        }

        private fun blockImage(out: StringBuilder, node: Node) {
            val image = imageFor(node) ?: return
            out.append("<div class=\"image\"").append(idAttr(node)).append("><img src=\"").append(escapeAttr(image.file))
                .append("\" alt=\"").append(escapeAttr(node.attr("alt") ?: node.attr("title") ?: "")).append("\"/></div>\n")
        }

        private fun inlineImage(out: StringBuilder, node: Node) {
            val image = imageFor(node) ?: return
            out.append("<img class=\"inline\" src=\"").append(escapeAttr(image.file)).append("\" alt=\"")
                .append(escapeAttr(node.attr("alt") ?: "")).append("\"/>")
        }

        private fun table(out: StringBuilder, node: Node) {
            out.append("<table").append(idAttr(node)).append(">\n")
            for (row in node.elements()) {
                if (row.name != "tr") continue
                out.append("<tr>")
                for (cell in row.elements()) {
                    val tag = if (cell.name == "th") "th" else "td"
                    out.append('<').append(tag)
                    cell.attr("colspan")?.toIntOrNull()?.let { out.append(" colspan=\"").append(it).append('"') }
                    cell.attr("rowspan")?.toIntOrNull()?.let { out.append(" rowspan=\"").append(it).append('"') }
                    cell.attr("align")?.takeIf { it in setOf("left", "right", "center") }?.let { out.append(" style=\"text-align: ").append(it).append('"') }
                    out.append(idAttr(cell)).append('>')
                    inline(out, cell)
                    out.append("</").append(tag).append('>')
                }
                out.append("</tr>\n")
            }
            out.append("</table>\n")
        }

        // ---- Package files

        private fun coverPage(): String? {
            val ref = titleInfo?.child("coverpage")?.elements()?.firstOrNull { it.name == "image" } ?: return null
            val image = imageFor(ref) ?: return null
            coverImage = image
            return buildString {
                append(xhtmlStart(bookTitle, bodyType = "cover"))
                append("<div class=\"cover\"><img src=\"").append(escapeAttr(image.file)).append("\" alt=\"")
                    .append(escapeAttr(bookTitle)).append("\"/></div>\n")
                append("</body>\n</html>\n")
            }
        }

        private fun xhtmlStart(title: String, bodyType: String? = null) = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html>\n")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"")
            append(" lang=\"").append(language).append("\" xml:lang=\"").append(language).append("\">\n")
            append("<head>\n<title>").append(escape(title)).append("</title>\n")
            append("<link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>\n</head>\n")
            append("<body")
            bodyType?.let { append(" epub:type=\"").append(it).append('"') }
            append(">\n")
        }

        private fun nav(): String = buildString {
            append(xhtmlStart(bookTitle))
            append("<nav epub:type=\"toc\" id=\"toc\">\n<ol>\n")
            fun items(list: List<TocItem>) {
                for (item in list) {
                    append("<li><a href=\"").append(escapeAttr(tocHref(item))).append("\">").append(escape(item.title)).append("</a>")
                    if (item.children.isNotEmpty()) {
                        append("\n<ol>\n")
                        items(item.children)
                        append("</ol>\n")
                    }
                    append("</li>\n")
                }
            }
            // A book without titled sections still needs a non-empty list.
            if (toc.isEmpty()) toc += TocItem(bookTitle, parts.first())
            items(toc)
            append("</ol>\n</nav>\n</body>\n</html>\n")
        }

        private fun opf(hasCover: Boolean): String = buildString {
            val identifier = description?.child("document-info")?.child("id")?.text()?.ifBlank { null }
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"uid\" xml:lang=\"")
                .append(language).append("\">\n")
            append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
            append("<dc:identifier id=\"uid\">").append(escape(identifier?.let { "urn:fb2:$it" } ?: "urn:fb2:${bookTitle.hashCode()}")).append("</dc:identifier>\n")
            append("<dc:title>").append(escape(bookTitle)).append("</dc:title>\n")
            for (author in authors) append("<dc:creator>").append(escape(author)).append("</dc:creator>\n")
            append("<dc:language>").append(language).append("</dc:language>\n")
            append("<meta property=\"dcterms:modified\">2000-01-01T00:00:00Z</meta>\n")
            coverImage?.let { append("<meta name=\"cover\" content=\"").append(itemId(it.file)).append("\"/>\n") }
            append("</metadata>\n<manifest>\n")
            append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
            append("<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>\n")
            if (hasCover) append("<item id=\"cover-page\" href=\"cover.xhtml\" media-type=\"application/xhtml+xml\"/>\n")
            for (part in parts) {
                append("<item id=\"").append(itemId(part.file)).append("\" href=\"").append(part.file).append("\" media-type=\"application/xhtml+xml\"/>\n")
            }
            for (image in images.values) {
                append("<item id=\"").append(itemId(image.file)).append("\" href=\"").append(escapeAttr(image.file))
                    .append("\" media-type=\"").append(image.mediaType).append('"')
                if (image === coverImage) append(" properties=\"cover-image\"")
                append("/>\n")
            }
            append("</manifest>\n<spine>\n")
            if (hasCover) append("<itemref idref=\"cover-page\"/>\n")
            for (part in parts) append("<itemref idref=\"").append(itemId(part.file)).append("\"/>\n")
            append("</spine>\n</package>\n")
        }

        private fun itemId(file: String) = "i-" + file.replace(Regex("[^A-Za-z0-9_-]"), "_")

        private fun imageType(binary: Binary): String? {
            val declared = binary.contentType?.lowercase()?.let { if (it == "image/jpg") "image/jpeg" else it }
            if (declared != null && declared in EXTENSIONS) return declared
            val b = binary.bytes
            return when {
                b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
                b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
                b.size > 6 && String(b, 0, 3, Charsets.ISO_8859_1) == "GIF" -> "image/gif"
                else -> null
            }
        }

        /** A title as plain text for the TOC: lines joined into one, "Chapter 1. The Beginning". */
        private fun plainTitle(title: Node): String {
            val lines = title.elements().filter { it.name != "empty-line" }.map { it.text() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return title.text()
            return lines.reduce { acc, line -> if (acc.last() in ".!?:;…") "$acc $line" else "$acc. $line" }
        }

        private fun textTitle(text: String) = Node("title", emptyMap()).apply { children += Node("p", emptyMap()).apply { children += text } }

        private fun authorName(author: Node): String? {
            val parts = listOf("first-name", "middle-name", "last-name").mapNotNull { author.child(it)?.text()?.ifBlank { null } }
            return parts.joinToString(" ").ifBlank { null } ?: author.child("nickname")?.text()?.ifBlank { null }
        }
    }

    private val BLOCKS = setOf(
        "p", "subtitle", "text-author", "v", "date", "empty-line", "image", "epigraph", "cite", "annotation",
        "poem", "stanza", "table", "title", "section",
    )
    private val LANG = Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*")
    private val EXTENSIONS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/gif" to "gif", "image/svg+xml" to "svg", "image/webp" to "webp")

    /** Text for XHTML: escaped, without characters XML doesn't allow (some FB2 files have them). */
    internal fun escape(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) {
            when {
                c == '&' -> sb.append("&amp;")
                c == '<' -> sb.append("&lt;")
                c == '>' -> sb.append("&gt;")
                c == '\t' || c == '\n' || c == '\r' -> sb.append(c)
                c < ' ' || c == '￾' || c == '￿' -> Unit
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun escapeAttr(s: String) = escape(s).replace("\"", "&quot;")

    private const val CONTAINER = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="$TEXT_DIR/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>
"""

    /**
     * Has to style plain paragraphs too: Readium's own defaults are left out of files that link a
     * stylesheet, and the browser's put a blank line between paragraphs.
     */
    private const val CSS = """p { margin: 0; text-indent: 1.5em; text-align: justify; }
h1, h2, h3, h4, h5, h6 { text-align: center; text-indent: 0; hyphens: none; -webkit-hyphens: none; margin: 1em 0 0.75em; page-break-after: avoid; }
h1.book-title { margin-top: 2em; }
p.subtitle { text-align: center; text-indent: 0; font-weight: bold; margin: 1em 0 0.5em; hyphens: none; -webkit-hyphens: none; }
p.empty-line { text-indent: 0; margin: 0; }
blockquote { margin: 1em 0 1em 1.5em; }
blockquote.epigraph { margin: 1em 0 1.5em 25%; font-style: italic; }
blockquote.epigraph > p:not([class]), blockquote.cite > p:not([class]) { text-indent: 0; margin-bottom: 0.5em; }
p.text-author { text-align: right; text-indent: 0; font-style: italic; font-weight: bold; }
p.date { text-align: right; text-indent: 0; font-style: italic; }
div.poem { margin: 1em 0 1em 2em; }
div.stanza { margin: 0.75em 0; }
div.poem-title { font-weight: bold; margin: 0.5em 0; }
div.poem-title p { text-indent: 0; }
p.v { text-indent: 0; text-align: left; margin: 0; hyphens: none; -webkit-hyphens: none; }
div.image, div.cover { text-align: center; text-indent: 0; margin: 1em 0; }
div.image img { max-width: 100%; }
div.cover { margin: 0; }
div.cover img { width: 100%; height: auto; max-height: 90vh; object-fit: contain; }
img.inline { max-height: 1.2em; vertical-align: middle; }
aside.note { margin: 1em 0; }
p.note-title { text-indent: 0; margin-bottom: 0.25em; }
table { border-collapse: collapse; margin: 1em auto; }
td, th { border: 1px solid; padding: 0.2em 0.4em; text-indent: 0; }
"""
}
