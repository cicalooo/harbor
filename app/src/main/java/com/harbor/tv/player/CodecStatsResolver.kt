package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import kotlin.math.abs

/**
 * Resolves accurate Codec Nerd-Stats labels (e.g. when a hybrid Dolby Vision stream falls back
 * to a base-layer decoder, carries HDR10+ metadata, or when container frameRate is missing/inaccurate).
 */
@UnstableApi
object CodecStatsResolver {

    const val PASSTHROUGH_LABEL = "Bitstream Passthrough (eARC)"

    /** [outputEncoding] is what the TV really sends out; anything but PCM is decoded by the soundbar or receiver. */
    fun audioDecoderLabel(outputEncoding: Int, decoderName: String): String = when {
        !Util.isEncodingLinearPcm(outputEncoding) -> PASSTHROUGH_LABEL
        decoderName == PASSTHROUGH_LABEL -> ""
        else -> decoderName
    }

    private val STANDARD_RATES = floatArrayOf(
        23.976f, 24.0f, 25.0f, 29.97f, 30.0f, 50.0f, 59.94f, 60.0f,
    )

    fun isDolbyVisionDecoder(decoderName: String): Boolean {
        if (decoderName.isBlank()) return false
        val lower = decoderName.lowercase()
        return lower.contains("dv") || lower.contains("dolby")
    }

    fun isHardwareVideoDecoder(decoderName: String): Boolean {
        if (decoderName.isBlank()) return true
        val lower = decoderName.lowercase()
        return !lower.startsWith("c2.android.") &&
            !lower.startsWith("omx.google.") &&
            !lower.contains("ffmpeg") &&
            !lower.contains("lavc") &&
            !lower.contains("dav1d") &&
            !lower.contains("gav1") &&
            !lower.contains("libvpx") &&
            !lower.contains(".sw.")
    }

    fun resolveVideoCodec(formatMime: String?, decoderName: String): String {
        val raw = formatMime.orEmpty().substringAfter('/')
        if (formatMime == MimeTypes.VIDEO_DOLBY_VISION &&
            decoderName.isNotBlank() &&
            !isDolbyVisionDecoder(decoderName)
        ) {
            val lower = decoderName.lowercase()
            return when {
                lower.contains("av1") || lower.contains("av01") -> "av01"
                lower.contains("hevc") || lower.contains("h265") || lower.contains("265") -> "hevc"
                lower.contains("avc") || lower.contains("h264") || lower.contains("264") -> "avc"
                else -> raw
            }
        }
        return raw
    }

    fun resolveHdrProfile(
        formatMime: String?,
        colorTransfer: Int,
        decoderName: String,
        forceDvBaseLayer: Boolean,
        itemHdrHint: String = "",
    ): String {
        val isDvMime = formatMime.orEmpty().contains("dolby-vision", ignoreCase = true)
        val decoderKnown = decoderName.isNotBlank()
        val decoderIsDv = isDolbyVisionDecoder(decoderName)
        val hasHdr10PlusHint = itemHdrHint.contains("HDR10+", ignoreCase = true)
        val hasDvHint = itemHdrHint.contains("DV", ignoreCase = true) ||
            itemHdrHint.contains("Dolby Vision", ignoreCase = true)

        return when {
            isDvMime && !forceDvBaseLayer && (!decoderKnown || decoderIsDv) -> "Dolby Vision"
            colorTransfer == C.COLOR_TRANSFER_ST2084 -> {
                val baseLabel = if (hasHdr10PlusHint) "HDR10+" else "HDR10 / PQ"
                if (isDvMime || forceDvBaseLayer) "$baseLabel (Base Layer)" else baseLabel
            }
            colorTransfer == C.COLOR_TRANSFER_HLG -> {
                if (isDvMime || forceDvBaseLayer) "HLG (Base Layer)" else "HLG"
            }
            isDvMime && (forceDvBaseLayer || (decoderKnown && !decoderIsDv)) -> "SDR (Base Layer)"
            hasHdr10PlusHint && !forceDvBaseLayer -> "HDR10+"
            hasDvHint && !forceDvBaseLayer && decoderIsDv -> "Dolby Vision"
            else -> ""
        }
    }

    class FrameRateEstimator(
        private val maxSamples: Int = 30,
        private val minSamplesForEstimate: Int = 6,
    ) {
        private val lock = Any()
        private val deltasUs = ArrayDeque<Long>(maxSamples)
        private var lastPtsUs: Long = C.TIME_UNSET

        val sampleCount: Int
            get() = synchronized(lock) { deltasUs.size }

        fun onFrame(presentationTimeUs: Long) {
            if (presentationTimeUs == C.TIME_UNSET || presentationTimeUs < 0L) return
            synchronized(lock) {
                val prev = lastPtsUs
                lastPtsUs = presentationTimeUs
                if (prev == C.TIME_UNSET) return
                val delta = presentationTimeUs - prev
                // Accept valid frame intervals (~5 fps to 200 fps); ignore seek/pause discontinuities
                if (delta in 5_000L..200_000L) {
                    if (deltasUs.size >= maxSamples) {
                        deltasUs.removeFirst()
                    }
                    deltasUs.addLast(delta)
                }
            }
        }

        fun reset() {
            synchronized(lock) {
                deltasUs.clear()
                lastPtsUs = C.TIME_UNSET
            }
        }

        fun estimateFps(): Float {
            val snapshot: List<Long>
            synchronized(lock) {
                if (deltasUs.size < minSamplesForEstimate) return 0f
                snapshot = deltasUs.toList()
            }
            val sorted = snapshot.sorted()
            val trimmed = if (sorted.size >= 8) {
                sorted.subList(1, sorted.size - 1)
            } else {
                sorted
            }
            val avgUs = trimmed.average()
            if (avgUs <= 0.0) return 0f
            val rawFps = (1_000_000.0 / avgUs).toFloat()
            val snapped = STANDARD_RATES.minByOrNull { abs(it - rawFps) }
            return if (snapped != null && abs(snapped - rawFps) <= 0.08f) snapped else rawFps
        }
    }
}
