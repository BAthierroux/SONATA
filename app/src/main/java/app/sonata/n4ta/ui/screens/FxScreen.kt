package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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

private val REVERB_PRESETS: List<Triple<String, Float, Float>> = listOf(
    Triple("ROOM", 0.45f, 0.5f),
    Triple("HALL", 0.82f, 0.4f),
    Triple("CATHEDRAL", 0.96f, 0.25f),
    Triple("SLOWED", 0.88f, 0.55f),
)

private fun f2(v: Float) = "%.2f".format(v)
private fun signed(v: Float, d: Int = 2) = (if (v >= 0) "+" else "−") + "%.${d}f".format(abs(v))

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
    val activeId = st.pinned ?: lib.user.activeBuild ?: if (fx.isNeutral) BuiltInBuilds.all.first().id else null
    val active = activeId?.let { app.library.buildById(it) }
    val current = st.current?.let { lib.byKey[it] }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(top = 14.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Squares()
                        Spacer(Modifier.height(6.dp))
                        Label("Figures              01")
                        Label("Primary / secondary  02")
                        Label("Residual             03")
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
                    Column {
                        AText("RACK", Type.h1)
                    }
                    Spacer(Modifier.weight(1f))
                    PosterButton("RESET", small = true, filled = false, glyph = G.UNDO) {
                        app.engine.applyBuild(BuiltInBuilds.all.first())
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
            Column {
                SectionHeader("00", "BUILDS") {
                    PosterButton("SAVE", small = true, glyph = G.SAVE) { saving = true }
                }
                val builds = BuiltInBuilds.all + lib.user.builds.reversed()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(builds, key = { it.id }) { b ->
                        BuildTicket(b, b.id == activeId, onLong = { buildMenu = b }) {
                            app.engine.applyBuild(b)
                            nav.toast("BUILD · ${b.name}")
                        }
                    }
                }
                Label("tap to load · hold for options (rename, pin to a song…)", Modifier.padding(top = 6.dp))
            }
        }

        // ------------------------------------------------ speed
        item("tempo") {
            Module("01", "TEMPO", readout = f2(fx.tempo) + "×", sub = "speed, same pitch", onReset = { edit { it.copy(tempo = 1f) } }) {
                RulerSlider(fx.tempo, 0.25f..3f, 1f) { v -> edit { it.copy(tempo = v) } }
                StepRow(listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f), fx.tempo, { f2(it) }) { v -> edit { it.copy(tempo = v) } }
                Nudge("−0.01", "+0.01", { edit { it.copy(tempo = ((it.tempo - 0.01f) * 100).roundToInt() / 100f) } }, { edit { it.copy(tempo = ((it.tempo + 0.01f) * 100).roundToInt() / 100f) } })
            }
        }
        item("pitch") {
            val semis = fx.pitch
            Module("02", "PITCH", readout = signed(semis) + " st", sub = "fluid — every cent counts, tempo stays", onReset = { edit { it.copy(pitch = 0f) } }) {
                RulerSlider(semis, -12f..12f, 0f, ticks = 48) { v -> edit { it.copy(pitch = v) } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PosterButton("−1 ST", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch - 1f).coerceAtLeast(-12f)) } }
                    PosterButton("−5 ¢", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch - 0.05f).coerceAtLeast(-12f)) } }
                    PosterButton("+5 ¢", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch + 0.05f).coerceAtMost(12f)) } }
                    PosterButton("+1 ST", Modifier.weight(1f), small = true, filled = false) { edit { it.copy(pitch = (it.pitch + 1f).coerceAtMost(12f)) } }
                }
            }
        }
        item("rate") {
            Module("03", "RATE", readout = f2(fx.rate) + "×", sub = "vinyl style: speed + pitch together (nightcore / slowed)", onReset = { edit { it.copy(rate = 1f) } }) {
                RulerSlider(fx.rate, 0.5f..2f, 1f) { v -> edit { it.copy(rate = v) } }
                StepRow(listOf(0.8f, 0.85f, 0.9f, 1f, 1.15f, 1.25f, 1.35f), fx.rate, { f2(it) }) { v -> edit { it.copy(rate = v) } }
            }
        }

        // ------------------------------------------------ EQ
        item("eq") {
            Module("04", "EQUALIZER", readout = if (fx.eqOn) "ON" else "OFF", sub = "drag the bars · double-tap one to zero it", onReset = { edit { it.copy(eq = List(10) { 0f }, preamp = 0f) } }, right = {
                Toggle(fx.eqOn) { on -> edit { it.copy(eqOn = on) } }
            }) {
                EqPanel(fx.eq, fx.eqOn) { i, v -> edit { f -> f.copy(eq = f.eq.toMutableList().also { l -> while (l.size < 10) l.add(0f); l[i] = v }) } }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EQ_PRESETS.forEach { (name, curve) ->
                        Chip(name, fx.eq == curve) { edit { it.copy(eq = curve, eqOn = true) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("PREAMP", Modifier.width(64.dp))
                    SText(signed(fx.preamp, 1) + " dB", Type.monoB, color = pal.ink)
                }
                RulerSlider(fx.preamp, -12f..12f, 0f, ticks = 24) { v -> edit { it.copy(preamp = v) } }
            }
        }
        item("bass") {
            Module("05", "BASS BOOST", readout = "+" + "%.1f".format(fx.bass) + " dB", sub = "low shelf at 95 Hz", onReset = { edit { it.copy(bass = 0f) } }) {
                RulerSlider(fx.bass, 0f..15f, 0f, ticks = 30) { v -> edit { it.copy(bass = v) } }
            }
        }

        // ------------------------------------------------ reverb
        item("reverb") {
            Module("06", "REVERB", readout = "${(fx.reverbMix * 100).roundToInt()}%", sub = "space around the sound", onReset = { edit { it.copy(reverbMix = 0f, reverbSize = 0.6f, reverbDamp = 0.45f) } }) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("OFF", fx.reverbMix == 0f) { edit { it.copy(reverbMix = 0f) } }
                    REVERB_PRESETS.forEach { (n, size, damp) ->
                        Chip(n, fx.reverbMix > 0f && abs(fx.reverbSize - size) < 0.01f && abs(fx.reverbDamp - damp) < 0.01f) {
                            edit { it.copy(reverbSize = size, reverbDamp = damp, reverbMix = if (it.reverbMix == 0f) 0.3f else it.reverbMix) }
                        }
                    }
                }
                LabeledSlider("MIX", "${(fx.reverbMix * 100).roundToInt()}%", fx.reverbMix, 0f..1f, 0f) { v -> edit { it.copy(reverbMix = v) } }
                LabeledSlider("SIZE", "${(fx.reverbSize * 100).roundToInt()}", fx.reverbSize, 0f..1f, 0.6f) { v -> edit { it.copy(reverbSize = v) } }
                LabeledSlider("DAMP", "${(fx.reverbDamp * 100).roundToInt()}", fx.reverbDamp, 0f..1f, 0.45f) { v -> edit { it.copy(reverbDamp = v) } }
            }
        }

        // ------------------------------------------------ space
        item("space") {
            Module("07", "SPACE", readout = if (fx.orbit > 0f) "8D" else "${(fx.width * 100).roundToInt()}%", sub = "stereo width · 8D orbit (headphones!)", onReset = { edit { it.copy(width = 1f, orbit = 0f) } }) {
                LabeledSlider("WIDTH", "${(fx.width * 100).roundToInt()}%", fx.width, 0f..2f, 1f) { v -> edit { it.copy(width = v) } }
                LabeledSlider("8D", if (fx.orbit <= 0f) "OFF" else "%.2f Hz".format(fx.orbit), fx.orbit, 0f..0.5f, 0f) { v -> edit { it.copy(orbit = if (v < 0.01f) 0f else v) } }
            }
        }
        item("karaoke") {
            Module("08", "KARAOKE", readout = "${(fx.karaoke * 100).roundToInt()}%", sub = "pulls centred vocals down (works best on studio mixes)", onReset = { edit { it.copy(karaoke = 0f) } }) {
                RulerSlider(fx.karaoke, 0f..1f, 0f) { v -> edit { it.copy(karaoke = v) } }
            }
        }

        // ------------------------------------------------ render
        item("render") {
            Column {
                SectionHeader("09", "RENDER")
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
            nav.toast("SAVED BUILD · ${name.uppercase()}")
            saving = false
        }
    }
    buildMenu?.let { b -> BuildMenu(b) { buildMenu = null } }
}

@Composable
private fun Module(
    index: String,
    title: String,
    readout: String,
    sub: String,
    onReset: () -> Unit,
    right: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val pal = LocalPalette.current
    Column(Modifier.padding(top = 4.dp)) {
        SectionHeader(index, title) {
            if (right != null) {
                right()
                Spacer(Modifier.width(8.dp))
            }
            IconBox(G.UNDO, size = 32.dp, iconSize = 16.dp, tint = pal.grey, onClick = onReset)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            AText(readout, Type.h1)
            Spacer(Modifier.width(10.dp))
            SText(sub, Type.small, color = pal.grey, modifier = Modifier.weight(1f).padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(4.dp))
        content()
        Spacer(Modifier.height(6.dp))
        Rule(color = pal.line)
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, default: Float, onChange: (Float) -> Unit) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Label(label, Modifier.width(56.dp))
        SText(value, Type.monoB, color = pal.ink)
    }
    RulerSlider(v, range, default, onChange = onChange)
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
        PosterButton("LOAD", Modifier.fillMaxWidth(), G.PLAY) { app.engine.applyBuild(b); onDismiss() }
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
                app.library.overwriteBuild(b.id, app.engine.fx.value); nav.toast("UPDATED · ${b.name}"); onDismiss()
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
