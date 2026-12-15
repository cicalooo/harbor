package com.harbor.tv.metadata

data class ParsedMediaName(
    val title: String,
    val year: Int? = null,
    val isEpisode: Boolean = false,
    val season: Int? = null,
    val episode: Int? = null,
    val endEpisode: Int? = null,
    val episodeTitle: String? = null,
    val resolution: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val hdrFormat: String = "",
) {
    val showKey: String
        get() = if (isEpisode) FilenameParser.showKeyOf(title) else ""
}

object FilenameParser {

    private val extRegex = Regex("""\.(mkv|mp4|m4v|avi|ts|m2ts|webm|mov|mpg|mpeg|wmv|flv)$""", RegexOption.IGNORE_CASE)

    // S02E01, S02E01E02, S02E01-E02, S02E01-02, 2x05
    // Require explicit E or tight hyphen before second episode number so numeric episode titles
    // like "S04E07 - 407 Proxy Authentication Required" are not misparsed as multi-episode ranges.
    private val sxxExxRegex = Regex("""(?i)\bS(\d{1,4})[\s._-]*E(\d{1,3})(?:[\s._-]*-?E(\d{1,3})|-(\d{1,3}))?\b""")
    private val altExxRegex = Regex("""(?i)\b(\d{1,2})x(\d{1,3})\b""")
    private val yearRegex = Regex("""\b(19\d{2}|20\d{2})\b""")
    private const val MIN_RELEASE_YEAR = 1888
    private const val MAX_RELEASE_YEAR = 2035

    private val resRegex = Regex("""(?i)\b(2160p|1080p|1080i|720p|480p)(?=\b|[A-Za-z])|\b(4K|UHD)\b""")
    private val releaseCutoffRegex = Regex(
        """(?i)(?:\b(?:2160p|1080p|1080i|720p|480p)(?=\b|[A-Za-z])|\b(?:4K|UHD|WEB[-_. ]?DL|WEBRip|BluRay|BDRip|BRRip|HDRip|DVDRip|REMUX|H\.?265|x265|HEVC|H\.?264|x264|AV1|VP9|DDPA|DDP|EAC3|AC3|TrueHD|DTS|FLAC|10bit)\b)"""
    )

    private val showKeySeparatorRegex = Regex("""[^\p{L}\p{N}]+""")
    private val trailingDashRegex = Regex("""\s+-\s+$""")
    private val whitespaceRegex = Regex("""\s+""")
    private val av1Regex = Regex("""\bav1\b""")
    private val hevcRegex = Regex("""\b(h\.?265|x265|hevc)\b""")
    private val h264Regex = Regex("""\b(h\.?264|x264|avc)\b""")
    private val vp9Regex = Regex("""\bvp9\b""")
    private val dtsHdRegex = Regex("""\bdts[-_. ]?hd\b""")
    private val dtsRegex = Regex("""\bdts\b""")
    private val ddPlusRegex = Regex("""\b(ddpa|ddp(?=\d|\b)|e-?ac-?3|dd\+)(?=\d|\b|\.)""")
    private val ac3Regex = Regex("""\b(ac-?3|dd5\.1)(?=\d|\b)""")
    private val dvRegex = Regex("""(?i)\b(dv|dovi|dolby[-_. ]?vision)\b""")
    private val hdr10PlusRegex = Regex("""(?i)\bhdr10\+|hdr10plus\b""")
    private val hdrRegex = Regex("""(?i)\b(hdr10|hdr)\b""")

    /** Groups episodes into a show. Keeps letters and digits of any script, so non-Latin titles get a key. */
    fun showKeyOf(title: String): String =
        title.lowercase().replace(showKeySeparatorRegex, "-").trim('-')

    fun parse(rawFilenameOrTitle: String): ParsedMediaName {
        val noExt = rawFilenameOrTitle.trim().replace(extRegex, "")
        val normalized = noExt
            .replace('[', ' ')
            .replace(']', ' ')
            .replace('(', ' ')
            .replace(')', ' ')

        val resolution = detectResolution(noExt)
        val videoCodec = detectVideoCodec(noExt)
        val audioCodec = detectAudioCodec(noExt)
        val hdrFormat = detectHdrFormat(noExt)

        // 1. Check TV episode pattern
        val sMatch = sxxExxRegex.find(normalized)
        val altMatch = if (sMatch == null) altExxRegex.find(normalized) else null
        val epMatch = sMatch ?: altMatch

        if (epMatch != null) {
            val season = epMatch.groupValues[1].toIntOrNull()
            val epStart = epMatch.groupValues[2].toIntOrNull()
            val epEnd = if (sMatch != null) {
                (epMatch.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }
                    ?: epMatch.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() })?.toIntOrNull()
            } else {
                null
            }

            val prefix = normalized.substring(0, epMatch.range.first)
            val suffix = normalized.substring(epMatch.range.last + 1)

            val (showTitle, year) = extractTitleAndYear(prefix)
            val epTitle = extractEpisodeTitle(suffix)

            return ParsedMediaName(
                title = showTitle.ifBlank { cleanTokens(noExt) },
                year = year,
                isEpisode = true,
                season = season,
                episode = epStart,
                endEpisode = epEnd,
                episodeTitle = epTitle,
                resolution = resolution,
                videoCodec = videoCodec,
                audioCodec = audioCodec,
                hdrFormat = hdrFormat,
            )
        }

        // 2. Movie or general video
        val cutoffIdx = releaseCutoffRegex.find(normalized)?.range?.first ?: normalized.length
        val head = normalized.substring(0, cutoffIdx)
        val (movieTitle, year) = extractTitleAndYear(head)
        return ParsedMediaName(
            title = movieTitle.ifBlank { cleanTokens(head).ifBlank { cleanTokens(noExt) } },
            year = year,
            isEpisode = false,
            resolution = resolution,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            hdrFormat = hdrFormat,
        )
    }

    private fun extractTitleAndYear(segment: String): Pair<String, Int?> {
        val cleaned = segment
            .replace('.', ' ')
            .replace('_', ' ')
            .replace(trailingDashRegex, " ")
            .trimStart()
        val yearMatches = yearRegex.findAll(cleaned)
            .filter { match ->
                val y = match.groupValues[1].toIntOrNull()
                y != null && y in MIN_RELEASE_YEAR..MAX_RELEASE_YEAR
            }
            .toList()
        // Pick the last plausible year if not at index 0 (e.g. "2001 A Space Odyssey 1968")
        val chosenYearMatch = yearMatches.lastOrNull { it.range.first > 0 } ?: yearMatches.firstOrNull()
        return if (chosenYearMatch != null && chosenYearMatch.range.first > 0) {
            val titlePart = cleaned.substring(0, chosenYearMatch.range.first)
            val year = chosenYearMatch.groupValues[1].toIntOrNull()
            cleanTokens(titlePart) to year
        } else {
            cleanTokens(cleaned) to null
        }
    }

    private fun extractEpisodeTitle(suffix: String): String? {
        val cutoff = releaseCutoffRegex.find(suffix)?.range?.first ?: suffix.length
        val raw = suffix.substring(0, cutoff)
            .replace('.', ' ')
            .replace('_', ' ')
            .trim(' ', '-', '–')
        val cleaned = cleanTokens(raw)
        return cleaned.takeIf { it.isNotBlank() && it.length >= 2 }
    }

    private fun cleanTokens(raw: String): String {
        return raw.replace('.', ' ')
            .replace('_', ' ')
            .replace(whitespaceRegex, " ")
            .trim(' ', '-', '–', ':')
    }

    private fun detectResolution(text: String): String {
        val m = resRegex.find(text)?.value?.uppercase() ?: return ""
        return when (m) {
            "2160P", "UHD", "4K" -> "4K"
            else -> m.lowercase()
        }
    }

    private fun detectVideoCodec(text: String): String {
        val lower = text.lowercase()
        return when {
            av1Regex.containsMatchIn(lower) -> "AV1"
            hevcRegex.containsMatchIn(lower) -> "HEVC"
            h264Regex.containsMatchIn(lower) -> "H.264"
            vp9Regex.containsMatchIn(lower) -> "VP9"
            else -> ""
        }
    }

    private fun detectAudioCodec(text: String): String {
        val lower = text.lowercase()
        val hasAtmos = lower.contains("atmos")
        return when {
            lower.contains("truehd") -> if (hasAtmos) "TrueHD Atmos" else "TrueHD"
            dtsHdRegex.containsMatchIn(lower) -> "DTS-HD MA"
            dtsRegex.containsMatchIn(lower) -> "DTS"
            ddPlusRegex.containsMatchIn(lower) ->
                if (hasAtmos) "DD+ Atmos" else "DD+"
            ac3Regex.containsMatchIn(lower) -> "AC-3"
            lower.contains("flac") -> "FLAC"
            lower.contains("aac") -> "AAC"
            else -> ""
        }
    }

    private fun detectHdrFormat(text: String): String {
        val hasDv = dvRegex.containsMatchIn(text)
        val hasHdr10Plus = hdr10PlusRegex.containsMatchIn(text)
        val hasHdr = hdrRegex.containsMatchIn(text)
        return when {
            hasDv && hasHdr10Plus -> "DV + HDR10+"
            hasDv && hasHdr -> "DV + HDR"
            hasDv -> "Dolby Vision"
            hasHdr10Plus -> "HDR10+"
            hasHdr -> "HDR10"
            else -> ""
        }
    }
}
