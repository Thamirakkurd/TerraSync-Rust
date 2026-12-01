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
 * Offline places for the category search (Search page chips): restaurants, fuel, mosques,
 * hospitals, pharmacies. Each downloaded region map comes with a places file (maps job,
 * scripts/build_places.py): gzip TSV, one place per line.
 *
 * Pure Kotlin (java.io only) so the reading and the nearest search are covered by JVM tests.
 */
object PlacesIndex {

    enum class Category(val id: String) {
        RESTAURANT("restaurant"),
        FUEL("fuel"),
        MOSQUE("mosque"),
        HOSPITAL("hospital"),
        PHARMACY("pharmacy");

        companion object {
            fun fromId(id: String): Category? = entries.firstOrNull { it.id == id }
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
        val nameAr: String
    ) {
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
                f.getOrElse(6) { "" }.trim()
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
