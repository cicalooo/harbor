package com.harbor.tv.sources

import android.content.Context
import android.content.ContextWrapper
import com.harbor.tv.data.db.ExcludedLibraryItemDao
import com.harbor.tv.data.db.LibraryFolderDao
import com.harbor.tv.data.db.MediaItemDao
import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaSourceDao
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.MetadataDao
import com.harbor.tv.data.db.MetadataEntity
import com.harbor.tv.data.db.PlaybackStateDao
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.PlaylistDao
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.sources.smb.SmbClientManager
import com.harbor.tv.sources.upnp.ContentDirectoryClient
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient
import com.harbor.tv.sources.usb.UsbStorageBrowser
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.file.Files

class SourceRepositoryBrowseTest {

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> noopProxy(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, _, _ -> null } as T

    @Test
    fun browseFolder_doesNotPersistByDefault_butIndexesWhenPersistTrue() = runTest {
        val tempDir = Files.createTempDirectory("harbor-browse-test").toFile()
        try {
            val videoFile = tempDir.resolve("Blade.Runner.1982.2160p.mkv")
            videoFile.writeBytes(byteArrayOf(1, 2, 3, 4))

            val persistedItems = mutableListOf<MediaItemEntity>()
            val itemDao = Proxy.newProxyInstance(
                MediaItemDao::class.java.classLoader,
                arrayOf(MediaItemDao::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "upsertAll" -> {
                        @Suppress("UNCHECKED_CAST")
                        persistedItems += (args?.get(0) as? List<MediaItemEntity>).orEmpty()
                        Unit
                    }
                    "upsert" -> {
                        (args?.get(0) as? MediaItemEntity)?.let { persistedItems += it }
                        Unit
                    }
                    "getWithDetailsByFingerprint" -> null
                    else -> null
                }
            } as MediaItemDao

            val fakeContext: Context = ContextWrapper(null)

            val sourceDao = Proxy.newProxyInstance(
                MediaSourceDao::class.java.classLoader,
                arrayOf(MediaSourceDao::class.java),
            ) { _, method, _ ->
                if (method.name == "getById") null else null
            } as MediaSourceDao

            val metadataDao = Proxy.newProxyInstance(
                MetadataDao::class.java.classLoader,
                arrayOf(MetadataDao::class.java),
            ) { _, method, args ->
                if (method.name == "getByFingerprint") {
                    MetadataEntity(fingerprint = args[0] as String, title = "Blade Runner")
                } else {
                    null
                }
            } as MetadataDao

            val playbackDao = Proxy.newProxyInstance(
                PlaybackStateDao::class.java.classLoader,
                arrayOf(PlaybackStateDao::class.java),
            ) { _, method, args ->
                if (method.name == "getByFingerprint") {
                    PlaybackStateEntity(fingerprint = args[0] as String, positionMs = 42_000L)
                } else {
                    null
                }
            } as PlaybackStateDao

            val excludedDao = Proxy.newProxyInstance(
                ExcludedLibraryItemDao::class.java.classLoader,
                arrayOf(ExcludedLibraryItemDao::class.java),
            ) { _, method, _ ->
                if (method.name == "getAll") emptyList<com.harbor.tv.data.db.ExcludedLibraryItemEntity>() else null
            } as ExcludedLibraryItemDao

            val okHttp = OkHttpClient()
            val repo = SourceRepository(
                sourceDao = sourceDao,
                itemDao = itemDao,
                folderDao = noopProxy<LibraryFolderDao>(),
                metadataDao = metadataDao,
                playbackStateDao = playbackDao,
                playlistDao = noopProxy<PlaylistDao>(),
                excludedDao = excludedDao,
                ssdpClient = SsdpDiscoveryClient(fakeContext, okHttp),
                contentDirectoryClient = ContentDirectoryClient(okHttp),
                smbClientManager = SmbClientManager(),
                usbBrowser = UsbStorageBrowser(fakeContext),
            )

            val usbSource = MediaSourceEntity(
                id = "usb:test",
                type = SourceType.USB,
                name = "Test Drive",
                baseUrl = tempDir.absolutePath,
            )

            // Casual browse: returns playable video with saved metadata/playback state, zero DB writes
            val casualNodes = repo.browseFolder(usbSource, tempDir.absolutePath, persistToLibrary = false)
            val casualVideo = casualNodes.filterIsInstance<BrowseNode.VideoFile>().single()
            assertEquals("Blade Runner", casualVideo.item.displayTitle)
            assertEquals(42_000L, casualVideo.item.playbackState?.positionMs)
            assertTrue("Casual browse must not write to media_items", persistedItems.isEmpty())

            // Library index browse: persists to media_items
            repo.browseFolder(usbSource, tempDir.absolutePath, persistToLibrary = true)
            assertEquals(1, persistedItems.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
