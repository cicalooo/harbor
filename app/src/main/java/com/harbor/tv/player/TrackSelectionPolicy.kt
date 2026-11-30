package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.TrackRuleOverrideEntity

data class ResolvedTrackRule(
    val audioLanguage: String?,
    val subtitleLanguage: String?,
    val subtitlesDisabled: Boolean,
    val subtitleOffsetMs: Long,
    val audioOffsetMs: Long,
    val activeScopeLabel: String?,
)

/**
 * Computes Media3 track selection defaults and sidecar flags so container flags
 * drive initial audio and forced-only subtitle selection without leaking overrides.
 */
object TrackSelectionPolicy {

    const val AUTO_LANGUAGE = "auto"

    private val FORCED_PATTERN = Regex("""(?i)(?:^|[._\s\-\[\(])forced(?:$|[._\s\-\]\)])""")

    fun showScopeKey(showKey: String?): String? =
        showKey?.trim()?.takeIf { it.isNotBlank() }?.let { "show:$it" }

    fun folderScopeKey(sourceId: String?, parentId: String?): String? =
        sourceId?.trim()?.takeIf { it.isNotBlank() }?.let { "folder:$it:${parentId.orEmpty()}" }

    fun normalizePreferredLanguage(setting: String?): String? {
        val trimmed = setting?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.equals(AUTO_LANGUAGE, ignoreCase = true)) {
            return null
        }
        return trimmed.lowercase()
    }

    fun resolveEffectiveRule(
        fileState: PlaybackStateEntity?,
        showRule: TrackRuleOverrideEntity?,
        folderRule: TrackRuleOverrideEntity?,
        defaultAudioSetting: String?,
        defaultSubtitleSetting: String?,
    ): ResolvedTrackRule {
        val activeScopeLabel = when {
            showRule != null -> "Show Rule"
            folderRule != null -> "Folder Rule"
            else -> null
        }

        val audioLang = normalizePreferredLanguage(showRule?.audioLanguage)
            ?: normalizePreferredLanguage(folderRule?.audioLanguage)
            ?: normalizePreferredLanguage(defaultAudioSetting)

        val subtitlesDisabled = when {
            fileState?.selectedSubtitleTrackId == "OFF" -> true
            fileState?.selectedSubtitleTrackId != null -> false
            showRule?.subtitlesDisabled != null -> showRule.subtitlesDisabled
            folderRule?.subtitlesDisabled != null -> folderRule.subtitlesDisabled
            else -> false
        }

        val subtitleLang = if (subtitlesDisabled) {
            null
        } else {
            normalizePreferredLanguage(showRule?.subtitleLanguage)
                ?: normalizePreferredLanguage(folderRule?.subtitleLanguage)
                ?: normalizePreferredLanguage(defaultSubtitleSetting)
        }

        val subOffset = fileState?.subtitleOffsetMs?.takeIf { it != 0L }
            ?: showRule?.subtitleOffsetMs
            ?: folderRule?.subtitleOffsetMs
            ?: 0L

        val audioOffset = fileState?.audioOffsetMs?.takeIf { it != 0L }
            ?: showRule?.audioOffsetMs
            ?: folderRule?.audioOffsetMs
            ?: 0L

        return ResolvedTrackRule(
            audioLanguage = audioLang,
            subtitleLanguage = subtitleLang,
            subtitlesDisabled = subtitlesDisabled,
            subtitleOffsetMs = subOffset,
            audioOffsetMs = audioOffset,
            activeScopeLabel = activeScopeLabel,
        )
    }

    fun applyDefaults(
        builder: TrackSelectionParameters.Builder,
        audioSetting: String?,
        subtitleSetting: String?,
    ): TrackSelectionParameters.Builder {
        val audioLang = normalizePreferredLanguage(audioSetting)
        val subLang = normalizePreferredLanguage(subtitleSetting)
        return builder
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredAudioLanguage(audioLang)
            .setPreferredTextLanguage(subLang)
            .setSelectUndeterminedTextLanguage(false)
            .setIgnoredTextSelectionFlags(if (subLang == null) C.SELECTION_FLAG_DEFAULT else 0)
    }

    fun applyResolvedDefaults(
        builder: TrackSelectionParameters.Builder,
        rule: ResolvedTrackRule,
    ): TrackSelectionParameters.Builder {
        val configured = applyDefaults(
            builder = builder,
            audioSetting = rule.audioLanguage,
            subtitleSetting = rule.subtitleLanguage,
        )
        if (rule.subtitlesDisabled) {
            configured.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        return configured
    }

    fun sidecarSelectionFlags(label: String, url: String): Int {
        return if (FORCED_PATTERN.containsMatchIn(label) || FORCED_PATTERN.containsMatchIn(url)) {
            C.SELECTION_FLAG_FORCED
        } else {
            0
        }
    }
}
