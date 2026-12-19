package app.sonata.n4ta.data

import android.net.Uri
import kotlinx.serialization.Serializable

/** A song found on the phone. [key] is stable across rescans and phones (size + duration). */
data class Song(
    val key: String,
    val mediaId: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAdded: Long,
    val folder: String,
    val displayName: String,
    val mime: String?,
    val track: Int,
    val year: Int,
    /** > 0 when the user made their own cover (its save time, used to refresh caches) */
    val coverRev: Long = 0,
) {
    val initial: String
        get() = title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
}

@Serializable
data class SongStat(
    val plays: Int = 0,
    val lastPlayed: Long = 0,
    val skips: Int = 0,
    val fav: Boolean = false,
    val favAt: Long = 0,
    val hidden: Boolean = false,
    val hiddenAt: Long = 0,
    val listenMs: Long = 0,
    /** id of a build that auto-loads whenever this song plays */
    val pin: String? = null,
)

/** Your own title / artist / album and cover for a song. Null fields keep the file's tags. */
@Serializable
data class SongMeta(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    /** > 0: a custom cover is saved as covers/<key>.jpg (value = when it was saved) */
    val coverAt: Long = 0,
) {
    val isEmpty: Boolean get() = title == null && artist == null && album == null && coverAt == 0L
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val keys: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * All the sound shaping. Everything is neutral by default. New fields always get neutral defaults
 * so older backups and builds still load. Packed for the native engine by audio/FxParams.kt.
 */
@Serializable
data class FxSettings(
    // speed
    val tempo: Float = 1f,          // speed without pitch change
    val pitch: Float = 0f,          // semitones, fractional = cents
    val rate: Float = 1f,           // vinyl style: speed + pitch together
    val keepVoice: Boolean = false, // keep vocal character (formants) when pitching
    // tone
    val eqOn: Boolean = true,
    val eq: List<Float> = List(EQ_BANDS.size) { 0f }, // dB per band
    val preamp: Float = 0f,         // dB
    val bass: Float = 0f,           // dB low shelf
    val filterLow: Float = 20f,     // Hz high-pass (20 = off)
    val filterHigh: Float = 20000f, // Hz low-pass (20000 = off)
    val filterRes: Float = 0f,      // 0..1
    // dirt
    val distDrive: Float = 0f,
    val distTone: Float = 0.5f,
    val distMix: Float = 1f,
    val crushBits: Float = 16f,     // 1..16, 16 = off
    val crushDown: Float = 1f,      // sample-rate divider, 1 = off
    val crushMix: Float = 1f,
    val earrape: Float = 0f,        // 0..1
    // movement
    val chorusMix: Float = 0f,
    val chorusRate: Float = 0.8f,
    val chorusDepth: Float = 0.5f,
    val flangerMix: Float = 0f,
    val flangerRate: Float = 0.25f,
    val flangerDepth: Float = 0.6f,
    val flangerFeedback: Float = 0.5f,
    val phaserMix: Float = 0f,
    val phaserRate: Float = 0.4f,
    val phaserDepth: Float = 0.7f,
    val phaserFeedback: Float = 0.4f,
    val tremoloDepth: Float = 0f,
    val tremoloRate: Float = 5f,
    val lofi: Float = 0f,
    // space
    val echoMix: Float = 0f,
    val echoTime: Float = 350f,     // ms
    val echoFeedback: Float = 0.35f,
    val echoPingPong: Boolean = false,
    val echoTone: Float = 0.6f,
    val reverbMix: Float = 0f,      // 0..1
    val reverbSize: Float = 0.6f,   // 0..1
    val reverbDamp: Float = 0.45f,  // 0..1
    val reverbPre: Float = 18f,     // ms
    val reverbLowCut: Float = 120f, // Hz
    val width: Float = 1f,          // 0 mono .. 2 extra wide
    val orbit: Float = 0f,          // 8D rotation in Hz, 0 = off
    val karaoke: Float = 0f,        // 0..1 vocal reduction
    val bypass: Boolean = false,    // A/B: hear the original
) {
    val speedFactor: Float get() = if (bypass) 1f else tempo * rate

    val speedNeutral: Boolean get() = tempo == 1f && pitch == 0f && rate == 1f
    val toneNeutral: Boolean
        get() = preamp == 0f && bass == 0f && (!eqOn || eq.all { it == 0f }) && filterLow <= 20f && filterHigh >= 20000f
    val dirtNeutral: Boolean get() = distDrive == 0f && (crushBits >= 16f && crushDown <= 1f || crushMix == 0f) && earrape == 0f
    val movementNeutral: Boolean
        get() = chorusMix == 0f && flangerMix == 0f && phaserMix == 0f && tremoloDepth == 0f && lofi == 0f && orbit == 0f
    val spaceNeutral: Boolean get() = echoMix == 0f && reverbMix == 0f && width == 1f && karaoke == 0f

    val isNeutral: Boolean get() = speedNeutral && toneNeutral && dirtNeutral && movementNeutral && spaceNeutral

    fun eqAt(i: Int): Float = eq.getOrNull(i) ?: 0f

    companion object {
        val EQ_BANDS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    }
}

@Serializable
data class FxBuild(
    val id: String,
    val name: String,
    val fx: FxSettings,
    val builtIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class UserData(
    val version: Int = 1,
    val stats: Map<String, SongStat> = emptyMap(),
    val playlists: List<Playlist> = emptyList(),
    val builds: List<FxBuild> = emptyList(),
    val fx: FxSettings = FxSettings(),
    val activeBuild: String? = null,
    /** song key -> file name inside the backup folder */
    val backupNames: Map<String, String> = emptyMap(),
    val totalListenMs: Long = 0,
    /** song key -> your edits (title, artist, album, cover) */
    val meta: Map<String, SongMeta> = emptyMap(),
) {
    fun stat(key: String): SongStat = stats[key] ?: EMPTY_STAT

    companion object {
        val EMPTY_STAT = SongStat()
    }
}

@Serializable
enum class ThemeMode { PAPER, INK, AUTO }

@Serializable
enum class AccentMode { SPECTRUM, WARM, FIXED }

@Serializable
enum class ArtStyle { HALFTONE, DUOTONE, ORIGINAL }

@Serializable
enum class ShuffleMode { OFF, RANDOM, SMART }

@Serializable
enum class SortMode(val label: String) {
    TITLE("TITLE"), ARTIST("ARTIST"), ALBUM("ALBUM"), ADDED("NEWEST"),
    PLAYS("MOST PLAYED"), LEAST("LEAST PLAYED"), DURATION("LENGTH")
}

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.PAPER,
    val accentMode: AccentMode = AccentMode.SPECTRUM,
    /** seconds for one full colour cycle */
    val driftPeriod: Int = 900,
    /** wall-clock time at which the drift is at red; set on first launch */
    val hueEpoch: Long = 0,
    val fixedHue: Float = 26.5f,
    /** 0..1 how much the UI breathes with the beat */
    val pulse: Float = 0.6f,
    val artStyle: ArtStyle = ArtStyle.HALFTONE,
    val grain: Boolean = true,
    /** the moving poster scenes behind each tab */
    val backdrops: Boolean = true,
    /** serve the library to paired computers over Wi-Fi */
    val linkEnabled: Boolean = false,
    val reduceMotion: Boolean = false,
    /** 0..3 how strongly smart shuffle prefers the least played songs */
    val smartBias: Float = 1.4f,
    val minDurationSec: Int = 30,
    val includeAllAudio: Boolean = false,
    val excludedFolders: Set<String> = emptySet(),
    val widgetPulse: Boolean = true,
    val sort: SortMode = SortMode.TITLE,
    val skipSilence: Boolean = false,
    val backupTree: String? = null,
    val autoMirror: Boolean = true,
    val lastBackupAt: Long = 0,
    val lockArtPoster: Boolean = true,
)

@Serializable
data class PlaybackSnapshot(
    val queue: List<String> = emptyList(),
    val original: List<String> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: ShuffleMode = ShuffleMode.OFF,
    val repeat: Int = 0,
    val label: String = "",
)

data class AlbumGroup(
    val id: Long,
    val name: String,
    val artist: String,
    val songs: List<Song>,
    val totalMs: Long,
)

data class ArtistGroup(
    val name: String,
    val songs: List<Song>,
    val totalMs: Long,
    val albums: Int,
)

data class FolderInfo(val path: String, val count: Int, val excluded: Boolean)

/** Everything the UI needs about the library, recomputed when songs or user data change. */
data class LibraryView(
    val all: List<Song> = emptyList(),
    val byKey: Map<String, Song> = emptyMap(),
    val visible: List<Song> = emptyList(),
    val hidden: List<Song> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val user: UserData = UserData(),
    val totalMs: Long = 0,
    val hiddenMs: Long = 0,
    val favMs: Long = 0,
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val folders: List<FolderInfo> = emptyList(),
    val loaded: Boolean = false,
) {
    fun stat(key: String) = user.stat(key)
    fun songsFor(keys: List<String>, includeHidden: Boolean = false): List<Song> =
        keys.mapNotNull { k -> byKey[k]?.takeIf { includeHidden || !user.stat(k).hidden } }
}

fun List<Song>.totalMs(): Long = sumOf { it.durationMs }

fun List<Song>.sortedByMode(mode: SortMode, user: UserData): List<Song> = when (mode) {
    SortMode.TITLE -> sortedBy { it.title.lowercase() }
    SortMode.ARTIST -> sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.track }))
    SortMode.ALBUM -> sortedWith(compareBy({ it.album.lowercase() }, { it.track }))
    SortMode.ADDED -> sortedByDescending { it.dateAdded }
    SortMode.PLAYS -> sortedWith(compareByDescending<Song> { user.stat(it.key).plays }.thenBy { it.title.lowercase() })
    SortMode.LEAST -> sortedWith(compareBy<Song> { user.stat(it.key).plays }.thenBy { user.stat(it.key).lastPlayed })
    SortMode.DURATION -> sortedByDescending { it.durationMs }
}
