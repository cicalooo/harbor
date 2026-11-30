package com.harbor.tv.sources.smb

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.harbor.tv.data.db.MediaSourceEntity
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InterruptedIOException
import java.util.EnumSet
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Custom Media3 DataSource for SMB network shares.
 * Pulls 1 MB chunks asynchronously into an adaptive circular RAM ring buffer (up to 32 MB)
 * so 4K HDR streams tolerate Wi-Fi / NAS jitter cleanly without over-allocating for small
 * container index probes.
 */
@UnstableApi
class SmbDataSource(
    private val smbClientManager: SmbClientManager,
    private val sourceLookup: suspend (sourceId: String) -> MediaSourceEntity?,
    private val onNetworkBytesRead: ((Int) -> Unit)? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val smbClientManager: SmbClientManager,
        private val sourceLookup: suspend (sourceId: String) -> MediaSourceEntity?,
        private val onNetworkBytesRead: ((Int) -> Unit)? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            SmbDataSource(smbClientManager, sourceLookup, onNetworkBytesRead)
    }

    companion object {
        const val CHUNK_SIZE = 1 * 1024 * 1024 // 1 MB read chunks
        const val RING_CAPACITY = 32 * 1024 * 1024 // 32 MB max ring buffer
    }

    private var opened: Boolean = false
    private var currentUri: Uri? = null
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var share: DiskShare? = null
    private var smbFile: SmbFile? = null

    private var fileSize: Long = 0L
    private var bytesRemaining: Long = 0L
    private var consumerPos: Long = 0L
    private var eofReached: Boolean = false

    // Ring buffer state guarded by lock
    private val lock = ReentrantLock()
    private val dataAvailable = lock.newCondition()
    private val spaceAvailable = lock.newCondition()
    private var ringBuffer: ByteArray? = null
    private var ringCapacity: Int = RING_CAPACITY
    private var bufferedCount: Int = 0
    private var readIndex: Int = 0
    private var writeIndex: Int = 0

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var prefetchError: Throwable? = null
    private var prefetchThread: Thread? = null

    override fun open(dataSpec: DataSpec): Long {
        this.currentUri = dataSpec.uri
        closed = false
        opened = false
        eofReached = false
        prefetchError = null

        val parsed = SmbClientManager.parseSmbUri(dataSpec.uri.toString())
            ?: throw IOException("Invalid SMB URI: ${dataSpec.uri}")
        val (sourceId, relativePath) = parsed
        val source = runBlocking { sourceLookup(sourceId) }
            ?: throw IOException("SMB source not found: $sourceId")

        transferInitializing(dataSpec)

        try {
            val smbPath = relativePath.replace('/', '\\').trim('\\')
            val smbClient = smbClientManager.createClient()
            this.client = smbClient
            val port = source.port.takeIf { it > 0 } ?: 445
            val conn = smbClient.connect(source.host, port)
            this.connection = conn
            val authSession = conn.authenticate(smbClientManager.buildAuth(source))
            this.session = authSession
            val diskShare = authSession.connectShare(source.shareName) as DiskShare
            this.share = diskShare
            val file = diskShare.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            )
            this.smbFile = file

            fileSize = file.fileInformation.standardInformation.endOfFile
            val startPos = dataSpec.position.coerceAtLeast(0L)
            if (startPos > fileSize) {
                throw IOException("Seek position $startPos beyond EOF $fileSize")
            }

            consumerPos = startPos
            val remaining = fileSize - startPos
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, remaining)
            } else {
                remaining
            }

            // Avoid allocating 32 MB for small container probes (e.g. MKV Cues / MP4 moov)
            ringCapacity = if (bytesRemaining in 1L until RING_CAPACITY.toLong()) {
                maxOf(bytesRemaining, CHUNK_SIZE.toLong()).toInt()
            } else {
                RING_CAPACITY
            }
            ringBuffer = ByteArray(ringCapacity)
            bufferedCount = 0
            readIndex = 0
            writeIndex = 0

            startPrefetchWorker(file, startPos, startPos + bytesRemaining, ringCapacity)
            transferStarted(dataSpec)
            opened = true
            return bytesRemaining
        } catch (t: Throwable) {
            closeResources()
            currentUri = null
            if (t is IOException) throw t
            throw IOException("Failed to open SMB stream: ${t.message}", t)
        }
    }

    private fun startPrefetchWorker(file: SmbFile, startOffset: Long, endOffset: Long, capacity: Int) {
        val worker = Thread({
            val chunk = ByteArray(minOf(CHUNK_SIZE, capacity))
            var fileOffset = startOffset
            try {
                while (!closed && fileOffset < endOffset) {
                    val toRead = minOf(chunk.size.toLong(), endOffset - fileOffset).toInt()
                    val n = file.read(chunk, fileOffset, 0, toRead)
                    if (n <= 0) {
                        lock.withLock {
                            eofReached = true
                            dataAvailable.signalAll()
                        }
                        break
                    }
                    onNetworkBytesRead?.invoke(n)

                    var written = 0
                    while (written < n && !closed) {
                        lock.withLock {
                            while (bufferedCount == capacity && !closed) {
                                spaceAvailable.await()
                            }
                            if (closed) return@withLock

                            val buf = ringBuffer ?: return@withLock
                            val space = capacity - bufferedCount
                            val batch = minOf(space, n - written)
                            val firstPart = minOf(batch, capacity - writeIndex)
                            System.arraycopy(chunk, written, buf, writeIndex, firstPart)
                            val secondPart = batch - firstPart
                            if (secondPart > 0) {
                                System.arraycopy(chunk, written + firstPart, buf, 0, secondPart)
                            }
                            writeIndex = (writeIndex + batch) % capacity
                            bufferedCount += batch
                            written += batch
                            dataAvailable.signalAll()
                        }
                    }
                    fileOffset += n
                }
                lock.withLock {
                    eofReached = true
                    dataAvailable.signalAll()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (t: Throwable) {
                if (!closed) {
                    prefetchError = t
                    lock.withLock { dataAvailable.signalAll() }
                }
            }
        }, "harbor-smb-prefetch")
        worker.isDaemon = true
        prefetchThread = worker
        worker.start()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val toCopyLimit = minOf(length.toLong(), bytesRemaining).toInt()
        var copied = 0

        lock.withLock {
            while (bufferedCount == 0) {
                prefetchError?.let { throw IOException("SMB read failure", it) }
                if (eofReached || closed) return C.RESULT_END_OF_INPUT
                try {
                    dataAvailable.await()
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("SMB read interrupted")
                }
            }

            val buf = ringBuffer ?: return C.RESULT_END_OF_INPUT
            val capacity = ringCapacity
            val available = minOf(bufferedCount, toCopyLimit)
            val firstPart = minOf(available, capacity - readIndex)
            System.arraycopy(buf, readIndex, buffer, offset, firstPart)
            val secondPart = available - firstPart
            if (secondPart > 0) {
                System.arraycopy(buf, 0, buffer, offset + firstPart, secondPart)
            }
            readIndex = (readIndex + available) % capacity
            bufferedCount -= available
            copied = available
            spaceAvailable.signalAll()
        }

        if (copied > 0) {
            consumerPos += copied
            bytesRemaining -= copied
            // Only forward to TransferListener when no direct socket callback is registered
            if (onNetworkBytesRead == null) {
                bytesTransferred(copied)
            }
        }
        return copied
    }

    override fun getUri(): Uri? = currentUri

    private fun closeResources() {
        closed = true
        lock.withLock {
            dataAvailable.signalAll()
            spaceAvailable.signalAll()
        }
        prefetchThread?.interrupt()
        runCatching { prefetchThread?.join(500) }
        prefetchThread = null
        ringBuffer = null

        runCatching { smbFile?.close() }
        runCatching { share?.close() }
        runCatching { session?.close() }
        runCatching { connection?.close() }
        runCatching { client?.close() }
        smbFile = null
        share = null
        session = null
        connection = null
        client = null
    }

    override fun close() {
        closeResources()
        if (opened) {
            opened = false
            transferEnded()
        }
        currentUri = null
    }
}
