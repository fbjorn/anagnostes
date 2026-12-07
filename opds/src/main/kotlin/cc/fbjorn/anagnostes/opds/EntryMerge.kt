package cc.fbjorn.anagnostes.opds

/**
 * Atom requires unique entry ids, but real catalogs break this: search results often list the
 * same book twice (e.g. matched by title and by author), and some servers reuse one id for
 * different entries. UI lists need unique keys, so:
 *  - an exact repeat of an entry already present is dropped;
 *  - a different entry with a taken id gets a suffixed id (`id#2`, `id#3`, …).
 */
fun mergeEntries(existing: List<OpdsEntry>, incoming: List<OpdsEntry>): List<OpdsEntry> {
    val byId = HashMap<String, MutableList<OpdsEntry>>()
    val usedIds = HashSet<String>()
    existing.forEach { e ->
        usedIds += e.id
        byId.getOrPut(originalId(e.id)) { mutableListOf() } += e
    }
    val result = ArrayList<OpdsEntry>(existing.size + incoming.size)
    result += existing
    for (entry in incoming) {
        val sameId = byId.getOrPut(entry.id) { mutableListOf() }
        if (sameId.any { it.copy(id = entry.id) == entry }) continue
        var id = entry.id
        var n = 2
        while (id in usedIds) id = "${entry.id}#${n++}"
        val unique = if (id == entry.id) entry else entry.copy(id = id)
        usedIds += id
        sameId += unique
        result += unique
    }
    return result
}

private fun originalId(id: String): String {
    val hash = id.lastIndexOf('#')
    return if (hash > 0 && id.substring(hash + 1).toIntOrNull() != null) id.substring(0, hash) else id
}
