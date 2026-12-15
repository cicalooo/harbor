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
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import java.lang.reflect.WildcardType
import java.nio.file.Files
import kotlin.coroutines.Continuation

class SourceRepositoryBrowseTest {

    /** Kotlin suspend funs return Object to Java; their real type is the Continuation parameter's. */
    private fun returnsList(method: Method): Boolean {
        if (List::class.java.isAssignableFrom(method.returnType)) return true
        val continuation = method.genericParameterTypes.lastOrNull() as? ParameterizedType ?: return false
        if (continuation.rawType != Continuation::class.java) return false
        val arg = continuation.actualTypeArguments[0]
        val type = (arg as? WildcardType)?.lowerBounds?.firstOrNull() ?: arg
        return ((type as? ParameterizedType)?.rawType ?: type) == List::class.java
    }

    /** Unhandled DAO calls: empty list for list queries (real Room never returns null there), else null. */
    private fun defaultAnswer(method: Method): Any? = if (returnsList(method)) emptyList<Any>() else null

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> noopProxy(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ -> defaultAnswer(method) } as T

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
                    else -> defaultAnswer(method)
                }
            } as MediaItemDao

            val fakeContext: Context = ContextWrapper(null)

            val sourceDao = Proxy.newProxyInstance(
                MediaSourceDao::class.java.classLoader,
                arrayOf(MediaSourceDao::class.java),
            ) { _, method, _ -> defaultAnswer(method) } as MediaSourceDao

            val metadataDao = Proxy.newProxyInstance(
                MetadataDao::class.java.classLoader,
                arrayOf(MetadataDao::class.java),
            ) { _, method, args ->
                if (method.name == "getByFingerprints") {
                    (args[0] as List<*>).map { MetadataEntity(fingerprint = it as String, title = "Blade Runner") }
                } else {
                    defaultAnswer(method)
                }
            } as MetadataDao

            val playbackDao = Proxy.newProxyInstance(
                PlaybackStateDao::class.java.classLoader,
                arrayOf(PlaybackStateDao::class.java),
            ) { _, method, args ->
                if (method.name == "getByFingerprints") {
                    (args[0] as List<*>).map { PlaybackStateEntity(fingerprint = it as String, positionMs = 42_000L) }
                } else {
                    defaultAnswer(method)
                }
            } as PlaybackStateDao

            val excludedDao = Proxy.newProxyInstance(
                ExcludedLibraryItemDao::class.java.classLoader,
                arrayOf(ExcludedLibraryItemDao::class.java),
            ) { _, method, _ -> defaultAnswer(method) } as ExcludedLibraryItemDao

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
