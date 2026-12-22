package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class CodecStatsResolverTest {

    @Test
    fun resolveVideoCodecAndHdr_detectsBaseLayerFallbackOnAv1Decoder() {
        val codec = CodecStatsResolver.resolveVideoCodec(
            formatMime = MimeTypes.VIDEO_DOLBY_VISION,
            decoderName = "c2.mtk.av1.decoder",
        )
        val hdr = CodecStatsResolver.resolveHdrProfile(
            formatMime = MimeTypes.VIDEO_DOLBY_VISION,
            colorTransfer = C.COLOR_TRANSFER_ST2084,
            decoderName = "c2.mtk.av1.decoder",
            forceDvBaseLayer = false,
        )
        assertEquals("av01", codec)
        assertEquals("HDR10 / PQ (Base Layer)", hdr)
    }

    @Test
    fun resolveHdrProfile_reportsDolbyVisionWhenDvDecoderActive() {
        val hdr = CodecStatsResolver.resolveHdrProfile(
            formatMime = MimeTypes.VIDEO_DOLBY_VISION,
            colorTransfer = C.COLOR_TRANSFER_ST2084,
            decoderName = "c2.mtk.dvhe.st.decoder",
            forceDvBaseLayer = false,
        )
        assertEquals("Dolby Vision", hdr)
    }

    @Test
    fun frameRateEstimator_snapsStandardRatesAndIgnoresSeekGaps() {
        val estimator = CodecStatsResolver.FrameRateEstimator()
        var pts = 0L
        // 12 frames at ~23.976 fps (41_708 us interval)
        repeat(12) {
            estimator.onFrame(pts)
            pts += 41_708L
        }
        // Simulate a 5-second forward seek jump (should be ignored)
        pts += 5_000_000L
        repeat(4) {
            estimator.onFrame(pts)
            pts += 41_708L
        }
        assertEquals(23.976f, estimator.estimateFps(), 0.01f)
    }

    @Test
    fun frameRateEstimator_estimates5994AndResetsCleanly() {
        val estimator = CodecStatsResolver.FrameRateEstimator()
        var pts = 1_000_000L
        repeat(10) {
            estimator.onFrame(pts)
            pts += 16_683L
        }
        assertEquals(59.94f, estimator.estimateFps(), 0.01f)

        estimator.reset()
        assertEquals(0f, estimator.estimateFps(), 0.001f)
    }

    @Test
    fun resolveHdrProfile_handlesBlankDecoderAndHdr10PlusHybridHints() {
        assertEquals(false, CodecStatsResolver.isDolbyVisionDecoder(""))
        assertEquals(false, CodecStatsResolver.isHardwareVideoDecoder("ffmpeg-av1"))
        assertEquals(true, CodecStatsResolver.isHardwareVideoDecoder("c2.mtk.av1.decoder"))

        assertEquals(
            "HDR10+ (Base Layer)",
            CodecStatsResolver.resolveHdrProfile(
                formatMime = MimeTypes.VIDEO_DOLBY_VISION,
                colorTransfer = C.COLOR_TRANSFER_ST2084,
                decoderName = "c2.mtk.av1.decoder",
                forceDvBaseLayer = true,
                itemHdrHint = "DV + HDR10+",
            ),
        )
        assertEquals(
            "HDR10+",
            CodecStatsResolver.resolveHdrProfile(
                formatMime = MimeTypes.VIDEO_H265,
                colorTransfer = C.COLOR_TRANSFER_ST2084,
                decoderName = "c2.mtk.hevc.decoder",
                forceDvBaseLayer = false,
                itemHdrHint = "HDR10+",
            ),
        )
    }

    @Test
    fun audioDecoderLabel_followsWhatTheTvSendsOut() {
        val passthrough = CodecStatsResolver.PASSTHROUGH_LABEL
        assertEquals(passthrough, CodecStatsResolver.audioDecoderLabel(C.ENCODING_E_AC3, ""))
        assertEquals(passthrough, CodecStatsResolver.audioDecoderLabel(C.ENCODING_DOLBY_TRUEHD, "ffmpeg-truehd"))
        assertEquals("ffmpeg-truehd", CodecStatsResolver.audioDecoderLabel(C.ENCODING_PCM_16BIT, "ffmpeg-truehd"))
        assertEquals("", CodecStatsResolver.audioDecoderLabel(C.ENCODING_PCM_FLOAT, passthrough))
    }
}
