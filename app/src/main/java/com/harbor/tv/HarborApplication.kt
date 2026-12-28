package com.harbor.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.harbor.tv.data.backup.DatabaseBackupManager
import com.harbor.tv.data.db.HarborDatabase
import com.harbor.tv.data.settings.SettingsRepository
import com.harbor.tv.data.sync.BeaconSync
import com.harbor.tv.metadata.TmdbScraper
import com.harbor.tv.player.AudioOutputs
import com.harbor.tv.player.VideoThumbnailFetcher
import com.harbor.tv.sources.SourceRepository
import com.harbor.tv.sources.smb.SmbClientManager
import com.harbor.tv.sources.upnp.ContentDirectoryClient
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient
import com.harbor.tv.sources.usb.UsbStorageBrowser
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class HarborApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    val database: HarborDatabase
        get() = HarborDatabase.getInstance(this)

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(this)
    }

    val audioOutputs: AudioOutputs by lazy {
        AudioOutputs(this)
    }

    val smbClientManager: SmbClientManager by lazy {
        SmbClientManager()
    }

    val ssdpClient: SsdpDiscoveryClient by lazy {
        SsdpDiscoveryClient(context = this, httpClient = okHttpClient)
    }

    val contentDirectoryClient: ContentDirectoryClient by lazy {
        ContentDirectoryClient(httpClient = okHttpClient)
    }

    val usbBrowser: UsbStorageBrowser by lazy {
        UsbStorageBrowser(context = this)
    }

    val sourceRepository: SourceRepository by lazy {
        SourceRepository(
            sourceDao = database.mediaSourceDao(),
            itemDao = database.mediaItemDao(),
            folderDao = database.libraryFolderDao(),
            metadataDao = database.metadataDao(),
            playbackStateDao = database.playbackStateDao(),
            playlistDao = database.playlistDao(),
            excludedDao = database.excludedLibraryItemDao(),
            ssdpClient = ssdpClient,
            contentDirectoryClient = contentDirectoryClient,
            smbClientManager = smbClientManager,
            usbBrowser = usbBrowser,
            databaseProvider = { database },
        )
    }

    val tmdbScraper: TmdbScraper by lazy {
        TmdbScraper(
            metadataDaoProvider = { database.metadataDao() },
            http = okHttpClient,
            language = { settingsRepository.settingsFlow.first().tmdbLanguage },
        )
    }

    val beaconSync: BeaconSync by lazy {
        BeaconSync(databaseProvider = { database }, settings = settingsRepository, http = okHttpClient)
    }

    val backupManager: DatabaseBackupManager by lazy {
        DatabaseBackupManager(context = this, smbClientManager = smbClientManager)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(VideoThumbnailFetcher.ThumbKeyer())
                add(VideoThumbnailFetcher.Factory(this@HarborApplication))
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(512L * 1024L * 1024L)
                    .build()
            }
            .build()
    }
}
