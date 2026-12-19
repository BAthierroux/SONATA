package app.sonata.n4ta.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.BuiltInBuilds
import app.sonata.n4ta.data.FxBuild
import app.sonata.n4ta.data.FxSettings
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.Chip
import app.sonata.n4ta.ui.kit.Confirm
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.OnAccent
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.RulerSlider
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SectionHeader
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.TextPrompt
import app.sonata.n4ta.ui.kit.Toggle
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.gridPaper
import app.sonata.n4ta.ui.kit.press
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private val EQ_PRESETS: List<Pair<String, List<Float>>> = listOf(
    "FLAT" to List(10) { 0f },
    "BASS" to listOf(6f, 5f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f),
    "V-SHAPE" to listOf(5f, 3.5f, 1.5f, 0f, -2f, -2f, 0f, 2f, 3.5f, 4.5f),
    "VOCAL" to listOf(-3f, -2f, -1f, 0.5f, 2f, 3.5f, 3f, 1.5f, 0f, -1f),
    "TREBLE" to listOf(0f, 0f, 0f, 0f, 0f, 0.5f, 1.5f, 3f, 4.5f, 5.5f),
    "LOUD" to listOf(4f, 3f, 1f, 0f, -1f, 0f, 0f, 1f, 3f, 4f),
    "WARM" to listOf(2f, 2.5f, 2f, 1f, 0f, -0.5f, -1f, -2f, -3f, -4f),
    "LO-FI" to listOf(-4f, -1f, 1f, 1.5f, 1f, 0f, -1.5f, -4f, -8f, -10f),
)

/** name, size, damp, pre-delay ms, low cut Hz */
private data class Room(val name: String, val size: Float, val damp: Float, val pre: Float, val lowCut: Float)

private val REVERB_PRESETS = listOf(
    Room("ROOM", 0.28f, 0.5f, 8f, 150f),
    Room("PLATE", 0.45f, 0.12f, 0f, 200f),
    Room("HALL", 0.6f, 0.38f, 25f, 120f),
    Room("SLOWED", 0.72f, 0.55f, 25f, 160f),
    Room("CATHEDRAL", 0.85f, 0.3f, 45f, 110f),
    Room("SPACE", 1f, 0.25f, 80f, 90f),
)

private fun f2(v: Float) = "%.2f".format(v)
private fun pct(v: Float) = "${(v * 100).roundToInt()}%"
private fun signed(v: Float, d: Int = 2) = (if (v >= 0) "+" else "−") + "%.${d}f".format(abs(v))
private fun hz(v: Float) = if (v >= 1000f) "%.1fk".format(v / 1000f) else "${v.roundToInt()}"
private fun rt60(size: Float) = 0.25f * 2f.pow(size * 5.3f)

/** Every effect, as one small tab. Grouped so the strip reads left to right like a signal chain. */
private enum class FxTab(val label: String, val group: String) {
    TEMPO("TEMPO", "SPEED"), PITCH("PITCH", "SPEED"), RATE("RATE", "SPEED"),
    EQ("EQ", "TONE"), BASS("BASS", "TONE"), FILTER("FILTER", "TONE"),
    DISTORT("DISTORT", "DIRT"), CRUSH("BITCRUSH", "DIRT"), EARRAPE("EARRAPE", "DIRT"), LOFI("LO-FI", "DIRT"),
    CHORUS("CHORUS", "MOTION"), FLANGER("FLANGER", "MOTION"), PHASER("PHASER", "MOTION"), TREMOLO("TREMOLO", "MOTION"), ORBIT("8D", "MOTION"),
    REVERB("REVERB", "SPACE"), ECHO("ECHO", "SPACE"), WIDTH("WIDTH", "SPACE"), KARAOKE("KARAOKE", "SPACE");

    fun active(f: FxSettings): Boolean = when (this) {
        TEMPO -> f.tempo != 1f
        PITCH -> f.pitch != 0f
        RATE -> f.rate != 1f
        EQ -> f.eqOn && (f.eq.any { it != 0f } || f.preamp != 0f)
        BASS -> f.bass > 0f
        FILTER -> f.filterLow > 20f || f.filterHigh < 20000f
        DISTORT -> f.distDrive > 0f && f.distMix > 0f
        CRUSH -> (f.crushBits < 16f || f.crushDown > 1f) && f.crushMix > 0f
        EARRAPE -> f.earrape > 0f
        LOFI -> f.lofi > 0f
        CHORUS -> f.chorusMix > 0f
        FLANGER -> f.flangerMix > 0f
        PHASER -> f.phaserMix > 0f
        TREMOLO -> f.tremoloDepth > 0f
        ORBIT -> f.orbit > 0f
        REVERB -> f.reverbMix > 0f
        ECHO -> f.echoMix > 0f
        WIDTH -> f.width != 1f
        KARAOKE -> f.karaoke > 0f
    }

    fun readout(f: FxSettings): String = when (this) {
        TEMPO -> f2(f.tempo) + "×"
        PITCH -> signed(f.pitch, 1) + " ST"
        RATE -> f2(f.rate) + "×"
        EQ -> if (!f.eqOn) "OFF" else if (active(f)) "ON" else "FLAT"
        BASS -> "+" + "%.1f".format(f.bass) + " dB"
        FILTER -> if (!active(f)) "OFF" else "${hz(f.filterLow)}–${hz(f.filterHigh)}"
        DISTORT -> if (active(f)) pct(f.distDrive) else "OFF"
        CRUSH -> if (!active(f)) "OFF" else if (f.crushBits < 16f) "${f.crushBits.roundToInt()}-BIT" else "÷${f.crushDown.roundToInt()}"
        EARRAPE -> if (active(f)) pct(f.earrape) else "OFF"
        LOFI -> if (active(f)) pct(f.lofi) else "OFF"
        CHORUS -> if (active(f)) pct(f.chorusMix) else "OFF"
        FLANGER -> if (active(f)) pct(f.flangerMix) else "OFF"
        PHASER -> if (active(f)) pct(f.phaserMix) else "OFF"
        TREMOLO -> if (active(f)) pct(f.tremoloDepth) else "OFF"
        ORBIT -> if (active(f)) "%.2f Hz".format(f.orbit) else "OFF"
        REVERB -> if (active(f)) pct(f.reverbMix) else "OFF"
        ECHO -> if (active(f)) "${f.echoTime.roundToInt()} ms" else "OFF"
        WIDTH -> pct(f.width)
        KARAOKE -> if (active(f)) pct(f.karaoke) else "OFF"
    }

    fun reset(f: FxSettings): FxSettings {
        val d = FxSettings()
        return when (this) {
            TEMPO -> f.copy(tempo = 1f)
            PITCH -> f.copy(pitch = 0f)
            RATE -> f.copy(rate = 1f)
            EQ -> f.copy(eq = d.eq, preamp = 0f)
            BASS -> f.copy(bass = 0f)
            FILTER -> f.copy(filterLow = d.filterLow, filterHigh = d.filterHigh, filterRes = d.filterRes)
            DISTORT -> f.copy(distDrive = 0f, distTone = d.distTone, distMix = d.distMix)
            CRUSH -> f.copy(crushBits = d.crushBits, crushDown = d.crushDown, crushMix = d.crushMix)
            EARRAPE -> f.copy(earrape = 0f)
            LOFI -> f.copy(lofi = 0f)
            CHORUS -> f.copy(chorusMix = 0f, chorusRate = d.chorusRate, chorusDepth = d.chorusDepth)
            FLANGER -> f.copy(flangerMix = 0f, flangerRate = d.flangerRate, flangerDepth = d.flangerDepth, flangerFeedback = d.flangerFeedback)
            PHASER -> f.copy(phaserMix = 0f, phaserRate = d.phaserRate, phaserDepth = d.phaserDepth, phaserFeedback = d.phaserFeedback)
            TREMOLO -> f.copy(tremoloDepth = 0f, tremoloRate = d.tremoloRate)
            ORBIT -> f.copy(orbit = 0f)
            REVERB -> f.copy(reverbMix = 0f, reverbSize = d.reverbSize, reverbDamp = d.reverbDamp, reverbPre = d.reverbPre, reverbLowCut = d.reverbLowCut)
            ECHO -> f.copy(echoMix = 0f, echoTime = d.echoTime, echoFeedback = d.echoFeedback, echoPingPong = false, echoTone = d.echoTone)
            WIDTH -> f.copy(width = 1f)
            KARAOKE -> f.copy(karaoke = 0f)
        }
    }

    val sub: String
        get() = when (this) {
            TEMPO -> "speed, same pitch — glides, never stutters"
            PITCH -> "fluid — every cent counts, tempo stays"
            RATE -> "vinyl style: speed + pitch together (nightcore / slowed)"
            EQ -> "drag the bars · double-tap one to zero it"
            BASS -> "low shelf at 95 Hz"
            FILTER -> "cut the lows, the highs, or both — add resonance for a sweep"
            DISTORT -> "warm saturation up to full fuzz"
            CRUSH -> "fewer bits, lower sample rate: 8-bit grit"
            EARRAPE -> "massive bass + gain, clipped hard. turn your volume down first"
            LOFI -> "wow, flutter, dust and a tired tape"
            CHORUS -> "three detuned voices: thick and dreamy"
            FLANGER -> "jet-plane sweep"
            PHASER -> "swirling notches"
            TREMOLO -> "volume pulsing"
            ORBIT -> "the song circles your head (headphones!)"
            REVERB -> "smooth space, from a room to a cathedral"
            ECHO -> "repeats, with ping-pong across the ears"
            WIDTH -> "mono to extra wide"
            KARAOKE -> "pulls centred vocals down (best on studio mixes)"
        }
}

@Composable
fun FxScreen() {
    val app = SonataApp.instance
    val fx by app.engine.fx.collectAsState()
    val lib by app.library.view.collectAsState()
    val st by app.engine.state.collectAsState()
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val edit: ((FxSettings) -> FxSettings) -> Unit = { app.engine.editFx(it) }
    var saving by remember { mutableStateOf(false) }
    var buildMenu by remember { mutableStateOf<FxBuild?>(null) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = FxTab.entries[tabIndex.coerceIn(0, FxTab.entries.size - 1)]
    val activeId = st.pinned ?: lib.user.activeBuild ?: if (fx.isNeutral) BuiltInBuilds.all.first().id else null
    val active = activeId?.let { app.library.buildById(it) }
    val current = st.current?.let { lib.byKey[it] }
    val activeCount = FxTab.entries.count { it.active(fx) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(top = 14.dp, start = 16.dp, end = 16.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Squares()
                        Spacer(Modifier.height(6.dp))
                        Label("Signal chain         ${FxTab.entries.size}")
                        Label("Active               ${"%02d".format(activeCount)}")
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Label(if (fx.bypass) "BYPASSED" else "FX ON")
                        Spacer(Modifier.height(4.dp))
                        Toggle(!fx.bypass) { on -> edit { it.copy(bypass = !on) } }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    SText("FX", Type.hero, color = pal.ink)
                    Spacer(Modifier.width(10.dp))
                    AText("RACK", Type.h1)
                    Spacer(Modifier.weight(1f))
                    PosterButton("RESET ALL", small = true, filled = false, glyph = G.UNDO) {
                        app.engine.applyBuild(BuiltInBuilds.all.first())
                        nav.burst(BurstKind.BUILD, "ORIGINAL", "EVERY EFFECT OFF")
                    }
                }
                Rule(thickness = 2.dp)
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("BUILD", Modifier.width(52.dp))
                    SText(active?.name ?: if (fx.isNeutral) "ORIGINAL" else "CUSTOM (unsaved)", Type.monoB, color = pal.ink, modifier = Modifier.weight(1f))
                    if (st.pinned != null) AText("PINNED TO SONG", Type.labelB)
                }
                Rule()
            }
        }

        // ------------------------------------------------ builds
        item("builds") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionHeader("00", "BUILDS") {
                    PosterButton("SAVE", small = true, glyph = G.SAVE) { saving = true }
                }
            }
            val builds = BuiltInBuilds.all + lib.user.builds.reversed()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(builds, key = { it.id }) { b ->
                    BuildTicket(b, b.id == activeId, onLong = { buildMenu = b }) {
                        app.engine.applyBuild(b)
                        nav.burst(BurstKind.BUILD, b.name, "BUILD LOADED · ${summary(b.fx)}")
                    }
                }
            }
            Label("tap to load · hold for options (rename, pin to a song…)", Modifier.padding(start = 16.dp, top = 6.dp))
        }

        // ------------------------------------------------ effect strip + panel
        item("strip") {
            Column(Modifier.padding(top = 14.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SText("01", Type.labelB, color = pal.ink)
                    Spacer(Modifier.width(8.dp))
                    SText("EFFECTS", Type.h3, color = pal.ink)
                    Spacer(Modifier.weight(1f))
                    Label("swipe · tap to edit")
                }
                Spacer(Modifier.height(6.dp))
                EffectStrip(fx, tab) { tabIndex = it.ordinal }
            }
        }
        item("panel") {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(tween(260)) { it / 3 * dir } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 3 * dir } + fadeOut(tween(160)))
                },
                label = "fxpanel",
                modifier = Modifier.clipToBounds(),
            ) { t ->
                Column(Modifier.padding(horizontal = 16.dp)) {
                    EffectPanel(t, fx, edit,
                        onPrev = { tabIndex = (t.ordinal - 1 + FxTab.entries.size) % FxTab.entries.size },
                        onNext = { tabIndex = (t.ordinal + 1) % FxTab.entries.size })
                }
            }
        }

        // ------------------------------------------------ render
        item("render") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionHeader("02", "RENDER")
                SText("Save the playing song with this exact sound as a new file (Music/SONATA/Exports). It appears in your library.", Type.small, color = pal.grey)
                Spacer(Modifier.height(8.dp))
                PosterButton(
                    if (current != null) "RENDER “${current.title.take(24)}”" else "PLAY A SONG FIRST",
                    Modifier.fillMaxWidth(), G.EXPORT,
                ) {
                    current?.let { app.exporter.export(it, fx, active?.name ?: "edit") }
                }
            }
        }
    }

    if (saving) {
        TextPrompt("SAVE BUILD", "", "SAVE", onDismiss = { saving = false }) { name ->
            app.library.saveBuild(name.uppercase(), fx)
            nav.burst(BurstKind.STAMP, "BUILD SAVED", name)
            saving = false
        }
    }
    buildMenu?.let { b -> BuildMenu(b) { buildMenu = null } }
}

/** The swipeable strip of small effect tabs. Lit square = effect is on; the selected tab is inked. */
@Composable
private fun EffectStrip(fx: FxSettings, selected: FxTab, onSelect: (FxTab) -> Unit) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val h = LocalHapticFeedback.current
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        val info = state.layoutInfo.visibleItemsInfo
        val visible = info.firstOrNull { it.index == selected.ordinal }
        if (visible == null || visible.offset < 0 || visible.offset + visible.size > state.layoutInfo.viewportEndOffset) {
            state.animateScrollToItem((selected.ordinal - 1).coerceAtLeast(0))
        }
    }
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(FxTab.entries, key = { _, t -> t.name }) { i, t ->
            val isSel = t == selected
            val on = t.active(fx) && !fx.bypass
            val firstOfGroup = i == 0 || FxTab.entries[i - 1].group != t.group
            Column {
                SText(if (firstOfGroup) t.group else " ", Type.label, color = pal.grey)
                Column(
                    Modifier
                        .widthIn(min = 76.dp)
                        .height(74.dp)
                        .press(scaleTo = 0.92f) {
                            h.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(t)
                        }
                        .then(if (isSel) Modifier.background(pal.ink) else Modifier.border(1.5.dp, if (on) pal.ink else pal.line))
                        .drawBehind {
                            if (on) {
                                // lit corner + accent foot, breathing with the beat
                                val s = 7.dp.toPx() * (1f + live.pulse * 0.5f + live.kick * 0.6f)
                                drawRect(live.accent, Offset(size.width - s - 5.dp.toPx(), 5.dp.toPx()), Size(s, s))
                                drawRect(live.accent, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                ) {
                    val ink = if (isSel) pal.paper else pal.ink
                    SText("%02d".format(i + 1), Type.label, color = if (isSel) pal.paper else pal.grey)
                    Spacer(Modifier.weight(1f))
                    SText(t.label, Type.h3, color = ink, maxLines = 1)
                    SText(t.readout(fx), Type.label, color = if (isSel) pal.paper.copy(alpha = 0.75f) else pal.grey, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun EffectPanel(t: FxTab, fx: FxSettings, edit: ((FxSettings) -> FxSettings) -> Unit, onPrev: () -> Unit, onNext: () -> Unit) {
    val pal = LocalPalette.current
    Column(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText("%02d".format(t.ordinal + 1), Type.labelB, color = pal.ink)
            Spacer(Modifier.width(8.dp))
            SText(t.label, Type.h2, color = pal.ink, modifier = Modifier.weight(1f))
            IconBox(G.BACK, size = 32.dp, iconSize = 14.dp, tint = pal.grey, onClick = onPrev)
            IconBox(G.BACK, Modifier.rotate(180f), size = 32.dp, iconSize = 14.dp, tint = pal.grey, onClick = onNext)
            Spacer(Modifier.width(4.dp))
            IconBox(G.UNDO, size = 32.dp, iconSize = 16.dp, tint = pal.grey) { edit { t.reset(it) } }
        }
        Rule(thickness = 2.dp)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
            AText(t.readout(fx), Type.h1)
            Spacer(Modifier.width(10.dp))
            SText(t.sub, Type.small, color = pal.grey, modifier = Modifier.weight(1f).padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(4.dp))
        when (t) {
            FxTab.TEMPO -> {
                RulerSlider(fx.tempo, 0.25f..3f, 1f) { v -> edit { it.copy(tempo = v) } }
                StepRow(listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f), fx.tempo, { f2(it) }) { v -> edit { it.copy(tempo = v) } }
                Nudge("−0.01", "+0.01", { edit { it.copy(tempo = ((it.tempo - 0.01f) * 100).roundToInt() / 100f) } }, { edit { it.copy(tempo = ((it.tempo + 0.01f) * 100).roundToInt() / 100f) } })
            }
            FxTab.PITCH -> {
                RulerSlider(fx.pitch, -12f..12f, 0f, ticks = 48) { v -> edit { it.copy(pitch = v) } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PosterButton("−1 ST", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch - 1f).coerceAtLeast(-12f)) } }
                    PosterButton("−5 ¢", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch - 0.05f).coerceAtLeast(-12f)) } }
                    PosterButton("+5 ¢", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch + 0.05f).coerceAtMost(12f)) } }
                    PosterButton("+1 ST", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch + 1f).coerceAtMost(12f)) } }
                }
                SwitchRow("NATURAL VOICE", "keeps singers sounding like themselves when pitching", fx.keepVoice) { on -> edit { it.copy(keepVoice = on) } }
            }
            FxTab.RATE -> {
                RulerSlider(fx.rate, 0.5f..2f, 1f) { v -> edit { it.copy(rate = v) } }
                StepRow(listOf(0.75f, 0.8f, 0.85f, 0.9f, 1f, 1.15f, 1.25f, 1.35f, 1.5f), fx.rate, { f2(it) }) { v -> edit { it.copy(rate = v) } }
            }
            FxTab.EQ -> {
                SwitchRow("EQUALIZER", null, fx.eqOn) { on -> edit { it.copy(eqOn = on) } }
                EqPanel(fx.eq, fx.eqOn) { i, v -> edit { f -> f.copy(eq = f.eq.toMutableList().also { l -> while (l.size < 10) l.add(0f); l[i] = v }) } }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EQ_PRESETS.forEach { (name, curve) -> Chip(name, fx.eq == curve) { edit { it.copy(eq = curve, eqOn = true) } } }
                }
                LabeledSlider("PREAMP", signed(fx.preamp, 1) + " dB", fx.preamp, -12f..12f, 0f) { v -> edit { it.copy(preamp = v) } }
            }
            FxTab.BASS -> {
                RulerSlider(fx.bass, 0f..15f, 0f, ticks = 30) { v -> edit { it.copy(bass = v) } }
                StepRow(listOf(0f, 3f, 6f, 9f, 12f), fx.bass, { "+${it.roundToInt()}" }) { v -> edit { it.copy(bass = v) } }
            }
            FxTab.FILTER -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> FxTab.FILTER.reset(f) },
                    "PHONE" to { f: FxSettings -> f.copy(filterLow = 320f, filterHigh = 3400f, filterRes = 0.25f) },
                    "RADIO" to { f: FxSettings -> f.copy(filterLow = 380f, filterHigh = 3600f, filterRes = 0.15f) },
                    "MUFFLED" to { f: FxSettings -> f.copy(filterLow = 20f, filterHigh = 900f, filterRes = 0.1f) },
                    "UNDERWATER" to { f: FxSettings -> f.copy(filterLow = 20f, filterHigh = 650f, filterRes = 0.35f) },
                    "THIN" to { f: FxSettings -> f.copy(filterLow = 900f, filterHigh = 20000f, filterRes = 0.1f) },
                ), edit)
                LogSlider("LOW CUT", fx.filterLow, 20f, 2000f, 20f, { if (it <= 20.5f) "OFF" else hz(it) + " Hz" }) { v -> edit { it.copy(filterLow = v) } }
                LogSlider("HIGH CUT", fx.filterHigh, 200f, 20000f, 20000f, { if (it >= 19900f) "OFF" else hz(it) + " Hz" }) { v -> edit { it.copy(filterHigh = v) } }
                LabeledSlider("RESONANCE", pct(fx.filterRes), fx.filterRes, 0f..1f, 0f) { v -> edit { it.copy(filterRes = v) } }
            }
            FxTab.DISTORT -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> FxTab.DISTORT.reset(f) },
                    "WARM" to { f: FxSettings -> f.copy(distDrive = 0.25f, distTone = 0.4f, distMix = 0.5f) },
                    "CRUNCH" to { f: FxSettings -> f.copy(distDrive = 0.55f, distTone = 0.6f, distMix = 1f) },
                    "FUZZ" to { f: FxSettings -> f.copy(distDrive = 1f, distTone = 0.75f, distMix = 1f) },
                ), edit)
                LabeledSlider("DRIVE", pct(fx.distDrive), fx.distDrive, 0f..1f, 0f) { v -> edit { it.copy(distDrive = v) } }
                LabeledSlider("TONE", pct(fx.distTone), fx.distTone, 0f..1f, 0.5f) { v -> edit { it.copy(distTone = v) } }
                LabeledSlider("MIX", pct(fx.distMix), fx.distMix, 0f..1f, 1f) { v -> edit { it.copy(distMix = v) } }
            }
            FxTab.CRUSH -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> FxTab.CRUSH.reset(f) },
                    "12-BIT" to { f: FxSettings -> f.copy(crushBits = 12f, crushDown = 2f, crushMix = 1f) },
                    "8-BIT" to { f: FxSettings -> f.copy(crushBits = 8f, crushDown = 4f, crushMix = 1f) },
                    "GAMEBOY" to { f: FxSettings -> f.copy(crushBits = 5f, crushDown = 6f, crushMix = 1f) },
                    "DESTROYED" to { f: FxSettings -> f.copy(crushBits = 2f, crushDown = 18f, crushMix = 1f) },
                ), edit)
                LabeledSlider("BITS", if (fx.crushBits >= 16f) "OFF" else "${fx.crushBits.roundToInt()} BIT", 17f - fx.crushBits, 1f..16f, 1f, step = 1f) { v -> edit { it.copy(crushBits = 17f - v) } }
                LabeledSlider("DOWNSAMPLE", if (fx.crushDown <= 1f) "OFF" else "÷${fx.crushDown.roundToInt()}", fx.crushDown, 1f..40f, 1f, step = 1f) { v -> edit { it.copy(crushDown = v) } }
                LabeledSlider("MIX", pct(fx.crushMix), fx.crushMix, 0f..1f, 1f) { v -> edit { it.copy(crushMix = v) } }
            }
            FxTab.EARRAPE -> {
                Hazard()
                Presets(listOf(
                    "OFF" to { f: FxSettings -> f.copy(earrape = 0f) },
                    "LOUD" to { f: FxSettings -> f.copy(earrape = 0.35f) },
                    "LOUDER" to { f: FxSettings -> f.copy(earrape = 0.65f) },
                    "DESTROY" to { f: FxSettings -> f.copy(earrape = 1f) },
                ), edit)
                LabeledSlider("AMOUNT", pct(fx.earrape), fx.earrape, 0f..1f, 0f) { v -> edit { it.copy(earrape = v) } }
            }
            FxTab.LOFI -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> f.copy(lofi = 0f) },
                    "DUSTY" to { f: FxSettings -> f.copy(lofi = 0.3f) },
                    "TAPE" to { f: FxSettings -> f.copy(lofi = 0.6f) },
                    "BROKEN" to { f: FxSettings -> f.copy(lofi = 1f) },
                ), edit)
                LabeledSlider("AMOUNT", pct(fx.lofi), fx.lofi, 0f..1f, 0f) { v -> edit { it.copy(lofi = v) } }
            }
            FxTab.CHORUS -> {
                LabeledSlider("MIX", pct(fx.chorusMix), fx.chorusMix, 0f..1f, 0f) { v -> edit { it.copy(chorusMix = v) } }
                LabeledSlider("SPEED", "%.2f Hz".format(fx.chorusRate), fx.chorusRate, 0.1f..3f, 0.8f) { v -> edit { it.copy(chorusRate = v) } }
                LabeledSlider("DEPTH", pct(fx.chorusDepth), fx.chorusDepth, 0f..1f, 0.5f) { v -> edit { it.copy(chorusDepth = v) } }
            }
            FxTab.FLANGER -> {
                LabeledSlider("MIX", pct(fx.flangerMix), fx.flangerMix, 0f..1f, 0f) { v -> edit { it.copy(flangerMix = v) } }
                LabeledSlider("SPEED", "%.2f Hz".format(fx.flangerRate), fx.flangerRate, 0.05f..2f, 0.25f) { v -> edit { it.copy(flangerRate = v) } }
                LabeledSlider("DEPTH", pct(fx.flangerDepth), fx.flangerDepth, 0f..1f, 0.6f) { v -> edit { it.copy(flangerDepth = v) } }
                LabeledSlider("FEEDBACK", signed(fx.flangerFeedback * 100, 0) + "%", fx.flangerFeedback, -0.95f..0.95f, 0.5f) { v -> edit { it.copy(flangerFeedback = v) } }
            }
            FxTab.PHASER -> {
                LabeledSlider("MIX", pct(fx.phaserMix), fx.phaserMix, 0f..1f, 0f) { v -> edit { it.copy(phaserMix = v) } }
                LabeledSlider("SPEED", "%.2f Hz".format(fx.phaserRate), fx.phaserRate, 0.05f..4f, 0.4f) { v -> edit { it.copy(phaserRate = v) } }
                LabeledSlider("DEPTH", pct(fx.phaserDepth), fx.phaserDepth, 0f..1f, 0.7f) { v -> edit { it.copy(phaserDepth = v) } }
                LabeledSlider("FEEDBACK", pct(fx.phaserFeedback), fx.phaserFeedback, 0f..0.9f, 0.4f) { v -> edit { it.copy(phaserFeedback = v) } }
            }
            FxTab.TREMOLO -> {
                LabeledSlider("DEPTH", pct(fx.tremoloDepth), fx.tremoloDepth, 0f..1f, 0f) { v -> edit { it.copy(tremoloDepth = v) } }
                LabeledSlider("SPEED", "%.1f Hz".format(fx.tremoloRate), fx.tremoloRate, 0.5f..16f, 5f) { v -> edit { it.copy(tremoloRate = v) } }
            }
            FxTab.ORBIT -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> f.copy(orbit = 0f) },
                    "SLOW" to { f: FxSettings -> f.copy(orbit = 0.08f) },
                    "MEDIUM" to { f: FxSettings -> f.copy(orbit = 0.15f) },
                    "FAST" to { f: FxSettings -> f.copy(orbit = 0.3f) },
                ), edit)
                LabeledSlider("SPEED", if (fx.orbit <= 0f) "OFF" else "%.2f Hz".format(fx.orbit), fx.orbit, 0f..0.5f, 0f) { v -> edit { it.copy(orbit = if (v < 0.01f) 0f else v) } }
            }
            FxTab.REVERB -> {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("OFF", fx.reverbMix == 0f) { edit { it.copy(reverbMix = 0f) } }
                    REVERB_PRESETS.forEach { r ->
                        val on = fx.reverbMix > 0f && abs(fx.reverbSize - r.size) < 0.01f && abs(fx.reverbDamp - r.damp) < 0.01f
                        Chip(r.name, on) {
                            edit { it.copy(reverbSize = r.size, reverbDamp = r.damp, reverbPre = r.pre, reverbLowCut = r.lowCut, reverbMix = if (it.reverbMix == 0f) 0.3f else it.reverbMix) }
                        }
                    }
                }
                LabeledSlider("MIX", pct(fx.reverbMix), fx.reverbMix, 0f..1f, 0f) { v -> edit { it.copy(reverbMix = v) } }
                LabeledSlider("SIZE", "%.1f s".format(rt60(fx.reverbSize)), fx.reverbSize, 0f..1f, 0.6f) { v -> edit { it.copy(reverbSize = v) } }
                LabeledSlider("DAMP", pct(fx.reverbDamp), fx.reverbDamp, 0f..1f, 0.45f) { v -> edit { it.copy(reverbDamp = v) } }
                LabeledSlider("PRE-DELAY", "${fx.reverbPre.roundToInt()} ms", fx.reverbPre, 0f..150f, 18f) { v -> edit { it.copy(reverbPre = v) } }
                LogSlider("LOW CUT", fx.reverbLowCut, 20f, 600f, 120f, { hz(it) + " Hz" }) { v -> edit { it.copy(reverbLowCut = v) } }
            }
            FxTab.ECHO -> {
                Presets(listOf(
                    "OFF" to { f: FxSettings -> f.copy(echoMix = 0f) },
                    "SLAPBACK" to { f: FxSettings -> f.copy(echoMix = 0.3f, echoTime = 95f, echoFeedback = 0.12f, echoTone = 0.7f, echoPingPong = false) },
                    "DOUBLE" to { f: FxSettings -> f.copy(echoMix = 0.3f, echoTime = 250f, echoFeedback = 0.35f, echoTone = 0.6f, echoPingPong = true) },
                    "DUB" to { f: FxSettings -> f.copy(echoMix = 0.4f, echoTime = 420f, echoFeedback = 0.62f, echoTone = 0.3f, echoPingPong = false) },
                    "CANYON" to { f: FxSettings -> f.copy(echoMix = 0.35f, echoTime = 820f, echoFeedback = 0.5f, echoTone = 0.45f, echoPingPong = true) },
                ), edit)
                LabeledSlider("MIX", pct(fx.echoMix), fx.echoMix, 0f..1f, 0f) { v -> edit { it.copy(echoMix = v) } }
                LabeledSlider("TIME", "${fx.echoTime.roundToInt()} ms", fx.echoTime, 20f..1500f, 350f) { v -> edit { it.copy(echoTime = v) } }
                LabeledSlider("FEEDBACK", pct(fx.echoFeedback), fx.echoFeedback, 0f..0.95f, 0.35f) { v -> edit { it.copy(echoFeedback = v) } }
                LabeledSlider("TONE", pct(fx.echoTone), fx.echoTone, 0f..1f, 0.6f) { v -> edit { it.copy(echoTone = v) } }
                SwitchRow("PING-PONG", "repeats bounce left ↔ right", fx.echoPingPong) { on -> edit { it.copy(echoPingPong = on) } }
            }
            FxTab.WIDTH -> {
                RulerSlider(fx.width, 0f..2f, 1f) { v -> edit { it.copy(width = v) } }
                StepRow(listOf(0f, 0.6f, 1f, 1.5f, 2f), fx.width, { if (it == 0f) "MONO" else pct(it) }) { v -> edit { it.copy(width = v) } }
            }
            FxTab.KARAOKE -> {
                RulerSlider(fx.karaoke, 0f..1f, 0f) { v -> edit { it.copy(karaoke = v) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        Rule(color = pal.line)
    }
}

@Composable
private fun Presets(items: List<Pair<String, (FxSettings) -> FxSettings>>, edit: ((FxSettings) -> FxSettings) -> Unit) {
    val app = SonataApp.instance
    val fx by app.engine.fx.collectAsState()
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (name, fn) -> Chip(name, fn(fx) == fx) { edit(fn) } }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SText(title, Type.monoB, color = pal.ink)
            if (sub != null) SText(sub, Type.small, color = pal.grey)
        }
        Toggle(checked, onChange = onChange)
    }
}

/** Yellow-and-black would break the palette: the hazard tape is accent and ink. */
@Composable
private fun Hazard() {
    val pal = LocalPalette.current
    val live = LocalLive.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clipToBounds()
            .drawBehind {
                drawRect(pal.ink)
                val w = 18.dp.toPx()
                val shift = (live.frame % 60) / 60f * w * 2
                var x = -size.height - w * 2 + shift
                while (x < size.width + size.height) {
                    val p = Path().apply {
                        moveTo(x, size.height); lineTo(x + w, size.height); lineTo(x + w + size.height, 0f); lineTo(x + size.height, 0f); close()
                    }
                    drawPath(p, live.accent)
                    x += w * 2
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        SText(" LOUD · TURN YOUR VOLUME DOWN ", Type.labelB, color = OnAccent, modifier = Modifier.background(pal.ink).padding(horizontal = 6.dp, vertical = 2.dp))
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun LogSlider(label: String, value: Float, min: Float, max: Float, default: Float, fmt: (Float) -> String, onChange: (Float) -> Unit) {
    val lmin = ln(min); val lmax = ln(max)
    fun pos(v: Float) = ((ln(v.coerceIn(min, max)) - lmin) / (lmax - lmin))
    LabeledSlider(label, fmt(value), pos(value), 0f..1f, pos(default)) { p ->
        val v = exp(lmin + p * (lmax - lmin))
        val rounded = when {
            v < 100f -> v.roundToInt().toFloat()
            v < 1000f -> (v / 5f).roundToInt() * 5f
            else -> (v / 50f).roundToInt() * 50f
        }
        onChange(rounded.coerceIn(min, max))
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, default: Float, step: Float = 0f, onChange: (Float) -> Unit) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Label(label, Modifier.width(84.dp))
        SText(value, Type.monoB, color = pal.ink)
    }
    RulerSlider(v, range, default, step = step, onChange = onChange)
}

@Composable
private fun StepRow(steps: List<Float>, value: Float, fmt: (Float) -> String, onPick: (Float) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEach { s -> Chip(fmt(s), abs(value - s) < 0.001f) { onPick(s) } }
    }
}

@Composable
private fun Nudge(minus: String, plus: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PosterButton(minus, Modifier.weight(1f), small = true, filled = false, onClick = onMinus)
        PosterButton(plus, Modifier.weight(1f), small = true, filled = false, onClick = onPlus)
    }
}

@Composable
private fun BuildTicket(b: FxBuild, active: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val m = Modifier.size(width = 148.dp, height = 92.dp).press(scaleTo = 0.94f, onLongClick = onLong, onClick = onClick)
    Column((if (active) m.accentBg() else m.border(1.5.dp, pal.ink)).padding(10.dp)) {
        val c = if (active) OnAccent else pal.ink
        Row {
            SText(if (b.builtIn) "PRESET" else "BUILD", Type.label, color = c)
            Spacer(Modifier.weight(1f))
            if (active) SText("■ ON", Type.labelB, color = c)
        }
        Spacer(Modifier.weight(1f))
        SText(b.name, Type.h3, color = c, maxLines = 2)
        SText(summary(b.fx), Type.label, color = if (active) OnAccent else pal.grey, maxLines = 1)
    }
}

private fun summary(f: FxSettings): String = buildList {
    if (f.rate != 1f) add("${f2(f.rate)}× RATE")
    if (f.tempo != 1f) add("${f2(f.tempo)}×")
    if (f.pitch != 0f) add(signed(f.pitch, 1) + "st")
    if (f.reverbMix > 0f) add("REV ${(f.reverbMix * 100).roundToInt()}")
    if (f.bass > 0f) add("BASS +${f.bass.roundToInt()}")
    if (f.orbit > 0f) add("8D")
    if (f.karaoke > 0f) add("KARAOKE")
    if (f.echoMix > 0f) add("ECHO")
    if (f.chorusMix > 0f) add("CHORUS")
    if (f.flangerMix > 0f) add("FLANGER")
    if (f.phaserMix > 0f) add("PHASER")
    if (f.lofi > 0f) add("LO-FI")
    if (f.distDrive > 0f) add("DIST")
    if (f.crushBits < 16f || f.crushDown > 1f) add("CRUSH")
    if (f.earrape > 0f) add("EARRAPE")
    if (f.filterLow > 20f || f.filterHigh < 20000f) add("FILTER")
}.joinToString(" · ").ifEmpty { "flat" }

@Composable
private fun BuildMenu(b: FxBuild, onDismiss: () -> Unit) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val st by app.engine.state.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    PosterDialog(onDismiss, b.name) {
        Label(summary(b.fx))
        Spacer(Modifier.height(10.dp))
        PosterButton("LOAD", Modifier.fillMaxWidth(), G.PLAY) { app.engine.applyBuild(b); nav.burst(BurstKind.BUILD, b.name, "BUILD LOADED"); onDismiss() }
        Spacer(Modifier.height(8.dp))
        st.current?.let { key ->
            PosterButton("PIN TO PLAYING SONG", Modifier.fillMaxWidth(), G.PIN, filled = false) {
                app.library.pinBuild(key, b.id)
                app.engine.refreshPin()
                nav.toast("PINNED · loads whenever this song plays")
                onDismiss()
            }
            Spacer(Modifier.height(8.dp))
        }
        if (!b.builtIn) {
            PosterButton("SAVE CURRENT SOUND INTO IT", Modifier.fillMaxWidth(), G.SAVE, filled = false) {
                app.library.overwriteBuild(b.id, app.engine.fx.value); nav.burst(BurstKind.STAMP, "UPDATED", b.name); onDismiss()
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosterButton("RENAME", Modifier.weight(1f), filled = false, small = true) { renaming = true }
                PosterButton("DELETE", Modifier.weight(1f), filled = false, small = true) { deleting = true }
            }
        }
    }
    if (renaming) TextPrompt("RENAME BUILD", b.name, "RENAME", onDismiss = { renaming = false }) {
        app.library.renameBuild(b.id, it.uppercase()); renaming = false; onDismiss()
    }
    if (deleting) Confirm("DELETE ${b.name}?", "Songs pinned to it go back to normal.", "DELETE", { deleting = false }) {
        app.library.deleteBuild(b.id); deleting = false; onDismiss()
    }
}

/** Ten vertical faders on graph paper with a live curve through them. */
@Composable
private fun EqPanel(values: List<Float>, enabled: Boolean, onChange: (Int, Float) -> Unit) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val h = LocalHapticFeedback.current
    val bands = FxSettings.EQ_BANDS.size
    val cur by rememberUpdatedState(values)
    val change by rememberUpdatedState(onChange)
    var activeBand by remember { mutableIntStateOf(-1) }
    fun dbAt(y: Float, height: Float): Float {
        val pad = 12f
        val f = ((y - pad) / (height - pad * 2)).coerceIn(0f, 1f)
        var v = 12f - f * 24f
        if (abs(v) < 0.6f) v = 0f
        return (v * 2).roundToInt() / 2f
    }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .gridPaper(12.dp)
                .border(1.dp, pal.ink)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { o ->
                            val b = (o.x / (size.width / bands)).toInt().coerceIn(0, bands - 1)
                            h.performHapticFeedback(HapticFeedbackType.LongPress)
                            change(b, 0f)
                        },
                        onTap = { o ->
                            val b = (o.x / (size.width / bands)).toInt().coerceIn(0, bands - 1)
                            change(b, dbAt(o.y, size.height.toFloat()))
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { o -> activeBand = (o.x / (size.width / bands)).toInt().coerceIn(0, bands - 1) },
                        onDragEnd = { activeBand = -1 },
                        onDragCancel = { activeBand = -1 },
                    ) { change, _ ->
                        change.consume()
                        val b = activeBand
                        if (b >= 0) {
                            val v = dbAt(change.position.y, size.height.toFloat())
                            if (v != cur.getOrElse(b) { 0f }) {
                                if (v == 0f) h.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                change(b, v)
                            }
                        }
                    }
                }
                .drawBehind {
                    val pad = 12f
                    val usable = size.height - pad * 2
                    fun y(db: Float) = pad + (12f - db) / 24f * usable
                    val colW = size.width / bands
                    val zero = y(0f)
                    drawLine(pal.ink.copy(alpha = 0.6f), Offset(0f, zero), Offset(size.width, zero), 1.5f)
                    val accent = if (enabled) live.accent else pal.grey
                    val pts = ArrayList<Offset>(bands)
                    for (i in 0 until bands) {
                        val v = values.getOrElse(i) { 0f }
                        val cx = colW * (i + 0.5f)
                        drawLine(pal.ink.copy(alpha = 0.25f), Offset(cx, pad), Offset(cx, size.height - pad), 1f)
                        val vy = y(v)
                        val bw = colW * 0.34f
                        drawRect(accent.copy(alpha = if (i == activeBand) 1f else 0.85f), Offset(cx - bw / 2, minOf(vy, zero)), Size(bw, abs(vy - zero).coerceAtLeast(2f)))
                        pts += Offset(cx, vy)
                    }
                    val path = Path()
                    pts.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(0f, p.y).also { path.lineTo(p.x, p.y) } else {
                            val prev = pts[i - 1]
                            val mx = (prev.x + p.x) / 2
                            path.cubicTo(mx, prev.y, mx, p.y, p.x, p.y)
                        }
                    }
                    pts.lastOrNull()?.let { path.lineTo(size.width, it.y) }
                    drawPath(path, pal.ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Square))
                    for (p in pts) drawRect(pal.ink, Offset(p.x - 5.dp.toPx(), p.y - 3.dp.toPx()), Size(10.dp.toPx(), 6.dp.toPx()))
                },
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            FxSettings.EQ_BANDS.forEachIndexed { i, f ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    SText(if (f >= 1000) "${(f / 1000).toInt()}K" else f.toInt().toString(), Type.label, color = pal.ink, align = TextAlign.Center)
                    val v = values.getOrElse(i) { 0f }
                    SText(if (v == 0f) "0" else signed(v, 1), Type.label, color = pal.grey, align = TextAlign.Center)
                }
            }
        }
    }
}
