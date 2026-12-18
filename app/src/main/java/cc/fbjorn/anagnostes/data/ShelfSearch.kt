package cc.fbjorn.anagnostes.data

/**
 * Shelf search: every word of [query] must occur in the book's title or authors, ignoring case
 * (and ё/е). "толстой мир" finds "Война и мир" by Лев Толстой. A blank query matches every book.
 */
fun matchesShelfQuery(title: String, authors: String, query: String): Boolean {
    val words = normalize(query).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val haystack = normalize("$title $authors")
    return words.all { it in haystack }
}

private fun normalize(s: String): String =
    s.lowercase().replace('ё', 'е').replace(Regex("""\s+"""), " ")
