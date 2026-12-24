package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.util.Locale

@UnstableApi
object VideoFormatSanitizer {

    /**
     * Checks whether the codec initialization data matches an ISO/AV1 `av1C`
     * AV1CodecConfigurationRecord (§2.3.1): marker=1, version=1 (0x81),
     * seq_profile in 0..2, reserved zero bits in byte 3, and OBU forbidden bit = 0.
     */
    fun isAv1CodecConfig(initializationData: List<ByteArray>): Boolean {
        val csd0 = initializationData.firstOrNull() ?: return false
        if (csd0.size < 4) return false
        if (csd0[0] != 0x81.toByte()) return false
        val seqProfile = (csd0[1].toInt() and 0xFF) ushr 5
        if (seqProfile !in 0..2) return false
        if ((csd0[3].toInt() and 0xE0) != 0) return false
        if (csd0.size >= 5 && (csd0[4].toInt() and 0x80) != 0) return false
        return true
    }

    /**
     * True when a Dolby Vision track also holds an HDR10 or HDR10+ picture. Full-range PQ is how Media3 recognises
     * AV1 that holds Dolby Vision only, so that doesn't count.
     */
    fun hasHdr10BaseLayer(format: Format): Boolean =
        format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 &&
            format.colorInfo?.colorRange != C.COLOR_RANGE_FULL

    /**
     * Fixes mismatched Dolby Vision extractor metadata (for example Matroska AV1 streams with
     * `dvcC` reporting HEVC profile `dvhe.08.*`) and optionally strips Dolby Vision signalling
     * so playback falls back cleanly to the HDR10/SDR base layer.
     */
    fun sanitize(format: Format, forceDolbyVisionBaseLayer: Boolean = false): Format {
        if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return format

        val codecs = format.codecs.orEmpty()
        val isAv1Stream = isAv1CodecConfig(format.initializationData) ||
            codecs.startsWith("dav1", ignoreCase = true)

        if (forceDolbyVisionBaseLayer) {
            // Dolby Vision Profile 5 (IPT-PQ-C2) has no HDR10/SDR base layer; forcing video/hevc produces corrupt colors.
            if (codecs.startsWith("dvhe.05", ignoreCase = true) ||
                codecs.startsWith("dvh1.05", ignoreCase = true)
            ) {
                return format
            }
            val baseMime = when {
                isAv1Stream -> MimeTypes.VIDEO_AV1
                codecs.startsWith("dvhe", ignoreCase = true) ||
                    codecs.startsWith("dvh1", ignoreCase = true) -> MimeTypes.VIDEO_H265
                codecs.startsWith("dvav", ignoreCase = true) ||
                    codecs.startsWith("dva1", ignoreCase = true) -> MimeTypes.VIDEO_H264
                else -> return format
            }
            val cleanedInitData = when (baseMime) {
                // HEVC uses a single hvcC record in csd-0; drop any trailing dvcC/dvvC box
                MimeTypes.VIDEO_H265 -> if (format.initializationData.size > 1) {
                    format.initializationData.take(1)
                } else {
                    format.initializationData
                }
                // AVC uses [sps, pps]; drop any trailing 24-byte dvcC/dvvC box
                MimeTypes.VIDEO_H264 -> if (format.initializationData.size > 2 && format.initializationData.last().size == 24) {
                    format.initializationData.dropLast(1)
                } else {
                    format.initializationData
                }
                else -> format.initializationData
            }
            return format.buildUpon()
                .setSampleMimeType(baseMime)
                .setCodecs(null)
                .setInitializationData(cleanedInitData)
                .build()
        }

        if (isAv1Stream) {
            val parsedLevel = codecs.split('.').getOrNull(2)?.toIntOrNull()
            val isUhd60OrBelow = (format.width <= 0 || format.width <= 4096) &&
                (format.height <= 0 || format.height <= 2160) &&
                (format.frameRate <= 0f || format.frameRate <= 60.5f)

            val targetLevel = when {
                parsedLevel != null && parsedLevel in 1..9 ->
                    "%02d".format(Locale.US, parsedLevel)
                isUhd60OrBelow -> when {
                    format.frameRate in 1f..24.5f -> "06"
                    format.frameRate in 24.5f..30.5f -> "07"
                    else -> "09"
                }
                parsedLevel != null && parsedLevel in 10..13 ->
                    "%02d".format(Locale.US, parsedLevel)
                else -> "09"
            }

            val normalizedCodecs = "dav1.10.$targetLevel"
            if (format.codecs == normalizedCodecs) return format
            return format.buildUpon()
                .setCodecs(normalizedCodecs)
                .build()
        }

        return format
    }
}
