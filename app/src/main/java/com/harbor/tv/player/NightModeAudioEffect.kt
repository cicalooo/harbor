package com.harbor.tv.player

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi

/**
 * Late-Night Dynamic Range Compression (Night Mode) effect attached to ExoPlayer's audioSessionId
 * during local PCM decode. Compresses loud peaks while boosting dialogue across all active channels
 * (stereo, 5.1, 7.1), with automatic fallback to LoudnessEnhancer on TV HALs where DynamicsProcessing
 * is unsupported.
 */
@UnstableApi
class NightModeAudioEffect {

    private var dynamicsProcessing: DynamicsProcessing? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var attachedChannelCount: Int = 0
    private var activeEngine: String = ""

    fun update(audioSessionId: Int, enabled: Boolean, channelCount: Int = 2): String {
        if (!enabled || audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) {
            release()
            return ""
        }

        val effectiveChannels = channelCount.coerceIn(1, 8)
        if (attachedSessionId == audioSessionId &&
            attachedChannelCount == effectiveChannels &&
            activeEngine.isNotEmpty()
        ) {
            return activeEngine
        }

        release()

        var dpCandidate: DynamicsProcessing? = null
        val dpAttached = try {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                effectiveChannels,
                false, 0,
                true, 1,
                false, 0,
                true,
            ).apply {
                val mbcBand = DynamicsProcessing.MbcBand(
                    /* enabled = */ true,
                    /* cutoffFrequency = */ 20_000f,
                    /* attackTime = */ 5f,
                    /* releaseTime = */ 120f,
                    /* ratio = */ 4.0f,
                    /* threshold = */ -22f,
                    /* kneeWidth = */ 6f,
                    /* noiseGateThreshold = */ -90f,
                    /* expanderRatio = */ 1f,
                    /* preGain = */ 4f,
                    /* postGain = */ 4f,
                )
                val mbc = DynamicsProcessing.Mbc(
                    /* inUse = */ true,
                    /* enabled = */ true,
                    /* bandCount = */ 1,
                ).apply {
                    setBand(0, mbcBand)
                }
                setMbcAllChannelsTo(mbc)
                val limiter = DynamicsProcessing.Limiter(
                    /* inUse = */ true,
                    /* enabled = */ true,
                    /* linkGroup = */ 0,
                    /* attackTime = */ 2f,
                    /* releaseTime = */ 60f,
                    /* ratio = */ 10f,
                    /* threshold = */ -2f,
                    /* postGain = */ 0f,
                )
                setLimiterAllChannelsTo(limiter)
            }.build()

            dpCandidate = DynamicsProcessing(0, audioSessionId, config)
            dpCandidate.enabled = true
            dpCandidate
        } catch (err: Throwable) {
            runCatching { dpCandidate?.release() }
            Log.w(TAG, "DynamicsProcessing (${effectiveChannels}ch) unavailable on session $audioSessionId (${err.message}); falling back to LoudnessEnhancer")
            null
        }

        if (dpAttached != null) {
            dynamicsProcessing = dpAttached
            attachedSessionId = audioSessionId
            attachedChannelCount = effectiveChannels
            activeEngine = "DynamicsProcessing (${effectiveChannels}ch)"
            return activeEngine
        }

        var leCandidate: LoudnessEnhancer? = null
        val leAttached = try {
            leCandidate = LoudnessEnhancer(audioSessionId)
            leCandidate.setTargetGain(300)
            leCandidate.enabled = true
            leCandidate
        } catch (err: Throwable) {
            runCatching { leCandidate?.release() }
            Log.w(TAG, "LoudnessEnhancer unavailable on session $audioSessionId: ${err.message}")
            null
        }

        if (leAttached != null) {
            loudnessEnhancer = leAttached
            attachedSessionId = audioSessionId
            attachedChannelCount = effectiveChannels
            activeEngine = "Dialogue Boost (LoudnessEnhancer)"
            return activeEngine
        }

        return ""
    }

    fun release() {
        runCatching { dynamicsProcessing?.enabled = false }
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
        runCatching { loudnessEnhancer?.enabled = false }
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
        attachedChannelCount = 0
        activeEngine = ""
    }

    private companion object {
        const val TAG = "HarborNightMode"
    }
}
