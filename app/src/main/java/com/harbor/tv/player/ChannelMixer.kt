package com.harbor.tv.player

import com.harbor.tv.data.settings.AudioOutputProfile
import com.harbor.tv.data.settings.SpeakerLayout
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** What the mixer does. [deviceChannels] is the most the audio device takes, or null when it doesn't say. */
data class MixSettings(
    val profile: AudioOutputProfile = AudioOutputProfile(),
    val deviceChannels: Int? = null,
    val nightMode: Boolean = false,
)

private enum class Speaker { FL, FR, FC, LFE, BL, BR, SL, SR, BC }

/**
 * The order in which decoders deliver channels (FFmpeg and WAV). Six channels carry one surround pair, called the
 * sides here. Android names the seventh channel of its own 6.1 layout differently, so 6.1 never goes out as it is.
 */
private fun speakersIn(channels: Int): List<Speaker>? = when (channels) {
    1 -> listOf(Speaker.FC)
    2 -> listOf(Speaker.FL, Speaker.FR)
    3 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC)
    4 -> listOf(Speaker.FL, Speaker.FR, Speaker.SL, Speaker.SR)
    5 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.SL, Speaker.SR)
    6 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE, Speaker.SL, Speaker.SR)
    7 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE, Speaker.BC, Speaker.SL, Speaker.SR)
    8 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE, Speaker.BL, Speaker.BR, Speaker.SL, Speaker.SR)
    else -> null
}

/** The channel count to send for a track with [input] channels; tracks with more than 7.1 are left alone. */
internal fun outputChannels(input: Int, settings: MixSettings): Int {
    if (speakersIn(input) == null) return input
    settings.profile.layout.channels?.let { return it }
    val natural = if (input == 7) 8 else input
    val limit = settings.deviceChannels
    if (settings.profile.layout == SpeakerLayout.AS_IN_TRACK || limit == null || natural <= limit) return natural
    return when {
        limit >= 6 -> 6
        limit >= 2 -> 2
        else -> 1
    }
}

private const val HALF_POWER = 0.70710677f

/**
 * Gains as [output][input]. Channels the output lacks move to their neighbours at -3 dB, the usual broadcast fold-down.
 * The result is then lowered as a whole until the main channels can't overload the output, because lowering keeps the
 * distance between quiet and loud while a limiter would flatten the loud parts. The bass channel is not counted: it
 * rarely peaks together with the rest, and the limiter catches it when it does.
 */
internal fun mixMatrix(input: Int, output: Int, profile: AudioOutputProfile): Array<FloatArray> {
    val from = requireNotNull(speakersIn(input)) { "$input channels" }
    val to = requireNotNull(speakersIn(output)) { "$output channels" }
    val gains = Array(output) { FloatArray(input) }
    val sidesAndBacks = Speaker.SL in from && Speaker.BL in from

    from.forEachIndexed { i, speaker ->
        fun add(gain: Float, vararg targets: Speaker) = targets.forEach { target ->
            gains[to.indexOf(target)][i] += gain
        }
        val surrounds = Speaker.SL in to
        when {
            output == 1 -> gains[0][i] += when (speaker) {
                Speaker.FC -> 1f
                Speaker.LFE -> 1f
                Speaker.FL, Speaker.FR -> HALF_POWER
                else -> if (sidesAndBacks) 0.5f * HALF_POWER else 0.5f
            }
            input == 1 -> when {
                Speaker.FC !in to -> add(1f, Speaker.FL, Speaker.FR)
                profile.fillSpeakers -> to.forEach { if (it != Speaker.LFE) add(if (it == Speaker.FC) 1f else HALF_POWER, it) }
                else -> add(1f, Speaker.FC)
            }
            else -> when (speaker) {
                Speaker.FL, Speaker.FR -> {
                    val left = speaker == Speaker.FL
                    add(1f, speaker)
                    if (input == 2 && surrounds && profile.fillSpeakers) {
                        add(0.5f, Speaker.FC)
                        add(HALF_POWER, if (left) Speaker.SL else Speaker.SR)
                        if (Speaker.BL in to) add(HALF_POWER, if (left) Speaker.BL else Speaker.BR)
                    }
                }
                Speaker.FC -> if (Speaker.FC in to) add(1f, Speaker.FC) else add(HALF_POWER, Speaker.FL, Speaker.FR)
                Speaker.LFE -> if (Speaker.LFE in to) add(1f, Speaker.LFE) else add(HALF_POWER, Speaker.FL, Speaker.FR)
                Speaker.BC -> when {
                    Speaker.BL in to -> add(HALF_POWER, Speaker.BL, Speaker.BR)
                    surrounds -> add(HALF_POWER, Speaker.SL, Speaker.SR)
                    else -> add(0.5f, Speaker.FL, Speaker.FR)
                }
                Speaker.SL, Speaker.SR, Speaker.BL, Speaker.BR -> {
                    val left = speaker == Speaker.SL || speaker == Speaker.BL
                    when {
                        speaker in to && (sidesAndBacks.not() || Speaker.BL in to) -> {
                            add(1f, speaker)
                            if (!sidesAndBacks && Speaker.BL in to && Speaker.BC !in from && profile.fillSpeakers) {
                                add(HALF_POWER, if (left) Speaker.BL else Speaker.BR)
                            }
                        }
                        // Two pairs into one share its power
                        surrounds -> add(HALF_POWER, if (left) Speaker.SL else Speaker.SR)
                        else -> add(if (sidesAndBacks) 0.5f else HALF_POWER, if (left) Speaker.FL else Speaker.FR)
                    }
                }
            }
        }
    }

    from.forEachIndexed { i, speaker ->
        val gain = when (speaker) {
            Speaker.FC -> if (input == 1) 1f else decibelsToGain(profile.dialogueDb.toFloat())
            Speaker.LFE -> if (profile.bassDb == AudioOutputProfile.BASS_OFF) 0f else decibelsToGain(profile.bassDb.toFloat())
            Speaker.FL, Speaker.FR -> 1f
            else -> decibelsToGain(profile.surroundDb.toFloat())
        }
        gains.forEach { it[i] *= gain }
    }
    val loudest = gains.maxOf { row -> row.indices.sumOf { if (from[it] == Speaker.LFE) 0.0 else abs(row[it]).toDouble() } }.toFloat()
    val scale = decibelsToGain(profile.volumeDb.toFloat()) / max(1f, loudest)
    gains.forEach { row -> row.indices.forEach { row[it] *= scale } }
    return gains
}

private fun decibelsToGain(db: Float) = 10f.pow(db / 20f)

/** Mixes one frame at a time and, when asked, applies Night mode and the peak limiter. Not thread-safe. */
internal class ChannelMixer(private val sampleRate: Int, input: Int, output: Int, settings: MixSettings) {
    private val matrix = mixMatrix(input, output, settings.profile)
    private val untouched = input == output && matrix.withIndex().all { (o, row) ->
        row.withIndex().all { (i, gain) -> gain == if (i == o) 1f else 0f }
    }
    private val nightMode = settings.nightMode

    private val attack = smoothing(5f)
    private val release = smoothing(120f)
    private val fade = 1f / (sampleRate * 0.05f)
    private val limiterRelease = smoothing(100f)

    private var level = 0f
    private var nightAmount = 0f
    private var limiterGain = 1f

    /** True while a frame comes out exactly as it went in, so the caller can copy it. */
    val isTransparent: Boolean get() = untouched && !nightMode && nightAmount == 0f && limiterGain == 1f

    /** Carries on from [other] so that changing a setting during a film doesn't click. */
    fun continueFrom(other: ChannelMixer) {
        level = other.level
        nightAmount = other.nightAmount
        limiterGain = other.limiterGain
    }

    fun mix(frame: FloatArray, out: FloatArray) {
        var peak = 0f
        for (o in matrix.indices) {
            val row = matrix[o]
            var sum = 0f
            for (i in row.indices) sum += row[i] * frame[i]
            out[o] = sum
            peak = max(peak, abs(sum))
        }
        val night = nightGain(peak)
        val target = if (peak * night > CEILING) CEILING / (peak * night) else 1f
        limiterGain = if (target < limiterGain) target else limiterGain + (target - limiterGain) * limiterRelease
        if (limiterGain > 0.9999f) limiterGain = 1f
        val gain = night * limiterGain
        if (gain != 1f) for (o in matrix.indices) out[o] *= gain
    }

    /** One gain for all channels, so that turning down an explosion doesn't pull the sound to one side. */
    private fun nightGain(peak: Float): Float {
        nightAmount = if (nightMode) min(1f, nightAmount + fade) else max(0f, nightAmount - fade)
        if (nightAmount == 0f) {
            level = 0f
            return 1f
        }
        level += (peak - level) * if (peak > level) attack else release
        val over = 20f * ln(max(level, 1e-6f)) / LN_10 - NIGHT_THRESHOLD_DB
        val excess = when {
            over <= -NIGHT_KNEE_DB / 2 -> 0f
            over >= NIGHT_KNEE_DB / 2 -> over
            else -> (over + NIGHT_KNEE_DB / 2).pow(2) / (2 * NIGHT_KNEE_DB)
        }
        return decibelsToGain(nightAmount * (NIGHT_LIFT_DB - excess * (1f - 1f / NIGHT_RATIO)))
    }

    private fun smoothing(milliseconds: Float) = 1f - exp(-1f / (sampleRate * milliseconds / 1000f))

    private companion object {
        const val CEILING = 0.985f
        const val NIGHT_THRESHOLD_DB = -26f
        const val NIGHT_KNEE_DB = 6f
        const val NIGHT_RATIO = 4f
        const val NIGHT_LIFT_DB = 8f
        const val LN_10 = 2.3025851f
    }
}
