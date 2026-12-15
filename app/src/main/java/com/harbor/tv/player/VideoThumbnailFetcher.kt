package com.harbor.tv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.harbor.tv.HarborApplication
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.sources.smb.SmbClientManager
import com.harbor.tv.sources.usb.UsbStorageBrowser
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap

data class VideoThumbRequest(
    val fingerprint: String,
    val uri: String,
    val durationMs: Long = 0L,
)

/**
 * Throttled, disk-cached static video frame extractor supporting SMB, UPnP HTTP, SAF content URIs, and USB files.
 */
class VideoThumbnailFetcher(
    private val app: HarborApplication,
    private val data: VideoThumbRequest,
) : Fetcher {

    companion object {
        private val semaphore = Semaphore(permits = 2)
        private const val EXTRACT_TIMEOUT_NANOS = 8_000_000_000L
        private val failedFingerprints = ConcurrentHashMap.newKeySet<String>()

        private fun cacheFileFor(app: HarborApplication, fingerprint: String): File {
            val safe = fingerprint.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dir = File(app.cacheDir, "video_thumbs")
            if (!dir.exists()) dir.mkdirs()
            return File(dir, "$safe.jpg")
        }
    }

    class ThumbKeyer : Keyer<VideoThumbRequest> {
        override fun key(data: VideoThumbRequest, options: Options): String = "vthumb:${data.fingerprint}"
    }

    class Factory(private val app: HarborApplication) : Fetcher.Factory<VideoThumbRequest> {
        override fun create(data: VideoThumbRequest, options: Options, imageLoader: ImageLoader): Fetcher {
            return VideoThumbnailFetcher(app, data)
        }
    }

    override suspend fun fetch(): FetchResult? {
        if (data.uri.isBlank() || failedFingerprints.contains(data.fingerprint)) return null

        val cacheFile = cacheFileFor(app, data.fingerprint)
        val cached = withContext(Dispatchers.IO) {
            if (cacheFile.exists() && cacheFile.length() > 0L) {
                BitmapFactory.decodeFile(cacheFile.absolutePath)
            } else {
                null
            }
        }
        if (cached != null) {
            return ImageFetchResult(
                image = cached.asImage(),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        }

        var timedOut = false
        val extracted = semaphore.withPermit {
            // Re-check cache in case another request completed while waiting for permit
            val fastHit = withContext(Dispatchers.IO) {
                if (cacheFile.exists() && cacheFile.length() > 0L) {
                    BitmapFactory.decodeFile(cacheFile.absolutePath)
                } else {
                    null
                }
            }
            if (fastHit != null) return@withPermit fastHit

            // Frame extraction blocks and ignores coroutine cancellation, so the SMB reader enforces the deadline
            val deadlineNanos = System.nanoTime() + EXTRACT_TIMEOUT_NANOS
            val result = withContext(Dispatchers.IO) { extractFrameAndCache(cacheFile, deadlineNanos) }
            if (result == null && System.nanoTime() > deadlineNanos) timedOut = true
            result
        }

        if (extracted == null) {
            // Only blacklist real extraction failures while coroutine is still active and not cancelled/timed out
            if (currentCoroutineContext().isActive && !timedOut) {
                if (failedFingerprints.size > 500) failedFingerprints.clear()
                failedFingerprints.add(data.fingerprint)
            }
            return null
        }

        return ImageFetchResult(
            image = extracted.asImage(),
            isSampled = true,
            dataSource = DataSource.NETWORK,
        )
    }

    private suspend fun extractFrameAndCache(cacheFile: File, deadlineNanos: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        var smbDataSource: SmbMediaDataSource? = null
        return try {
            val scheme = Uri.parse(data.uri).scheme.orEmpty().lowercase()
            when (scheme) {
                "smb" -> {
                    val parsed = SmbClientManager.parseSmbUri(data.uri) ?: return null
                    val (sourceId, relPath) = parsed
                    val source = app.database.mediaSourceDao().getById(sourceId) ?: return null
                    smbDataSource = SmbMediaDataSource(app.smbClientManager, source, relPath, deadlineNanos)
                    retriever.setDataSource(smbDataSource)
                }
                "http", "https" -> retriever.setDataSource(data.uri, emptyMap())
                "content" -> retriever.setDataSource(app, Uri.parse(data.uri))
                else -> retriever.setDataSource(UsbStorageBrowser.resolveLocalPath(data.uri))
            }

            val probeUs = if (data.durationMs > 20_000L) {
                minOf(data.durationMs * 100L, 60_000_000L)
            } else {
                5_000_000L
            }
            val bitmap = retriever.getScaledFrameAtTime(
                probeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                480,
                270,
            ) ?: retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                480,
                270,
            ) ?: return null

            val parentDir = cacheFile.parentFile
            if (parentDir != null && !parentDir.exists()) parentDir.mkdirs()
            val tmpFile = File.createTempFile("thumb_", ".tmp", parentDir ?: app.cacheDir)
            runCatching {
                FileOutputStream(tmpFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    out.flush()
                }
                if (tmpFile.exists() && !tmpFile.renameTo(cacheFile)) {
                    tmpFile.copyTo(cacheFile, overwrite = true)
                    tmpFile.delete()
                }
            }.onFailure {
                tmpFile.delete()
            }
            bitmap
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { smbDataSource?.close() }
        }
    }

    private class SmbMediaDataSource(
        private val smbClientManager: SmbClientManager,
        private val source: MediaSourceEntity,
        private val relativePath: String,
        private val deadlineNanos: Long,
    ) : MediaDataSource() {

        private val lock = Any()
        private var session: Session? = null
        private var share: DiskShare? = null
        private var smbFile: SmbFile? = null
        private var totalSize: Long = -1L
        private var closed: Boolean = false

        private fun ensureOpen(): SmbFile? {
            if (closed) return null
            smbFile?.let { return it }
            val smbPath = relativePath.replace('/', '\\').trim('\\')
            try {
                val authSession = smbClientManager.openSession(source)
                session = authSession
                val diskShare = authSession.connectShare(source.shareName) as DiskShare
                share = diskShare
                val file = diskShare.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                )
                smbFile = file
                totalSize = file.fileInformation.standardInformation.endOfFile
                return file
            } catch (t: Throwable) {
                closeHandlesLocked()
                throw t
            }
        }

        private fun closeHandlesLocked() {
            runCatching { smbFile?.close() }
            runCatching { share?.close() }
            runCatching { session?.close() }
            smbFile = null
            share = null
            session = null
        }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size <= 0 || position < 0L) return 0
            // Past the deadline every read reports EOF, so the retriever gives up and frees its permit
            if (System.nanoTime() > deadlineNanos) return -1
            synchronized(lock) {
                val file = runCatching { ensureOpen() }.getOrNull() ?: return -1
                if (totalSize < 0L || position >= totalSize) return -1
                val toRead = minOf(size.toLong(), totalSize - position, 256L * 1024L).toInt()
                if (toRead <= 0) return -1
                val n = runCatching { file.read(buffer, position, offset, toRead) }.getOrDefault(-1)
                return if (n <= 0) -1 else n
            }
        }

        override fun getSize(): Long {
            synchronized(lock) {
                runCatching { ensureOpen() }
                return totalSize
            }
        }

        override fun close() {
            synchronized(lock) {
                closed = true
                closeHandlesLocked()
            }
        }
    }
}
