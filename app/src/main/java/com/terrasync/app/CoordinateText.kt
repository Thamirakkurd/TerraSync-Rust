package com.terrasync.app

import java.net.URLDecoder
import java.util.Locale

/**
 * Finds a latitude / longitude inside pasted text, so the search box can show just
 * "36.873244, 42.971315" and offer "Go to coordinates".
 *
 * Understands:
 *  - WhatsApp-style "Latitude: 36.873244" + "Longitude: 42.971315" (also Lat / Lng / Lon, Arabic labels)
 *  - a pair inside any text: "36.873241, 42.971309" or "36.873241 42.971309" (e.g. a TerraSync share message)
 *  - links: TerraSync (?lat=&lng=), Google Maps (@lat,lng and q=lat,lng), geo:lat,lng
 *  - degrees: 36°52'23.7"N 42°58'16.7"E and 36.8732°N 42.9713°E
 *  - Arabic-Indic / Persian digits and the Arabic comma
 *
 * Pure Kotlin (no Android classes) so it is covered by the JVM tests.
 */
object CoordinateText {

    data class Found(val lat: Double, val lng: Double, val name: String? = null) {
        /** The text the search box shows: "36.873244, 42.971315". */
        val formatted: String get() = format(lat, lng)
    }

    fun format(lat: Double, lng: Double): String =
        "${"%.6f".format(Locale.US, lat)}, ${"%.6f".format(Locale.US, lng)}"

    /**
     * [format] for showing on screen: wrapped in an invisible direction isolate (no letters inside, so it reads left to right), so a
     * Kurdish or Arabic screen still shows "lat, lng" and not "lng ,lat". Not for copying.
     */
    fun display(lat: Double, lng: Double): String = "\u2068" + format(lat, lng) + "\u2069"

    private const val NUM = """-?\d{1,3}(?:\.\d+)?"""

    private val LAT_LABEL = Regex("""(?i)(?:\blatitude|\blat|خط العرض)\s*[:=]?\s*($NUM)""")
    private val LNG_LABEL = Regex("""(?i)(?:\blongitude|\blng|\blon|\blong|خط الطول)\s*[:=]?\s*($NUM)""")
    private val LINK_LAT_LNG = Regex("""(?i)[?&](?:lat|latitude)=($NUM)&(?:[a-z]+=[^&]*&)*?(?:lng|lon|long|longitude)=($NUM)""")
    private val AT_PAIR = Regex("""@($NUM),($NUM)""")
    private val QUERY_PAIR = Regex("""(?i)[?&](?:q|ll|query|destination|daddr)=($NUM)(?:,|%2C)\s*($NUM)""")
    private val GEO_PAIR = Regex("""(?i)\bgeo:($NUM),($NUM)""")
    private val PLAIN_PAIR = Regex("""(?<![\d.])(-?\d{1,2}\.\d{3,})\s*[,\s]\s*(-?\d{1,3}\.\d{3,})(?![\d.])""")
    private val DMS_PAIR = Regex(
        """(\d{1,2})\s*°\s*(\d{1,2})\s*['′]\s*(\d{1,2}(?:\.\d+)?)\s*(?:["″]|'')?\s*([NS])[\s,]+""" +
            """(\d{1,3})\s*°\s*(\d{1,2})\s*['′]\s*(\d{1,2}(?:\.\d+)?)\s*(?:["″]|'')?\s*([EW])""",
        RegexOption.IGNORE_CASE
    )
    private val DEG_HEMI_PAIR = Regex(
        """(\d{1,2}(?:\.\d+)?)\s*°?\s*([NS])[\s,]+(\d{1,3}(?:\.\d+)?)\s*°?\s*([EW])""",
        RegexOption.IGNORE_CASE
    )
    private val NAME_PARAM = Regex("""(?i)[?&]name=([^&\s]+)""")
    private val URL_LIKE = Regex("""(?i)(https?://|www\.|geo:)""")

    /** Arabic-Indic / Persian digits → ASCII, Arabic comma / decimal sign → , and . */
    fun normalize(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            append(
                when (ch) {
                    in '٠'..'٩' -> ('0'.code + (ch.code - 0x0660)).toChar()
                    in '۰'..'۹' -> ('0'.code + (ch.code - 0x06F0)).toChar()
                    '،' -> ','
                    '٫' -> '.'
                    ' ', ' ' -> ' '
                    else -> ch
                }
            )
        }
    }

    fun find(raw: String?): Found? {
        if (raw.isNullOrBlank()) return null
        val text = normalize(raw)

        // 1. "Latitude: …" and "Longitude: …" (WhatsApp location text)
        val labLat = LAT_LABEL.find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        val labLng = LNG_LABEL.find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        valid(labLat, labLng)?.let { return it.copy(name = nameFrom(text)) }

        // 2. A plain pair anywhere in the text (TerraSync share message, notes)
        PLAIN_PAIR.find(text)?.let { m ->
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let {
                return it.copy(name = nameFrom(text))
            }
        }

        // 3. Links
        for (re in listOf(LINK_LAT_LNG, AT_PAIR, QUERY_PAIR, GEO_PAIR)) {
            val m = re.find(text) ?: continue
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let {
                return it.copy(name = nameFrom(text))
            }
        }

        // 4. Degrees, minutes, seconds: 36°52'23.7"N 42°58'16.7"E
        DMS_PAIR.find(text)?.let { m ->
            val g = m.groupValues
            val lat = dms(g[1], g[2], g[3], g[4])
            val lng = dms(g[5], g[6], g[7], g[8])
            valid(lat, lng)?.let { return it }
        }

        // 5. Decimal degrees with N/E: 36.8732°N 42.9713°E
        DEG_HEMI_PAIR.find(text)?.let { m ->
            val g = m.groupValues
            val lat = g[1].toDoubleOrNull()?.let { if (g[2].equals("S", true)) -it else it }
            val lng = g[3].toDoubleOrNull()?.let { if (g[4].equals("W", true)) -it else it }
            valid(lat, lng)?.let { return it }
        }
        return null
    }

    private fun dms(d: String, m: String, s: String, hemi: String): Double? {
        val deg = d.toDoubleOrNull() ?: return null
        val min = m.toDoubleOrNull() ?: return null
        val sec = s.toDoubleOrNull() ?: return null
        if (min >= 60 || sec >= 60) return null
        val v = deg + min / 60.0 + sec / 3600.0
        return if (hemi.equals("S", true) || hemi.equals("W", true)) -v else v
    }

    private fun valid(lat: Double?, lng: Double?): Found? {
        if (lat == null || lng == null) return null
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        if (lat == 0.0 && lng == 0.0) return null
        return Found(lat, lng)
    }

    /**
     * A place name, only where the text clearly carries one: the name= of a TerraSync link,
     * or the first line of a TerraSync share message (name line, then the coordinates line).
     */
    private fun nameFrom(text: String): String? {
        NAME_PARAM.find(text)?.groupValues?.get(1)?.let { enc ->
            val decoded = runCatching { URLDecoder.decode(enc.replace("+", "%2B"), "UTF-8") }.getOrNull()
            cleanName(decoded)?.let { return it }
        }
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size >= 2 && PLAIN_PAIR.containsMatchIn(lines[1]) && !PLAIN_PAIR.containsMatchIn(lines[0])) {
            return cleanName(lines[0])
        }
        return null
    }

    private fun cleanName(raw: String?): String? {
        // "📍 T-104 - Ankawa:" -> "T-104 - Ankawa" (emoji, bullets and colons around the name go).
        val s = raw?.trim().orEmpty()
            .trimStart { !it.isLetterOrDigit() }
            .trimEnd { !it.isLetterOrDigit() && it != ')' }
            .trim()
        if (s.isEmpty() || s.length > 80) return null
        if (URL_LIKE.containsMatchIn(s)) return null
        if (LAT_LABEL.containsMatchIn(s) || LNG_LABEL.containsMatchIn(s)) return null
        if (s.none { it.isLetter() }) return null
        return s
    }
}
