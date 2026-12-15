package com.harbor.tv.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameParserTest {

    @Test
    fun parsesBeacon4kDvMovie() {
        val parsed = FilenameParser.parse(
            "Avengers.Endgame.Encore.2026.2160p.DSNP.WEB-DL.DDPA.5.1.DV.HDR.H.265-PiRaTeS.mkv",
        )
        assertFalse(parsed.isEpisode)
        assertEquals("Avengers Endgame Encore", parsed.title)
        assertEquals(2026, parsed.year)
        assertEquals("4K", parsed.resolution)
        assertEquals("HEVC", parsed.videoCodec)
        assertEquals("DD+", parsed.audioCodec)
        assertEquals("DV + HDR", parsed.hdrFormat)
    }

    @Test
    fun parsesBeaconTvEpisode() {
        val parsed = FilenameParser.parse(
            "Dark.Matter.2024.S02E01.A.Quiet.Life.1080p.WEBRip.10Bit.DDP5.1.x265-NeoNoir",
        )
        assertTrue(parsed.isEpisode)
        assertEquals("Dark Matter", parsed.title)
        assertEquals(2024, parsed.year)
        assertEquals(2, parsed.season)
        assertEquals(1, parsed.episode)
        assertEquals("A Quiet Life", parsed.episodeTitle)
        assertEquals("1080p", parsed.resolution)
        assertEquals("HEVC", parsed.videoCodec)
        assertEquals("DD+", parsed.audioCodec)
        assertEquals("dark-matter", parsed.showKey)
    }

    @Test
    fun showKeyKeepsNonLatinTitlesApart() {
        // An ASCII-only key made every non-Latin show "" and dropped it from TV Shows
        assertEquals("進撃の巨人", FilenameParser.parse("進撃の巨人 S01E01.mkv").showKey)
        assertEquals("кухня", FilenameParser.showKeyOf("Кухня"))
        assertEquals("dark-matter", FilenameParser.showKeyOf("Dark Matter!"))
    }

    @Test
    fun parsesMultiEpisodeAndAv1Hdr10Plus() {
        val parsed = FilenameParser.parse(
            "Foundation (2021) - S01E01E02 - The Emperor's Peace 2160p AV1 HDR10+ TrueHD Atmos.mkv",
        )
        assertTrue(parsed.isEpisode)
        assertEquals("Foundation", parsed.title)
        assertEquals(2021, parsed.year)
        assertEquals(1, parsed.season)
        assertEquals(1, parsed.episode)
        assertEquals(2, parsed.endEpisode)
        assertEquals("The Emperor's Peace", parsed.episodeTitle)
        assertEquals("4K", parsed.resolution)
        assertEquals("AV1", parsed.videoCodec)
        assertEquals("TrueHD Atmos", parsed.audioCodec)
        assertEquals("HDR10+", parsed.hdrFormat)
    }

    @Test
    fun parsesCleanMovieName() {
        val parsed = FilenameParser.parse("Dune Part Two (2024).mp4")
        assertFalse(parsed.isEpisode)
        assertEquals("Dune Part Two", parsed.title)
        assertEquals(2024, parsed.year)
    }

    @Test
    fun parsesBeaconMobLandAndJoinedResolutionToken() {
        val ep1 = FilenameParser.parse(
            "MobLand.S02E01.I.Wanna.Be.Your.Dog.1080p.WEBRip.10Bit.DDP5.1.H265-d3g",
        )
        assertTrue(ep1.isEpisode)
        assertEquals("MobLand", ep1.title)
        assertEquals(2, ep1.season)
        assertEquals(1, ep1.episode)
        assertEquals("I Wanna Be Your Dog", ep1.episodeTitle)
        assertEquals("1080p", ep1.resolution)
        assertEquals("HEVC", ep1.videoCodec)
        assertEquals("DD+", ep1.audioCodec)
        assertEquals("mobland", ep1.showKey)

        val ep6 = FilenameParser.parse(
            "MobLand.S02E06.A.Different.Corner.1080pWEBRip.10Bit.DDP5.1.H265-d3g",
        )
        assertTrue(ep6.isEpisode)
        assertEquals("MobLand", ep6.title)
        assertEquals(2, ep6.season)
        assertEquals(6, ep6.episode)
        assertEquals("A Different Corner", ep6.episodeTitle)
        assertEquals("1080p", ep6.resolution)
        assertEquals("HEVC", ep6.videoCodec)
        assertEquals("DD+", ep6.audioCodec)
        assertEquals("mobland", ep6.showKey)
    }

    @Test
    fun parsesNumericEpisodeTitleWithoutFakeMultiEpisodeAndPreservesFutureTitleYears() {
        val mrRobot = FilenameParser.parse("Mr. Robot - S04E07 - 407 Proxy Authentication Required.mkv")
        assertTrue(mrRobot.isEpisode)
        assertEquals("Mr Robot", mrRobot.title)
        assertEquals(4, mrRobot.season)
        assertEquals(7, mrRobot.episode)
        assertEquals(null, mrRobot.endEpisode)
        assertEquals("407 Proxy Authentication Required", mrRobot.episodeTitle)

        val bladeRunner2049 = FilenameParser.parse("Blade.Runner.2049.2160p.UHD.BluRay.HEVC.mkv")
        assertFalse(bladeRunner2049.isEpisode)
        assertEquals("Blade Runner 2049", bladeRunner2049.title)
        assertEquals(null, bladeRunner2049.year)
        assertEquals("4K", bladeRunner2049.resolution)
    }
}
