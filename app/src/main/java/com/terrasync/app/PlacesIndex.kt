package com.terrasync.app

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Offline places of the downloaded maps: the category search (Search page chips: restaurants,
 * fuel, mosques, hospitals, pharmacies) and the search by name (every named place, villages
 * and neighbourhoods included). Each region map comes with a places file (maps job,
 * scripts/build_places.py): gzip TSV, one place per line.
 *
 * Pure Kotlin (java.io only) so the reading and the nearest search are covered by JVM tests.
 */
object PlacesIndex {

    /** [chip]: shown as a chip on the Search page; the others are found by name only. */
    enum class Category(val id: String, val chip: Boolean = true) {
        RESTAURANT("restaurant"),
        FUEL("fuel"),
        MOSQUE("mosque"),
        HOSPITAL("hospital"),
        PHARMACY("pharmacy"),
        /** Cities, towns, villages, neighbourhoods. */
        PLACE("place", chip = false),
        /** Any other named place (shop, café, school, office, ...). */
        OTHER("other", chip = false);

        companion object {
            fun fromId(id: String): Category? = entries.firstOrNull { it.id == id }
            val chips: List<Category> get() = entries.filter { it.chip }
        }
    }

    class Place(
        val category: Category,
        val lat: Double,
        val lng: Double,
        /** OpenStreetMap name (local), English, Kurdish, Arabic; any may be empty. */
        val name: String,
        val nameEn: String,
        val nameKu: String,
        val nameAr: String,
        /** What it is, from the map data: "cafe", "supermarket", "village", ... (may be empty). */
        val type: String = ""
    ) {
        /** All its names, simplified for matching what people type ([searchText]). */
        val searchKey: String = searchText(listOf(name, nameEn, nameKu, nameAr).filter { it.isNotEmpty() }.joinToString(" | "))

        /** Name in the map label language, else any name; empty when the place has none. */
        fun displayName(language: MapLabelLanguage): String {
            val preferred = when (language) {
                MapLabelLanguage.ENGLISH -> nameEn
                MapLabelLanguage.KURDISH -> nameKu
                MapLabelLanguage.ARABIC -> nameAr
                else -> name
            }
            return preferred.ifBlank { name.ifBlank { nameEn.ifBlank { nameKu.ifBlank { nameAr } } } }
        }

        /** Stable id for markers and lists. */
        val key: String get() = "${category.id}:${"%.6f".format(java.util.Locale.US, lat)},${"%.6f".format(java.util.Locale.US, lng)}"
    }

    class Found(val place: Place, val metres: Double)

    /** Reads the TSV lines of one places file; bad lines are skipped. */
    fun parse(lines: Sequence<String>): List<Place> {
        val out = ArrayList<Place>()
        for (line in lines) {
            if (line.isEmpty() || line[0] == '#') continue
            val f = line.split('\t')
            if (f.size < 3) continue
            val cat = Category.fromId(f[0]) ?: continue
            val lat = f[1].toDoubleOrNull() ?: continue
            val lng = f[2].toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) continue
            out += Place(
                cat, lat, lng,
                f.getOrElse(3) { "" }.trim(),
                f.getOrElse(4) { "" }.trim(),
                f.getOrElse(5) { "" }.trim(),
                f.getOrElse(6) { "" }.trim(),
                f.getOrElse(7) { "" }.trim()
            )
        }
        return out
    }

    fun readFile(file: File): List<Place> =
        BufferedReader(InputStreamReader(GZIPInputStream(file.inputStream().buffered(64 * 1024)), Charsets.UTF_8)).use {
            parse(it.lineSequence())
        }

    /**
     * Places of [category] nearest to [lat]/[lng], nearest first: up to [limit], within
     * [maxMetres]. When none are that close, the nearest [limit] at any distance.
     */
    fun nearest(
        places: List<Place>,
        category: Category,
        lat: Double,
        lng: Double,
        limit: Int = 30,
        maxMetres: Double = 30_000.0
    ): List<Found> {
        val all = places.asSequence()
            .filter { it.category == category }
            .map { Found(it, metres(lat, lng, it.lat, it.lng)) }
            .sortedBy { it.metres }
            .toList()
        val near = all.filter { it.metres <= maxMetres }.take(limit)
        return near.ifEmpty { all.take(limit) }
    }

    /**
     * Places whose names contain every word typed, best first: a name starting with the
     * text, then a word starting with it, then anywhere; nearer first within each.
     * Names are compared simplified ([searchText]): "saxke" finds "Şaxkê", Arabic and
     * Kurdish spellings of the same letter match.
     */
    fun searchByName(places: List<Place>, query: String, lat: Double?, lng: Double?, limit: Int = 20): List<Found> {
        val q = searchText(query)
        if (q.length < 2) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        data class Hit(val place: Place, val rank: Int, val metres: Double)
        val hits = ArrayList<Hit>()
        for (p in places) {
            val key = p.searchKey
            if (key.isEmpty() || words.any { !key.contains(it) }) continue
            val names = key.split(" | ")
            // Exact names first, then towns/villages/neighbourhoods before shops and the rest.
            val town = p.category == Category.PLACE
            val rank = when {
                names.any { it == q } -> 0
                names.any { it.startsWith(q) } -> if (town) 1 else 2
                names.any { n -> n.split(' ').any { it.startsWith(words[0]) } } -> if (town) 3 else 4
                else -> 5
            }
            val m = if (lat != null && lng != null) metres(lat, lng, p.lat, p.lng) else 0.0
            hits += Hit(p, rank, m)
        }
        return hits.sortedWith(compareBy<Hit>({ it.rank }, { it.metres })).take(limit).map { Found(it.place, it.metres) }
    }

    /**
     * Text simplified for matching: lower case, Latin accents dropped (ş→s, ê→e), Arabic and
     * Kurdish forms of a letter made one (ي/ى/ێ→ی, ك→ک, ه/ە/ة→ه, أ/إ/آ/ئ→ا, ۆ/ؤ→و, ڕ→ر, ڵ→ل),
     * Arabic marks, tatweel and joiners removed, spaces and punctuation as single spaces.
     */
    fun searchText(text: String): String {
        if (text.isEmpty()) return ""
        // ئ first: NFD would split it into ی + hamza (the Kurdish silent carrier is typed as ا).
        val noAccents = java.text.Normalizer.normalize(
            text.lowercase(java.util.Locale.ROOT).replace('ئ', 'ا'), java.text.Normalizer.Form.NFD
        )
        val sb = StringBuilder(noAccents.length)
        var lastSpace = true
        for (ch in noAccents) {
            val c = when (ch) {
                'ي', 'ى', 'ێ', 'ې' -> 'ی'
                'ك' -> 'ک'
                'ە', 'ة', 'ھ' -> 'ه'
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ۆ', 'ؤ', 'ۇ', 'ۊ' -> 'و'
                'ڕ' -> 'ر'
                'ڵ' -> 'ل'
                'ı' -> 'i'
                else -> ch
            }
            when {
                Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> Unit
                c == '\u0640' || c == '\u200C' || c == '\u200D' || c == '\u200F' || c == '\u200E' -> Unit
                c == '|' -> { sb.append('|'); lastSpace = false }
                c.isLetterOrDigit() -> { sb.append(c); lastSpace = false }
                else -> if (!lastSpace) { sb.append(' '); lastSpace = true }
            }
        }
        return sb.toString().trim().replace(" | ", "|").replace("|", " | ")
    }

    fun metres(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    // ---- Loaded places of the downloaded maps (read once, again when a file changes) ----

    @Volatile private var cacheKey = ""
    @Volatile private var cache: List<Place> = emptyList()

    /** All places of these files; cached until a file is added, replaced or removed. Call off the main thread. */
    @Synchronized
    fun load(files: List<File>): List<Place> {
        val key = files.sortedBy { it.path }.joinToString("|") { "${it.path}:${it.length()}:${it.lastModified()}" }
        if (key == cacheKey) return cache
        val out = ArrayList<Place>()
        for (f in files) runCatching { out += readFile(f) }
        cache = out
        cacheKey = key
        return out
    }
}
