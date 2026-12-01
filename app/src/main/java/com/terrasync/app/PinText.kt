package com.terrasync.app

/**
 * Pin names as people should read them. Some KML files carry names with escaped characters
 * that were never turned back ("MTR-12971 &amp; P" instead of "MTR-12971 & P"), for example
 * inside CDATA or escaped twice. Applied where pins are read in (import, local store, cloud).
 */
object PinText {
    private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|amp|lt|gt|quot|apos|nbsp);")

    fun cleanName(raw: String): String {
        if (raw.indexOf('&') < 0) return raw
        var s = raw
        // Twice, for names escaped twice ("&amp;amp;").
        repeat(2) {
            if (s.indexOf('&') < 0) return s
            s = ENTITY.replace(s) { m ->
                val e = m.groupValues[1]
                when {
                    e == "amp" -> "&"
                    e == "lt" -> "<"
                    e == "gt" -> ">"
                    e == "quot" -> "\""
                    e == "apos" -> "'"
                    e == "nbsp" -> " "
                    e.startsWith("#x") || e.startsWith("#X") ->
                        e.substring(2).toIntOrNull(16)?.takeIf { Character.isValidCodePoint(it) }
                            ?.let { String(Character.toChars(it)) } ?: m.value
                    else -> e.substring(1).toIntOrNull()?.takeIf { Character.isValidCodePoint(it) }
                        ?.let { String(Character.toChars(it)) } ?: m.value
                }
            }
        }
        return s
    }

    private val LABEL_SPLIT = Regex("""\s+[-–—]\s+""")

    /**
     * Map label on two lines: the first code big, the rest under it.
     * "EA1495613 - E118306 - 43038280954" → ("EA1495613", "E118306 - 43038280954").
     * A name without " - " stays on one line (second part null).
     */
    fun labelLines(name: String): Pair<String, String?> {
        val n = name.trim()
        val m = LABEL_SPLIT.find(n) ?: return n to null
        val first = n.substring(0, m.range.first).trim()
        val rest = n.substring(m.range.last + 1).trim()
        if (first.isEmpty() || rest.isEmpty()) return n to null
        return first to rest
    }
}
