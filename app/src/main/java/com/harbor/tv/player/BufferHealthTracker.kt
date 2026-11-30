package com.harbor.tv.player

import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.atomic.AtomicLong

data class BufferHealthSnapshot(
    val currentMbps: Float = 0f,
    val peakMbps: Float = 0f,
    val historyMbps: List<Float> = emptyList(),
)

/**
 * Lock-free Media3 TransferListener accumulating transferred bytes and computing
 * rolling throughput (Mbps) snapshots over a fixed 40-sample history window.
 */
@UnstableApi
class BufferHealthTracker : TransferListener {

    companion object {
        const val MAX_SAMPLES = 40
    }

    private val bytesAccumulator = AtomicLong(0L)
    private val lock = Any()
    private val history = ArrayDeque<Float>(MAX_SAMPLES)
    private var lastSampleMs: Long = 0L

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int,
    ) {
        if (bytesTransferred > 0) {
            bytesAccumulator.addAndGet(bytesTransferred.toLong())
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    /** For JVM unit tests to simulate transferred bytes without constructing fake DataSpecs. */
    internal fun recordBytes(bytes: Long) {
        if (bytes > 0L) {
            bytesAccumulator.addAndGet(bytes)
        }
    }

    fun sample(nowMs: Long = SystemClock.elapsedRealtime()): BufferHealthSnapshot {
        synchronized(lock) {
            if (lastSampleMs == 0L) {
                lastSampleMs = nowMs
                bytesAccumulator.set(0L)
                return BufferHealthSnapshot()
            }
            val elapsedMs = (nowMs - lastSampleMs).coerceAtLeast(1L)
            lastSampleMs = nowMs
            val bytes = bytesAccumulator.getAndSet(0L)
            val mbps = ((bytes * 8.0) / (elapsedMs / 1000.0) / 1_000_000.0).toFloat().coerceAtLeast(0f)
            if (history.size >= MAX_SAMPLES) {
                history.removeFirst()
            }
            history.addLast(mbps)
            val peak = history.maxOrNull() ?: mbps
            return BufferHealthSnapshot(
                currentMbps = mbps,
                peakMbps = peak,
                historyMbps = history.toList(),
            )
        }
    }

    fun reset() {
        synchronized(lock) {
            bytesAccumulator.set(0L)
            lastSampleMs = 0L
            history.clear()
        }
    }
}
