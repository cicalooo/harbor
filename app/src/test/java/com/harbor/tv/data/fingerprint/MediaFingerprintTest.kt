package com.harbor.tv.data.fingerprint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaFingerprintTest {

    @Test
    fun upnpFingerprintIsDeterministicAcrossUrlChanges() {
        val udn = "uuid:8c6625b6-31ad-4aec-82ea-95622a194c82"
        val fp1 = MediaFingerprint.forUpnp(
            serverUdn = udn,
            title = "Avengers.Endgame.Encore.2026.2160p.mkv",
            fileSizeBytes = 19943485111L,
        )
        val fp2 = MediaFingerprint.forUpnp(
            serverUdn = udn.uppercase(),
            title = "Avengers Endgame Encore 2026 2160p",
            fileSizeBytes = 19943485111L,
        )
        assertEquals(fp1, fp2)
        assertEquals(64, fp1.length)
    }

    @Test
    fun upnpFingerprintDiffersWhenFileSizeOrServerChanges() {
        val fp1 = MediaFingerprint.forUpnp("uuid:server-a", "Movie 2024", 1000L)
        val fp2 = MediaFingerprint.forUpnp("uuid:server-a", "Movie 2024", 1001L)
        val fp3 = MediaFingerprint.forUpnp("uuid:server-b", "Movie 2024", 1000L)
        assertNotEquals(fp1, fp2)
        assertNotEquals(fp1, fp3)
    }

    @Test
    fun pathFingerprintNormalizesSlashes() {
        val fp1 = MediaFingerprint.forPath("SMB", "smb:nas:media", "\\Movies\\Dune (2021)\\dune.mkv", 555L)
        val fp2 = MediaFingerprint.forPath("smb", "smb:nas:media", "/movies/dune (2021)/dune.mkv", 555L)
        assertEquals(fp1, fp2)
    }

    @Test
    fun normalizeTitlePreservesNonExtensionSuffixesLike1x01And2024() {
        assertEquals("show 1x01", MediaFingerprint.normalizeTitle("Show.1x01"))
        assertEquals("show 1x02", MediaFingerprint.normalizeTitle("Show.1x02"))
        assertEquals("dune 2024", MediaFingerprint.normalizeTitle("Dune.2024"))
        assertEquals("monsters inc", MediaFingerprint.normalizeTitle("Monsters.Inc"))

        val ep1 = MediaFingerprint.forUpnp("uuid:server-a", "Show.1x01", 0L, objectId = "obj-1")
        val ep2 = MediaFingerprint.forUpnp("uuid:server-a", "Show.1x02", 0L, objectId = "obj-2")
        assertNotEquals(ep1, ep2)
    }
}
