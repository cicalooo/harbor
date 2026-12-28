package com.harbor.tv.data.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** The channels Harbor sends out. [channels] is null when it depends on the track or the device. */
enum class SpeakerLayout(val label: String, val channels: Int?) {
    AUTO("Automatic", null),
    AS_IN_TRACK("As in the track", null),
    MONO("Mono", 1),
    STEREO("Stereo", 2),
    SURROUND_5_1("5.1", 6),
    SURROUND_7_1("7.1", 8),
}

/** Where sound goes, by the kind of connection. Harbor keeps one mix for each. */
enum class AudioOutputKind(val label: String, val help: String) {
    AUTO("Automatic", "Follows the TV's own sound setting."),
    TV_SPEAKERS("TV speakers", "Plays through the TV's own speakers."),
    OPTICAL("Optical", "Optical carries two channels, so surround is folded down to stereo."),
    ARC("eARC / ARC", "A soundbar or receiver on HDMI. Turn on Passthrough to send it the original Dolby or DTS sound."),
    USB("USB audio", "Headphones, a wireless dongle or a sound card on a USB port."),

    /** Bluetooth and wired headphones. Only found, not offered: the TV switches to them by itself. */
    OTHER("Headphones", "");

    companion object {
        /** The choices in Settings, in this order. */
        val CHOICES = listOf(AUTO, TV_SPEAKERS, OPTICAL, ARC, USB)

        fun fromId(id: String?): AudioOutputKind = CHOICES.firstOrNull { it.name == id } ?: AUTO
    }
}

/**
 * Whether the eARC passthrough switch counts. With another output chosen Harbor always decodes, so that its mix and
 * Night Mode apply. Automatic keeps the switch, because not every TV tells apps that a soundbar is connected.
 */
val AudioOutputKind.allowsPassthrough: Boolean get() = this == AudioOutputKind.AUTO || this == AudioOutputKind.ARC

/** How sound is mixed for one audio output. The levels are in dB, on top of the standard mix. */
@Serializable
data class AudioOutputProfile(
    val layout: SpeakerLayout = SpeakerLayout.AUTO,
    val dialogueDb: Int = 0,
    val surroundDb: Int = 0,
    /** The track's own bass channel (LFE); [BASS_OFF] leaves it out. */
    val bassDb: Int = 0,
    val volumeDb: Int = 0,
    val fillSpeakers: Boolean = false,
    /** Decode Dolby and DTS in Harbor, without the loudness compression stored in Dolby tracks. */
    val fullRange: Boolean = true,
) {
    companion object {
        const val BASS_OFF = -100
    }
}

/** The mix for [output], or the standard one when nothing was chosen. */
fun AppSettings.audioProfile(output: AudioOutputKind): AudioOutputProfile = audioProfiles[output] ?: AudioOutputProfile()

/** One row of the audio options, shared by Settings and the player's Audio panel. OK moves to the next value. */
class AudioOption<T>(
    val title: String,
    val help: String,
    private val values: List<T>,
    private val label: (T) -> String,
    private val read: (AudioOutputProfile) -> T,
    private val write: AudioOutputProfile.(T) -> AudioOutputProfile,
) {
    fun valueText(profile: AudioOutputProfile): String = label(read(profile))

    fun next(profile: AudioOutputProfile): AudioOutputProfile =
        profile.write(values[(values.indexOf(read(profile)) + 1) % values.size])
}

private fun decibels(value: Int) = if (value > 0) "+$value dB" else "$value dB"

val SPEAKER_LAYOUT_OPTION = AudioOption(
    "Speaker Layout",
    "Mixes every track, mono to 7.1, to these speakers. Automatic folds surround down to stereo for optical, USB and " +
        "headphones, and otherwise sends what the track holds.",
    SpeakerLayout.entries, { it.label }, { it.layout }, { copy(layout = it) },
)

val SOUND_RANGE_OPTION = AudioOption(
    "Dolby & DTS Range", "Full decodes them in Harbor and ignores the compression stored in Dolby tracks. " +
        "Compressed leaves them to the TV's own decoder.",
    listOf(true, false), { if (it) "Full" else "Compressed (TV)" }, { it.fullRange }, { copy(fullRange = it) },
)

/** The options on the Sound Levels page. */
val SOUND_LEVEL_OPTIONS: List<AudioOption<*>> = listOf(
    AudioOption(
        "Dialogue Level", "The center channel, which carries nearly all speech. Works on tracks with a center channel.",
        listOf(0, 3, 6, -3), ::decibels, { it.dialogueDb }, { copy(dialogueDb = it) },
    ),
    AudioOption(
        "Surround Level", "The side and back channels, also when they are folded into stereo.",
        listOf(0, 3, 6, -6, -3), ::decibels, { it.surroundDb }, { copy(surroundDb = it) },
    ),
    AudioOption(
        "Bass Effects (LFE)", "The track's own bass channel, for explosions and rumble. Turn it up when a subwoofer is fed from stereo.",
        listOf(0, 3, 6, 10, AudioOutputProfile.BASS_OFF, -6),
        { if (it == AudioOutputProfile.BASS_OFF) "Off" else decibels(it) }, { it.bassDb }, { copy(bassDb = it) },
    ),
    AudioOption(
        "Volume Boost", "Folding surround down makes it quieter, so that loud scenes keep their punch. A boost brings the " +
            "level back, but holds down the very loudest peaks.",
        listOf(0, 3, 6, 9), ::decibels, { it.volumeDb }, { copy(volumeDb = it) },
    ),
    AudioOption(
        "Fill All Speakers", "Spreads mono and stereo over the center and surround speakers of a 5.1 or 7.1 layout.",
        listOf(false, true), { if (it) "On" else "Off" }, { it.fillSpeakers }, { copy(fillSpeakers = it) },
    ),
)

/** What the row that opens the Sound Levels page shows. */
fun soundLevelsSummary(profile: AudioOutputProfile): String {
    val changed = SOUND_LEVEL_OPTIONS.count { it.valueText(profile) != it.valueText(AudioOutputProfile()) }
    return if (changed == 0) "Standard" else "$changed changed"
}

private val profilesJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }
private val profilesSerializer = MapSerializer(String.serializer(), AudioOutputProfile.serializer())

internal fun encodeAudioProfiles(profiles: Map<AudioOutputKind, AudioOutputProfile>): String =
    profilesJson.encodeToString(profilesSerializer, profiles.mapKeys { it.key.name })

/** Leaves out outputs this version doesn't know. */
internal fun decodeAudioProfiles(text: String?): Map<AudioOutputKind, AudioOutputProfile> {
    if (text.isNullOrBlank()) return emptyMap()
    val stored = runCatching { profilesJson.decodeFromString(profilesSerializer, text) }.getOrDefault(emptyMap())
    return AudioOutputKind.entries.mapNotNull { kind -> stored[kind.name]?.let { kind to it } }.toMap()
}
