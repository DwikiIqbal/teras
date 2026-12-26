package id.dwiki.pusatpribadi.ui.layout

/** One section of a screen in the owner's order; hidden ones stay listed so they can be turned back on. */
data class LayoutEntry(val id: String, val visible: Boolean)

/** Sections the owner can show, hide and reorder in Kustomisasi (ids are stored, labels are shown). */
object Sections {
    val RINGKASAN = listOf(
        "hero" to "Kartu geser (pengeluaran / aset)",
        "akses" to "Akses cepat (scan & arsip)",
        "tugas" to "Tugas",
        "target" to "Target",
        "server" to "Server",
        "transaksi" to "Transaksi terakhir",
    )
    val DUIT = listOf(
        "hero" to "Kartu geser (pengeluaran / aset)",
        "kategori" to "Kategori",
        "target" to "Target",
        "investasi" to "Investasi",
        "aset" to "Daftar aset",
        "transaksi" to "Transaksi",
    )
}

/**
 * "transaksi,-target,hero": order kept, "-" = hidden, unknown ids dropped; a section the saved layout does not know
 * yet is shown, placed right after the section that precedes it in [ids] (first if none does).
 */
fun parseLayout(stored: String?, ids: List<String>): List<LayoutEntry> {
    val seen = mutableSetOf<String>()
    val out = stored.orEmpty().split(',').mapNotNull { raw ->
        val t = raw.trim()
        val id = t.removePrefix("-")
        if (id !in ids || !seen.add(id)) null else LayoutEntry(id, !t.startsWith("-"))
    }
    val result = out.toMutableList()
    ids.forEachIndexed { i, id ->
        if (id in seen) return@forEachIndexed
        val prev = ids.take(i).lastOrNull { p -> result.any { it.id == p } }
        val at = if (prev == null) 0 else result.indexOfFirst { it.id == prev } + 1
        result.add(at, LayoutEntry(id, true))
        seen += id
    }
    return result
}

fun serializeLayout(l: List<LayoutEntry>): String = l.joinToString(",") { if (it.visible) it.id else "-${it.id}" }

fun moveSection(l: List<LayoutEntry>, id: String, delta: Int): List<LayoutEntry> {
    val i = l.indexOfFirst { it.id == id }
    val j = i + delta
    if (i < 0 || j !in l.indices) return l
    return l.toMutableList().apply { add(j, removeAt(i)) }
}

fun toggleSection(l: List<LayoutEntry>, id: String): List<LayoutEntry> =
    l.map { if (it.id == id) it.copy(visible = !it.visible) else it }

fun visibleIds(l: List<LayoutEntry>): List<String> = l.filter { it.visible }.map { it.id }
