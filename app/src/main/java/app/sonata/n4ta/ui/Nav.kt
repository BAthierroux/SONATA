package app.sonata.n4ta.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.sonata.n4ta.data.Song

enum class Tab(val n: String, val label: String) {
    LIB("01", "LIBRARY"),
    LISTS("02", "LISTS"),
    FX("03", "FX"),
    VAULT("04", "VAULT"),
    SYS("05", "SYSTEM"),
}

enum class SmartKind(val title: String, val sub: String) {
    FAVORITES("FAVORITES", "♥ the ones you keep"),
    MOST("MOST PLAYED", "on repeat"),
    LEAST("FORGOTTEN", "least played — give them a chance"),
    RECENT("RECENTLY ADDED", "fresh downloads"),
}

sealed interface Detail {
    data class Album(val id: Long, val name: String) : Detail
    data class Artist(val name: String) : Detail
    data class PlaylistD(val id: String) : Detail
    data class Smart(val kind: SmartKind) : Detail
}

data class Toast(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null, val id: Long = System.nanoTime())

@Stable
class Nav {
    var tab by mutableStateOf(Tab.LIB)
    val stack = mutableStateListOf<Detail>()
    var nowPlaying by mutableStateOf(false)
    var queue by mutableStateOf(false)
    var songMenu by mutableStateOf<Song?>(null)
    /** the portrait (cover + credits) editor */
    var editSong by mutableStateOf<Song?>(null)
    var addToPlaylist by mutableStateOf<List<String>?>(null)
    var pickSongsFor by mutableStateOf<String?>(null)
    var toast by mutableStateOf<Toast?>(null)
    var search by mutableStateOf(false)
    /** one-shot action animations (favourite, hide, build loaded, stamps…) */
    val bursts = app.sonata.n4ta.ui.kit.Bursts()

    fun burst(kind: app.sonata.n4ta.ui.kit.BurstKind, text: String, sub: String? = null) = bursts.fire(kind, text, sub)

    fun open(d: Detail) {
        stack.add(d)
    }

    fun go(t: Tab) {
        if (tab == t) stack.clear()
        tab = t
        stack.clear()
    }

    fun back(): Boolean = when {
        editSong != null -> { editSong = null; true }
        songMenu != null -> { songMenu = null; true }
        addToPlaylist != null -> { addToPlaylist = null; true }
        pickSongsFor != null -> { pickSongsFor = null; true }
        queue -> { queue = false; true }
        nowPlaying -> { nowPlaying = false; true }
        search -> { search = false; true }
        stack.isNotEmpty() -> { stack.removeAt(stack.lastIndex); true }
        tab != Tab.LIB -> { tab = Tab.LIB; true }
        else -> false
    }

    fun toast(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        toast = Toast(text, action, onAction)
    }
}

val LocalNav = staticCompositionLocalOf { Nav() }
