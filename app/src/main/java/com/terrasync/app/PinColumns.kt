package com.terrasync.app

/**
 * Reads a pin's "columns" (sheet fields kept in its description, plus Folder / Status /
 * Assigned Team / Zone). Shared by the team dispatcher's column filters and the folder map filter.
 * Pure Kotlin: no Android imports.
 */
object PinColumns {

    const val EMPTY = "(Empty)"
    const val FOLDER = "Folder"
    const val STATUS = "Status"
    const val TEAM = "Assigned Team"
    const val ZONE = "Zone"

    private val htmlRowRegex = Regex(
        """<tr\b[^>]*>\s*<t[dh]\b[^>]*>(.*?)</t[dh]>\s*<t[dh]\b[^>]*>(.*?)</t[dh]>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val htmlBrRegex = Regex("""<(?:br\s*/?|/p|/div|/li|/tr)>""", RegexOption.IGNORE_CASE)
    private val spacesRegex = Regex("""\s+""")
    private val zoneTokenRegex = Regex("""\bZone[\s:_\-]*([A-Za-z0-9]+(?:\s+\d+)?)(?=\s*[-,|/]|$)""", RegexOption.IGNORE_CASE)

    private fun cleanHtmlCell(raw: String): String =
        raw.replace(htmlTagRegex, " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(spacesRegex, " ")
            .trim()

    /** All columns of one pin, in a stable order (blank values become [EMPTY]). */
    fun extract(pin: PinItem): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        map[FOLDER] = pin.folderPath.trim().ifBlank { EMPTY }
        map[STATUS] = PinStatus.fromRaw(pin.status).label
        map[TEAM] = pin.assignedTeam.trim().ifBlank { EMPTY }

        if (pin.description.isNotBlank()) {
            val desc = pin.description
            if (desc.contains("<td", ignoreCase = true) || desc.contains("<th", ignoreCase = true)) {
                for (m in htmlRowRegex.findAll(desc)) {
                    val k = cleanHtmlCell(m.groupValues[1]).trimEnd(':', '=').trim()
                    val v = cleanHtmlCell(m.groupValues[2])
                    if (k.isNotEmpty() && k.length <= 40 && !k.startsWith("http", ignoreCase = true)) {
                        map[k] = v.ifBlank { EMPTY }
                    }
                }
            }
            val plain = desc
                .replace(htmlBrRegex, "\n")
                .replace(htmlTagRegex, " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
            for (rawLine in plain.lines()) {
                val line = rawLine.trim()
                val sepIdx = line.indexOf(':').takeIf { it in 1..40 }
                    ?: line.indexOf('=').takeIf { it in 1..40 }
                    ?: continue
                val k = line.substring(0, sepIdx).trim()
                val v = line.substring(sepIdx + 1).trim()
                if (k.isNotEmpty() && !k.startsWith("http", ignoreCase = true) && !map.containsKey(k)) {
                    map[k] = v.ifBlank { EMPTY }
                }
            }
        }

        if (!map.keys.any { it.equals(ZONE, ignoreCase = true) }) {
            val zMatch = zoneTokenRegex.find(pin.name) ?: zoneTokenRegex.find(pin.folderPath)
            if (zMatch != null) {
                val zv = zMatch.groupValues[1].trim()
                if (zv.isNotEmpty()) map[ZONE] = zv
            }
        }
        return map
    }

    private class CachedValue(
        val description: String,
        val name: String,
        val folderPath: String,
        val column: String,
        val value: String
    )

    /** Remembers parsed values per pin, so a status change does not re-read every description. */
    class ValueCache {
        private val byPinId = HashMap<String, CachedValue>()
        fun clear() = byPinId.clear()

        fun valueOf(pin: PinItem, column: String): String {
            when (column) {
                FOLDER -> return pin.folderPath.trim().ifBlank { EMPTY }
                STATUS -> return PinStatus.fromRaw(pin.status).label
                TEAM -> return pin.assignedTeam.trim().ifBlank { EMPTY }
            }
            val c = byPinId[pin.id]
            if (c != null && c.column == column && c.description == pin.description &&
                c.name == pin.name && c.folderPath == pin.folderPath
            ) return c.value
            val v = extract(pin)[column] ?: EMPTY
            byPinId[pin.id] = CachedValue(pin.description, pin.name, pin.folderPath, column, v)
            return v
        }
    }

    /** True when the pin's [column] equals any of [values] (OR, case-insensitive). */
    fun matchesAny(value: String, values: Set<String>): Boolean {
        val v = value.trim().ifBlank { EMPTY }.lowercase()
        return values.any { it.trim().lowercase() == v }
    }
}

/** Show only pins of one folder whose [column] matches any of [values]; other folders are untouched. */
data class FolderColumnFilter(
    val layerId: String,
    val column: String,
    val values: Set<String>
)
