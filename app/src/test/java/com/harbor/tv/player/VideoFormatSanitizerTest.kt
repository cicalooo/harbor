package com.harbor.tv.player

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFormatSanitizerTest {

    // Actual av1C CSD captured from MediaCodec configure log on TCL C8K
    private val sampleAv1Csd = byteArrayOf(
        0x81.toByte(), 0x0c, 0x4e, 0x00, 0x0a, 0x0f, 0x00, 0x00,
        0x00, 0x62, 0xef.toByte(), 0xbf.toByte(), 0xe1.toByte(), 0xbc.toByte(), 0x02, 0x19,
        0xd0.toByte(), 0x91.toByte(), 0x00, 0x94.toByte(), 0x40,
    )

    private val minimalAv1Csd = byteArrayOf(0x81.toByte(), 0x0c, 0x4e, 0x00)
    private val hevcHvccCsd = byteArrayOf(0x01, 0x01, 0x60, 0x00, 0x00, 0x03)
    private val avcAvccCsd = byteArrayOf(0x01, 0x64, 0x00, 0x28, 0xff.toByte())
    private val annexBCsd = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x40)

    private val hdr10Color = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .setColorTransfer(C.COLOR_TRANSFER_ST2084)
        .setLumaBitdepth(10)
        .setChromaBitdepth(10)
        .build()

    @Test
    fun isAv1CodecConfig_detectsValidAv1CAndRejectsHevcAvcAnnexB() {
        assertTrue(VideoFormatSanitizer.isAv1CodecConfig(listOf(sampleAv1Csd)))
        assertTrue(VideoFormatSanitizer.isAv1CodecConfig(listOf(minimalAv1Csd)))

        assertFalse(VideoFormatSanitizer.isAv1CodecConfig(listOf(hevcHvccCsd)))
        assertFalse(VideoFormatSanitizer.isAv1CodecConfig(listOf(avcAvccCsd)))
        assertFalse(VideoFormatSanitizer.isAv1CodecConfig(listOf(annexBCsd)))
        assertFalse(VideoFormatSanitizer.isAv1CodecConfig(listOf(byteArrayOf(0x81.toByte(), 0x0c, 0x4e))))
        assertFalse(VideoFormatSanitizer.isAv1CodecConfig(emptyList()))
    }

    @Test
    fun sanitize_rewritesMismatchedDvheOnAv1UhdStreamToDav1Profile10() {
        val input = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.08.10")
            .setWidth(3840)
            .setHeight(2160)
            .setColorInfo(hdr10Color)
            .setInitializationData(listOf(sampleAv1Csd))
            .build()

        val out = VideoFormatSanitizer.sanitize(input)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, out.sampleMimeType)
        assertEquals("dav1.10.09", out.codecs)
        assertEquals(hdr10Color, out.colorInfo)
        assertEquals(listOf(sampleAv1Csd), out.initializationData)
    }

    @Test
    fun sanitize_usesFrameRateForAv1LevelWhenClampingAboveLevel09() {
        val input24 = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.08.10")
            .setWidth(3840)
            .setHeight(2160)
            .setFrameRate(23.976f)
            .setInitializationData(listOf(sampleAv1Csd))
            .build()
        assertEquals("dav1.10.06", VideoFormatSanitizer.sanitize(input24).codecs)

        val input24Explicit = input24.buildUpon().setCodecs("dvhe.08.06").setFrameRate(24f).build()
        assertEquals("dav1.10.06", VideoFormatSanitizer.sanitize(input24Explicit).codecs)
    }

    @Test
    fun sanitize_keepsValidDav106UnchangedAndHandles4KVs8KLevels() {
        val validDav1 = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dav1.10.06")
            .setWidth(3840)
            .setHeight(2160)
            .setFrameRate(23.976f)
            .setInitializationData(listOf(sampleAv1Csd))
            .build()
        assertSame(validDav1, VideoFormatSanitizer.sanitize(validDav1))

        val level10At4k = validDav1.buildUpon()
            .setCodecs("dav1.10.10")
            .setFrameRate(60f)
            .build()
        assertEquals("dav1.10.09", VideoFormatSanitizer.sanitize(level10At4k).codecs)

        val level10At8k = validDav1.buildUpon()
            .setCodecs("dav1.10.10")
            .setWidth(7680)
            .setHeight(4320)
            .setFrameRate(30f)
            .build()
        assertSame(level10At8k, VideoFormatSanitizer.sanitize(level10At8k))
    }

    @Test
    fun sanitize_leavesGenuineHevcDvUnchangedWhenNotForcingBaseLayer() {
        val hevcDv = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.08.06")
            .setWidth(3840)
            .setHeight(2160)
            .setInitializationData(listOf(hevcHvccCsd))
            .build()
        assertSame(hevcDv, VideoFormatSanitizer.sanitize(hevcDv, forceDolbyVisionBaseLayer = false))
    }

    @Test
    fun sanitize_forcesBaseLayerForAllDolbyVisionCodecsWhenEnabled() {
        val av1Dv = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.08.10")
            .setWidth(3840)
            .setHeight(2160)
            .setColorInfo(hdr10Color)
            .setInitializationData(listOf(sampleAv1Csd))
            .build()
        val av1Base = VideoFormatSanitizer.sanitize(av1Dv, forceDolbyVisionBaseLayer = true)
        assertEquals(MimeTypes.VIDEO_AV1, av1Base.sampleMimeType)
        assertNull(av1Base.codecs)
        assertEquals(hdr10Color, av1Base.colorInfo)
        assertEquals(listOf(sampleAv1Csd), av1Base.initializationData)

        val dav1Base = VideoFormatSanitizer.sanitize(
            av1Dv.buildUpon().setCodecs("dav1.10.09").build(),
            forceDolbyVisionBaseLayer = true,
        )
        assertEquals(MimeTypes.VIDEO_AV1, dav1Base.sampleMimeType)
        assertNull(dav1Base.codecs)

        val hevcDv = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.08.06")
            .setInitializationData(listOf(hevcHvccCsd))
            .build()
        val hevcBase = VideoFormatSanitizer.sanitize(hevcDv, forceDolbyVisionBaseLayer = true)
        assertEquals(MimeTypes.VIDEO_H265, hevcBase.sampleMimeType)
        assertNull(hevcBase.codecs)

        val avcDv = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvav.09.05")
            .setInitializationData(listOf(avcAvccCsd))
            .build()
        val avcBase = VideoFormatSanitizer.sanitize(avcDv, forceDolbyVisionBaseLayer = true)
        assertEquals(MimeTypes.VIDEO_H264, avcBase.sampleMimeType)
        assertNull(avcBase.codecs)

        val plainAv1 = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_AV1)
            .setInitializationData(listOf(sampleAv1Csd))
            .build()
        assertSame(plainAv1, VideoFormatSanitizer.sanitize(plainAv1, forceDolbyVisionBaseLayer = true))
    }

    @Test
    fun hasHdr10BaseLayer_onlyForFilesThatHoldBoth() {
        fun dv(color: ColorInfo?) =
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setColorInfo(color).build()

        assertTrue(VideoFormatSanitizer.hasHdr10BaseLayer(dv(hdr10Color)))
        // Dolby Vision over HLG or SDR, AV1 with Dolby Vision only (full range), and no colour details
        val hlg = hdr10Color.buildUpon().setColorTransfer(C.COLOR_TRANSFER_HLG).build()
        val sdr = hdr10Color.buildUpon().setColorTransfer(C.COLOR_TRANSFER_SDR).build()
        val dvOnlyAv1 = hdr10Color.buildUpon().setColorRange(C.COLOR_RANGE_FULL).build()
        for (color in listOf(hlg, sdr, dvOnlyAv1, null)) {
            assertFalse(VideoFormatSanitizer.hasHdr10BaseLayer(dv(color)))
        }
    }
}
