package com.terrasync.app

import java.util.Locale
import kotlin.math.round

data class DailyFieldReport(
    val whatsappText: String,
    val totalPins: Int = 0,
    val doneCount: Int = 0,
    val issueCount: Int = 0,
    val pendingCount: Int = 0
)

object DailyReportGenerator {

    const val UNMAPPED_DEVICE_LABEL = "Unnamed Device"

    private val UNICODE_WS_REGEX = Regex("[\\s\\u00A0\\u200B\\u200E\\u200F\\uFEFF]+")
    private val NEWLINE_REGEX = Regex("[\\r\\n]+")
    private val DEVICE_ID_REGEX = Regex("#([A-Fa-f0-9]{4,16})")
    private val PAREN_DEVICE_REGEX = Regex("""^(.+?)\s*\(([^)]*#[A-Fa-f0-9]{4,16}[^)]*)\)\s*$""")
    private val RAW_DEVICE_STAMP_REGEX = Regex("""^[^()]*•\s*#[A-Fa-f0-9]{4,16}$|^#[A-Fa-f0-9]{4,16}$""")
    private val RAW_MODEL_ONLY_REGEX = Regex(
        """^(?i)(honor|samsung|xiaomi|redmi|poco|oppo|vivo|realme|huawei|oneplus|google\s+pixel|pixel|iphone|ipad|motorola|nokia|tecno|infinix|sony|lg|asus|lenovo|nothing|sm-[a-z0-9]+|ptp-[a-z0-9]+)\b.*$"""
    )
    private val TEAM_NUMBER_REGEX = Regex("""^(?i)team[\s_-]*(\d+)$""")
    private val TITLE_SEG_SPLIT_REGEX = Regex("""\s+[-–—|]\s+""")
    private val TEAM_GROUP_SEP_REGEX = Regex("""[\s_-]+""")


    fun plural(count: Int, singular: String, pluralForm: String = "${singular}s"): String {
        return "$count ${if (count == 1) singular else pluralForm}"
    }

    fun collapseWhitespace(raw: String): String =
        raw.replace(UNICODE_WS_REGEX, " ").trim()

    fun flattenSingleLine(raw: String): String =
        raw.replace(NEWLINE_REGEX, " ").replace(UNICODE_WS_REGEX, " ").trim()

    fun normalizeTeamDisplayName(raw: String): String {
        val clean = collapseWhitespace(raw)
        if (clean.isEmpty()) return ""
        val teamMatch = TEAM_NUMBER_REGEX.matchEntire(clean)
        if (teamMatch != null) {
            return "Team ${teamMatch.groupValues[1]}"
        }
        return clean.split(" ").joinToString(" ") { word ->
            if (word.isEmpty()) return@joinToString ""
            val hasAscii = word.any { it in 'A'..'Z' || it in 'a'..'z' }
            if (!hasAscii) {
                word
            } else {
                val allUpper = word.all { !it.isLetter() || it.isUpperCase() }
                val allLower = word.all { !it.isLetter() || it.isLowerCase() }
                if (allUpper || allLower) {
                    word.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
                } else {
                    word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                }
            }
        }
    }

    fun teamGroupKey(normalizedDisplay: String): String {
        return collapseWhitespace(normalizedDisplay)
            .lowercase(Locale.ROOT)
            .replace(TEAM_GROUP_SEP_REGEX, " ")
            .trim()
    }

    fun isRawDeviceString(raw: String): Boolean {
        val clean = collapseWhitespace(raw)
        if (clean.isEmpty()) return false
        if (PAREN_DEVICE_REGEX.matches(clean)) return false
        return RAW_DEVICE_STAMP_REGEX.matches(clean) ||
            clean.contains("• #") ||
            RAW_MODEL_ONLY_REGEX.matches(clean)
    }

    /**
     * Builds a lookup from uppercase device ID (e.g. "D3A1" or full 12-char ID) to normalized team/operator name
     * using configured aliases plus all named stamps observed across pins and edit history.
     */
    fun buildDeviceToTeamMap(
        pins: List<PinItem>,
        configuredDeviceAliases: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        configuredDeviceAliases.forEach { (rawId, rawName) ->
            val id = rawId.trim().removePrefix("#").uppercase(Locale.US)
            val name = normalizeTeamDisplayName(rawName)
            if (id.isNotBlank() && name.isNotBlank() && !isRawDeviceString(name)) {
                map[id] = name
                if (id.length > 4) {
                    val shortId = id.takeLast(4)
                    if (!map.containsKey(shortId)) map[shortId] = name
                }
            }
        }

        fun inspectStamp(stamp: String) {
            val clean = collapseWhitespace(stamp)
            val m = PAREN_DEVICE_REGEX.matchEntire(clean) ?: return
            val rawName = m.groupValues[1].trim()
            val inside = m.groupValues[2]
            if (rawName.isBlank() || isRawDeviceString(rawName)) return
            val devId = DEVICE_ID_REGEX.find(inside)?.groupValues?.get(1)?.uppercase(Locale.US) ?: return
            val normName = normalizeTeamDisplayName(rawName)
            if (normName.isNotBlank()) {
                map[devId] = normName
                if (devId.length > 4) {
                    val shortId = devId.takeLast(4)
                    if (!map.containsKey(shortId)) map[shortId] = normName
                }
            }
        }

        for (pin in pins) {
            if (pin.editedBy.isNotBlank()) inspectStamp(pin.editedBy)
            if (pin.editHistory.isNotBlank()) {
                pin.editHistory.lines().forEach { line ->
                    val afterBullet = line.substringAfter("•", "").trim()
                    if (afterBullet.isNotEmpty()) {
                        val op = when {
                            afterBullet.contains("→") -> afterBullet.substringBefore("→").trim()
                            afterBullet.endsWith("edited text", ignoreCase = true) ->
                                afterBullet.dropLast("edited text".length).trim()
                            else -> ""
                        }
                        if (op.isNotBlank()) inspectStamp(op)
                    }
                }
            }
        }
        return map
    }

    fun resolveOperator(
        rawOperator: String,
        deviceToTeam: Map<String, String> = emptyMap(),
        fallbackTeamHint: String? = null
    ): Pair<String, String>? {
        val clean = collapseWhitespace(rawOperator)
        if (clean.isEmpty()) {
            val hint = fallbackTeamHint?.let { normalizeTeamDisplayName(it) }.orEmpty()
            return if (hint.isNotEmpty()) teamGroupKey(hint) to hint else null
        }

        val parenMatch = PAREN_DEVICE_REGEX.matchEntire(clean)
        if (parenMatch != null) {
            val rawName = parenMatch.groupValues[1].trim()
            if (rawName.isNotBlank() && !isRawDeviceString(rawName)) {
                val norm = normalizeTeamDisplayName(rawName)
                return teamGroupKey(norm) to norm
            }
        }

        val devId = DEVICE_ID_REGEX.find(clean)?.groupValues?.get(1)?.uppercase(Locale.US)
        if (devId != null) {
            val mapped = deviceToTeam[devId] ?: if (devId.length > 4) deviceToTeam[devId.takeLast(4)] else null
            if (!mapped.isNullOrBlank()) {
                return teamGroupKey(mapped) to mapped
            }
        }

        if (isRawDeviceString(clean)) {
            val hint = fallbackTeamHint?.let { normalizeTeamDisplayName(it) }.orEmpty()
            if (hint.isNotEmpty()) return teamGroupKey(hint) to hint
            return teamGroupKey(UNMAPPED_DEVICE_LABEL) to UNMAPPED_DEVICE_LABEL
        }

        val stripped = clean.substringBefore(" (").trim().ifBlank { clean }
        if (isRawDeviceString(stripped)) {
            val hint = fallbackTeamHint?.let { normalizeTeamDisplayName(it) }.orEmpty()
            if (hint.isNotEmpty()) return teamGroupKey(hint) to hint
            return teamGroupKey(UNMAPPED_DEVICE_LABEL) to UNMAPPED_DEVICE_LABEL
        }

        val norm = normalizeTeamDisplayName(stripped)
        if (norm.isEmpty()) return null
        return teamGroupKey(norm) to norm
    }

    fun pinDedupKey(pin: PinItem): String {
        val normName = collapseWhitespace(pin.name).lowercase(Locale.ROOT)
        val qLat = round(pin.lat * 100000.0).toLong()
        val qLng = round(pin.lng * 100000.0).toLong()
        return "$normName|$qLat|$qLng"
    }

    fun deduplicatePins(pins: List<PinItem>): List<PinItem> {
        if (pins.size <= 1) return pins
        return RustCoreBridge.deduplicatePins(pins) ?: pins
    }

    fun buildReport(
        folderName: String,
        pins: List<PinItem>,
        isCloudLive: Boolean = true,
        workStartMin: Int? = null,
        workEndMin: Int? = null,
        syncBadgeOverride: String? = null,
        configuredDeviceAliases: Map<String, String> = emptyMap(),
        allKnownPinsForDeviceMap: List<PinItem> = pins,
        words: ReportText = ReportText.ENGLISH
    ): DailyFieldReport {
        val uniquePins = deduplicatePins(pins)
        val dupSkipped = (pins.size - uniquePins.size).coerceAtLeast(0)
        var doneCnt = 0
        var issueCnt = 0
        for (pin in uniquePins) {
            when (PinStatus.fromRaw(pin.status)) {
                PinStatus.DONE -> doneCnt++
                PinStatus.ISSUE -> issueCnt++
                PinStatus.PENDING -> Unit
            }
        }
        val pendingCnt = uniquePins.size - doneCnt - issueCnt
        val text = generateFromUnique(
            folderName = folderName,
            uniquePins = uniquePins,
            dupSkipped = dupSkipped,
            isCloudLive = isCloudLive,
            workStartMin = workStartMin,
            workEndMin = workEndMin,
            syncBadgeOverride = syncBadgeOverride,
            configuredDeviceAliases = configuredDeviceAliases,
            allKnownPinsForDeviceMap = allKnownPinsForDeviceMap,
            words = words
        )
        return DailyFieldReport(
            whatsappText = text,
            totalPins = uniquePins.size,
            doneCount = doneCnt,
            issueCount = issueCnt,
            pendingCount = pendingCnt
        )
    }

    fun generate(
        folderName: String,
        pins: List<PinItem>,
        isCloudLive: Boolean = false,
        workStartMin: Int? = null,
        workEndMin: Int? = null,
        syncBadgeOverride: String? = null,
        configuredDeviceAliases: Map<String, String> = emptyMap(),
        allKnownPinsForDeviceMap: List<PinItem> = pins,
        words: ReportText = ReportText.ENGLISH
    ): String {
        val uniquePins = deduplicatePins(pins)
        val dupSkipped = (pins.size - uniquePins.size).coerceAtLeast(0)
        return generateFromUnique(
            folderName = folderName,
            uniquePins = uniquePins,
            dupSkipped = dupSkipped,
            isCloudLive = isCloudLive,
            workStartMin = workStartMin,
            workEndMin = workEndMin,
            syncBadgeOverride = syncBadgeOverride,
            configuredDeviceAliases = configuredDeviceAliases,
            allKnownPinsForDeviceMap = allKnownPinsForDeviceMap,
            words = words
        )
    }

    private fun generateFromUnique(
        folderName: String,
        uniquePins: List<PinItem>,
        dupSkipped: Int,
        isCloudLive: Boolean = false,
        workStartMin: Int? = null,
        workEndMin: Int? = null,
        syncBadgeOverride: String? = null,
        configuredDeviceAliases: Map<String, String> = emptyMap(),
        allKnownPinsForDeviceMap: List<PinItem> = uniquePins,
        words: ReportText = ReportText.ENGLISH
    ): String {
        val now = TimeFormatters.reportTimestamp(System.currentTimeMillis())
        val syncBadge = syncBadgeOverride ?: if (isCloudLive) words.liveCloud else words.local
        val title = words.reportWords.getOrNull(0)?.ifBlank { null } ?: ReportText.ENGLISH.reportWords[0]
        if (uniquePins.isEmpty()) {
            return buildString {
                appendLine("*${flattenSingleLine(folderName)} — $title*")
                appendLine("_${now} • ${syncBadge}_")
                appendLine()
                appendLine(words.reportWords.getOrNull(1)?.ifBlank { null } ?: ReportText.ENGLISH.reportWords[1])
            }.trim()
        }
        val outsideLine = if (workStartMin != null && workEndMin != null) {
            val lateCount = PinEditHistoryAudit.countOutsideWorkingHours(uniquePins, workStartMin, workEndMin)
            words.outsideHours(PinEditHistoryAudit.formatWindow(workStartMin, workEndMin), lateCount)
        } else ""
        val knownForMap = if (allKnownPinsForDeviceMap.size >= uniquePins.size) allKnownPinsForDeviceMap else uniquePins
        // The Rust core writes the report.
        return RustCoreBridge.buildDailyReportFromUnique(
            folderName = folderName,
            nowStr = now,
            syncBadge = syncBadge,
            dupSkipped = dupSkipped,
            outsideWorkLine = outsideLine,
            configuredDeviceAliases = configuredDeviceAliases,
            knownPinsForDeviceMap = knownForMap,
            uniquePins = uniquePins,
            words = words.reportWords
        ) ?: buildString {
            appendLine("*${flattenSingleLine(folderName)} — $title*")
            appendLine("_${now} • ${syncBadge}_")
            appendLine()
            appendLine(words.failed)
        }.trim()
    }

    fun formatCompactPinLabel(rawName: String): String {
        val clean = flattenSingleLine(rawName)
        if (clean.isEmpty()) return "Pin"
        val segments = clean.split(TITLE_SEG_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (segments.size >= 2) {
            val picked = mutableListOf<String>()
            var accLen = 0
            for (seg in segments) {
                if (picked.size >= 3) break
                if (picked.any { it.equals(seg, ignoreCase = true) }) continue
                val addLen = if (picked.isEmpty()) seg.length else 3 + seg.length
                if (picked.size >= 2 && accLen + addLen > 42) break
                picked.add(seg)
                accLen += addLen
            }
            return truncateClean(picked.joinToString(" / "), 44)
        }
        return truncateClean(clean, 40)
    }

    private fun truncateClean(text: String, maxLen: Int): String {
        val clean = flattenSingleLine(text)
        if (clean.length <= maxLen) return clean
        return clean.take((maxLen - 1).coerceAtLeast(1)).trimEnd() + "…"
    }
}

/**
 * The words of the daily report in the app's language (AppStrings.reportText builds them; tests
 * and callers without a screen use English). [reportWords] go to the Rust report in the order
 * its ReportWords reads them.
 */
data class ReportText(
    val reportWords: List<String>,
    val local: String,
    val liveCloud: String,
    val failed: String,
    val outsideHours: (window: String, count: Int) -> String
) {
    companion object {
        val ENGLISH = ReportText(
            reportWords = listOf(
                "Daily Field Report", "No pins in this scope.", "Summary", "Total Pins",
                "{n} duplicate skipped", "{n} duplicates skipped", "Visited Progress", "Done / Resolved",
                "Done", "Issue", "Pending", "{u} untouched, {t} touched",
                "Done Breakdown", "Issue Breakdown", "Per-Team Activity", "{n} worked",
                "Field Notes / Rework", "+{n} more note", "+{n} more notes", "Completed",
                "Other Issue", "Rework ({s})", "Reverted after Done"
            ),
            local = "Local",
            liveCloud = "Live Cloud",
            failed = "The report could not be built. Please try again.",
            outsideHours = { window, n -> "• ⏰ Outside Working Hours ($window): *$n* ${if (n == 1) "edit" else "edits"}" }
        )
    }
}
