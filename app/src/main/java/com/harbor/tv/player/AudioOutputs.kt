package com.harbor.tv.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.harbor.tv.data.settings.AudioOutputKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One way out for sound: a device Android lists, or an output the TV has but doesn't list ([device] is null then). */
data class AudioOutput(
    val kind: AudioOutputKind,
    /** The most channels it takes as PCM, or null when it doesn't say. */
    val maxChannels: Int?,
    /** Where the TV sends sound by itself. */
    val isDefault: Boolean,
    val device: AudioDeviceInfo? = null,
)

/**
 * The output to mix for. Many TVs don't list optical or ARC, or only mirror their speakers to them, so a built-in
 * output that was chosen keeps its mix either way, and the TV's own setting decides where the sound goes. USB is
 * always listed: when it's missing it's unplugged, and Harbor follows the TV until it is back.
 */
fun List<AudioOutput>.resolve(chosen: AudioOutputKind): AudioOutput {
    val default = firstOrNull { it.isDefault }
    if (chosen == AudioOutputKind.AUTO) return default ?: UNKNOWN
    if (default?.kind == chosen) return default
    return firstOrNull { it.kind == chosen }
        ?: if (chosen == AudioOutputKind.USB) default ?: UNKNOWN else AudioOutput(chosen, maxChannels(chosen, emptyList()), isDefault = false)
}

private val UNKNOWN = AudioOutput(AudioOutputKind.TV_SPEAKERS, maxChannels = null, isDefault = true)

/** What the Audio Output row shows for the choice and the output it led to. */
fun audioOutputText(chosen: AudioOutputKind, output: AudioOutput): String = when {
    chosen == AudioOutputKind.AUTO -> "Automatic (${output.kind.label})"
    output.kind != chosen -> "${chosen.label} (not connected)"
    else -> chosen.label
}

fun audioOutputHelp(chosen: AudioOutputKind, output: AudioOutput): String = when {
    output.kind != chosen && chosen != AudioOutputKind.AUTO -> "It isn't connected, so Harbor follows the TV until it is."
    chosen != AudioOutputKind.AUTO && output.device == null ->
        "${chosen.help} This TV doesn't list it for apps, so choose it in the TV's sound settings too. Harbor mixes for it either way."
    else -> chosen.help
}

/** Watches the audio devices connected to the TV. */
class AudioOutputs(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _devices = MutableStateFlow(read())
    val devices: StateFlow<List<AudioOutput>> = _devices.asStateFlow()

    init {
        audioManager.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
            },
            Handler(Looper.getMainLooper()),
        )
    }

    /** Android doesn't say when the TV's own output setting changes, so this is also called as playback starts. */
    fun refresh() {
        _devices.value = read()
    }

    private fun read(): List<AudioOutput> = runCatching {
        val connected = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in KINDS }
            .sortedBy { KINDS.keys.indexOf(it.type) }
        val default = defaultDevice(connected)
        connected.map { device ->
            val kind = KINDS.getValue(device.type)
            AudioOutput(kind, maxChannels(kind, channelCounts(device)), isDefault = device.id == default?.id, device = device)
        }
    }.getOrDefault(emptyList())

    private fun defaultDevice(connected: List<AudioDeviceInfo>): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= 33) {
            val movie = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()
            val routed = runCatching { audioManager.getAudioDevicesForAttributes(movie) }.getOrDefault(emptyList())
            routed.firstNotNullOfOrNull { r -> connected.firstOrNull { it.id == r.id } }?.let { return it }
        }
        return connected.firstOrNull()
    }

    private fun channelCounts(device: AudioDeviceInfo): List<Int> =
        device.channelCounts.toList() +
            device.channelMasks.filter { it != AudioFormat.CHANNEL_INVALID }.map { Integer.bitCount(it) }
}

/** Android's device types, in the order it usually prefers them. */
private val KINDS: Map<Int, AudioOutputKind> = linkedMapOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to AudioOutputKind.OTHER,
    AudioDeviceInfo.TYPE_BLE_HEADSET to AudioOutputKind.OTHER,
    AudioDeviceInfo.TYPE_USB_HEADSET to AudioOutputKind.USB,
    AudioDeviceInfo.TYPE_USB_DEVICE to AudioOutputKind.USB,
    AudioDeviceInfo.TYPE_USB_ACCESSORY to AudioOutputKind.USB,
    AudioDeviceInfo.TYPE_WIRED_HEADSET to AudioOutputKind.OTHER,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES to AudioOutputKind.OTHER,
    AudioDeviceInfo.TYPE_LINE_ANALOG to AudioOutputKind.OTHER,
    AudioDeviceInfo.TYPE_HDMI_EARC to AudioOutputKind.ARC,
    AudioDeviceInfo.TYPE_HDMI_ARC to AudioOutputKind.ARC,
    // The HDMI port of a streaming box leads to a receiver or a TV
    AudioDeviceInfo.TYPE_HDMI to AudioOutputKind.ARC,
    AudioDeviceInfo.TYPE_LINE_DIGITAL to AudioOutputKind.OPTICAL,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to AudioOutputKind.TV_SPEAKERS,
)

internal fun maxChannels(kind: AudioOutputKind, reported: List<Int>): Int? = when (kind) {
    AudioOutputKind.OPTICAL, AudioOutputKind.OTHER -> 2 // optical has room for two PCM channels
    AudioOutputKind.USB -> reported.maxOrNull() ?: 2
    AudioOutputKind.ARC -> reported.maxOrNull()
    // TVs often report two here although their own processing takes more, so their mix stays the default
    AudioOutputKind.TV_SPEAKERS, AudioOutputKind.AUTO -> null
}
