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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An audio device this TV can play through. [key] stays the same when it is unplugged and plugged in again. */
data class AudioOutput(
    val key: String,
    val label: String,
    /** The most channels it takes as PCM, or null when it doesn't say. */
    val maxChannels: Int?,
    /** Where the TV sends sound by itself. */
    val isDefault: Boolean,
    val device: AudioDeviceInfo? = null,
)

/** The device sound goes to: the chosen one while it is connected, else the TV's own choice. */
fun List<AudioOutput>.playing(chosenKey: String): AudioOutput? =
    firstOrNull { it.key == chosenKey } ?: firstOrNull { it.isDefault }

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
        val default = defaultDevice(connected)
        connected.map { device ->
            val name = device.productName?.toString().orEmpty().trim()
            AudioOutput(
                key = "${device.type}:$name",
                label = deviceLabel(device.type, name),
                maxChannels = maxChannels(device.type, channelCounts(device)),
                isDefault = device.id == default?.id,
                device = device,
            )
        }.distinctBy { it.key }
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
        return connected.minByOrNull { KINDS.keys.indexOf(it.type) }
    }

    private fun channelCounts(device: AudioDeviceInfo): List<Int> =
        device.channelCounts.toList() +
            device.channelMasks.filter { it != AudioFormat.CHANNEL_INVALID }.map { Integer.bitCount(it) }
}

/** The kinds worth showing, in the order Android usually prefers them. */
private val KINDS: Map<Int, String> = linkedMapOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Bluetooth",
    AudioDeviceInfo.TYPE_BLE_HEADSET to "Bluetooth",
    AudioDeviceInfo.TYPE_USB_HEADSET to "USB",
    AudioDeviceInfo.TYPE_USB_DEVICE to "USB",
    AudioDeviceInfo.TYPE_USB_ACCESSORY to "USB",
    AudioDeviceInfo.TYPE_WIRED_HEADSET to "Headphones",
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES to "Headphones",
    AudioDeviceInfo.TYPE_LINE_ANALOG to "Line out",
    AudioDeviceInfo.TYPE_HDMI_EARC to "HDMI eARC",
    AudioDeviceInfo.TYPE_HDMI_ARC to "HDMI ARC",
    AudioDeviceInfo.TYPE_HDMI to "HDMI",
    AudioDeviceInfo.TYPE_LINE_DIGITAL to "Optical",
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "TV speakers",
)

private val STEREO_BY_NATURE = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_LINE_DIGITAL, // optical has room for two PCM channels
)

private val USB = setOf(
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_ACCESSORY,
)

internal fun maxChannels(type: Int, reported: List<Int>): Int? = when (type) {
    in STEREO_BY_NATURE -> 2
    in USB -> reported.maxOrNull() ?: 2
    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> reported.maxOrNull()
    // TVs often report two here although their own processing takes more, so their mix stays the default
    else -> null
}

internal fun deviceLabel(type: Int, name: String): String {
    val kind = KINDS[type] ?: "Audio device"
    // Built-in outputs carry the TV's model name, which says nothing
    val external = type in USB || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET
    return if (external && name.isNotBlank()) "$kind: ${name.removePrefix("USB-Audio - ")}" else kind
}
