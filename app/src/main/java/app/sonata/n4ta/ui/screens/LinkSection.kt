package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SectionHeader
import app.sonata.n4ta.ui.kit.SettingRow
import app.sonata.n4ta.ui.kit.Toggle
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.gridPaper
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** SYSTEM › DESKTOP: switch the link on, pair a computer, see and revoke paired ones. */
@Composable
fun DesktopLinkSection(index: String) {
    val app = SonataApp.instance
    val pal = LocalPalette.current
    val settings by app.settings.collectAsState()
    val st by app.link.state.collectAsState()
    val data by app.link.store.flow.collectAsState()
    var pairing by remember { mutableStateOf(false) }
    val on = settings.linkEnabled

    Column {
        SectionHeader(index, "DESKTOP")
        Box(Modifier.fillMaxWidth().gridPaper(12.dp).border(1.5.dp, pal.ink).padding(14.dp)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(10.dp).height(10.dp).then(if (on && st.running) Modifier.accentBg() else Modifier.border(1.dp, pal.grey)))
                    Spacer(Modifier.width(8.dp))
                    Label(
                        when {
                            !on -> "LINK OFF"
                            !st.running -> "OPENING…"
                            st.addresses.isEmpty() -> "LINK ON · WAITING FOR WI-FI"
                            else -> "LINK ON · PORT ${st.port}"
                        },
                        bold = true, color = pal.ink,
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (on && st.running && st.addresses.isNotEmpty()) {
                    SText(st.addresses.first(), Type.h2, color = pal.ink, maxLines = 1)
                } else {
                    SText("ソN4TA! on your computer — every song on this phone, kept in sync.", Type.body, color = pal.ink, maxLines = 3)
                }
                Spacer(Modifier.height(4.dp))
                Label(
                    if (data.devices.isEmpty()) "NO COMPUTER PAIRED" else "${data.devices.size} COMPUTER${if (data.devices.size == 1) "" else "S"} PAIRED",
                )
                st.error?.let {
                    Spacer(Modifier.height(4.dp))
                    AText(it, Type.labelB)
                }
            }
        }
        SettingRow(
            "Desktop link",
            "Your computer mirrors the library over Wi-Fi and picks up new songs the moment they land on the phone. Same network only; nothing goes through the internet.",
        ) {
            Toggle(on) { v -> app.settingsStore.update { it.copy(linkEnabled = v) } }
        }
        if (on) {
            Spacer(Modifier.height(4.dp))
            PosterButton("PAIR A COMPUTER", Modifier.fillMaxWidth(), G.PLUS, filled = data.devices.isEmpty()) {
                app.link.openPairing()
                pairing = true
            }
        }
        if (data.devices.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Label("PAIRED")
            data.devices.forEach { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SText(d.name, Type.title, color = pal.ink, maxLines = 1)
                        Label("PAIRED ${day(d.pairedAt)}" + if (d.lastSeen > 0) " · SEEN ${day(d.lastSeen)}" else "")
                    }
                    IconBox(G.TRASH, size = 40.dp, iconSize = 18.dp, tint = pal.grey) { app.link.forget(d.id) }
                }
                Rule(color = pal.line)
            }
            Label("Removing a computer signs it out at once.", Modifier.padding(top = 4.dp))
        }
    }

    if (pairing) PairDialog { pairing = false; app.link.closePairing() }
}

@Composable
private fun PairDialog(onDismiss: () -> Unit) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val st by app.link.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(st.justPaired) {
        st.justPaired?.let {
            nav.burst(BurstKind.STAMP, "PAIRED", it)
            onDismiss()
        }
    }
    PosterDialog(onDismiss, "PAIR A COMPUTER") {
        val code = st.pairCode
        if (code == null) {
            SText(st.error ?: "Pairing closed.", Type.body, color = pal.ink)
            Spacer(Modifier.height(10.dp))
            PosterButton("NEW CODE", Modifier.fillMaxWidth(), G.UNDO) { app.link.openPairing() }
        } else {
            Label("TYPE THIS ON THE COMPUTER")
            Spacer(Modifier.height(6.dp))
            AText(code.take(3) + " " + code.drop(3), Type.hero.copy(fontSize = 64.sp, letterSpacing = 4.sp))
            val left = ((st.pairUntil - now) / 1000).coerceAtLeast(0)
            Label("CLOSES IN ${left / 60}:${"%02d".format(left % 60)}")
            Spacer(Modifier.height(12.dp))
            Rule(color = pal.line)
            Spacer(Modifier.height(8.dp))
            Step("1", "Open ソN4TA! on the computer (same Wi-Fi as this phone).")
            Step("2", "It finds this phone on its own. If not, type ${st.addresses.firstOrNull() ?: "the phone's address"}.")
            Step("3", "Type the code. That's it — songs start arriving.")
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    val pal = LocalPalette.current
    Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AText(n, Type.monoB)
        SText(text, Type.small, color = pal.ink)
    }
}

private fun day(t: Long): String = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(t)).uppercase()
