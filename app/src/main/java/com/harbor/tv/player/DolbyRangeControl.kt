package com.harbor.tv.player

import android.util.Log
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * Turns off the compression FFmpeg applies to Dolby tracks (its `drc_scale` option, 1 by default). JNA calls the
 * FFmpeg library that NextLib already ships, so Harbor needs no native code of its own.
 */
object DolbyRangeControl {

    private interface AvUtil : Library {
        @Suppress("FunctionName")
        fun av_opt_set_double(target: Pointer, name: String, value: Double, searchFlags: Int): Int
    }

    private const val SEARCH_CHILDREN = 1

    private val avUtil: AvUtil by lazy { Native.load("avutil", AvUtil::class.java) }

    /** Whether it worked for the last decoder; null before the first. Shown in Nerd Stats. */
    @Volatile
    var lastResult: Boolean? = null
        private set

    /** [decoder] is NextLib's FfmpegAudioDecoder. If this fails the track still plays, only compressed. */
    fun turnOff(decoder: Any) {
        lastResult = try {
            val context = decoder.javaClass.getDeclaredField("nativeContext").apply { isAccessible = true }.getLong(decoder)
            turnOff(context)
        } catch (err: Throwable) { // UnsatisfiedLinkError is an Error
            Log.w("HarborDolbyRange", "Could not turn off Dolby compression", err)
            false
        }
    }

    internal fun turnOff(codecContext: Long): Boolean =
        codecContext != 0L && avUtil.av_opt_set_double(Pointer(codecContext), "drc_scale", 0.0, SEARCH_CHILDREN) >= 0
}
