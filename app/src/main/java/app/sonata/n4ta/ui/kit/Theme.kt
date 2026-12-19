package app.sonata.n4ta.ui.kit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import app.sonata.n4ta.R
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.Settings
import app.sonata.n4ta.data.ThemeMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** The fixed neutrals. These never move — only the accent does. */
@Stable
data class Palette(
    val paper: Color,
    val paper2: Color,
    val paper3: Color,
    val ink: Color,
    val grey: Color,
    val line: Color,
    val isInk: Boolean,
)

val PaperPalette = Palette(
    paper = Color(0xFFE8E5DF),
    paper2 = Color(0xFFDDD9D1),
    paper3 = Color(0xFFD0CBC2),
    ink = Color(0xFF141414),
    grey = Color(0xFF85817A),
    line = Color(0x26141414),
    isInk = false,
)

val InkPalette = Palette(
    paper = Color(0xFF101010),
    paper2 = Color(0xFF1A1A1A),
    paper3 = Color(0xFF252525),
    ink = Color(0xFFE8E5DF),
    grey = Color(0xFF8C8882),
    line = Color(0x2EE8E5DF),
    isInk = true,
)

/** Always-light paper colour, for text that sits on an accent block. */
val OnAccent = Color(0xFFF3F0EA)

/**
 * Live values that change every frame. Read them ONLY inside draw lambdas
 * (drawBehind, Canvas, graphicsLayer, ColorProducer) so only pixels are redrawn.
 */
@Stable
class Live {
    var accent by mutableStateOf(Color(0xFFE3242B))
    var accentBase by mutableStateOf(Color(0xFFE3242B))
    /** 0..1, how hard the song is hitting right now (already scaled by the pulse setting) */
    var pulse by mutableFloatStateOf(0f)
    /** 0..1, a sharp spike on each beat that falls away in ~150 ms */
    var kick by mutableFloatStateOf(0f)
    /** 0..1, slow loudness, for big shapes that should breathe rather than jump */
    var level by mutableFloatStateOf(0f)
    /** counts beats; effects that fire once per beat key on it */
    var beat by mutableIntStateOf(0)
    /** wall-clock ms of the last beat */
    var beatAt by mutableLongStateOf(0L)
    var frame by mutableIntStateOf(0)
    var positionMs by mutableLongStateOf(0L)
    var hue by mutableFloatStateOf(Accent.BASE_HUE)
}

val LocalPalette = staticCompositionLocalOf { PaperPalette }
val LocalLive = staticCompositionLocalOf { Live() }
val LocalSettings = staticCompositionLocalOf { Settings() }

object Fonts {
    val anton = FontFamily(Font(R.font.anton))
    val inter = FontFamily(
        Font(R.font.intertight_extralight, FontWeight.ExtraLight),
        Font(R.font.intertight_regular, FontWeight.Normal),
        Font(R.font.intertight_semibold, FontWeight.SemiBold),
        Font(R.font.intertight_extrabold, FontWeight.ExtraBold),
    )
    val mono = FontFamily(
        Font(R.font.jbmono_regular, FontWeight.Normal),
        Font(R.font.jbmono_bold, FontWeight.Bold),
    )
    val serif = FontFamily(Font(R.font.instrumentserif))
    val logo = FontFamily(Font(R.font.delagothic_subset))
}

private val tight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

object Type {
    val logo = TextStyle(fontFamily = Fonts.logo, fontSize = 44.sp, lineHeight = 44.sp, lineHeightStyle = tight)
    val hero = TextStyle(fontFamily = Fonts.anton, fontSize = 68.sp, lineHeight = 64.sp, letterSpacing = (-0.5).sp, lineHeightStyle = tight)
    val h1 = TextStyle(fontFamily = Fonts.anton, fontSize = 40.sp, lineHeight = 40.sp, lineHeightStyle = tight)
    val h2 = TextStyle(fontFamily = Fonts.anton, fontSize = 26.sp, lineHeight = 27.sp, lineHeightStyle = tight)
    val h3 = TextStyle(fontFamily = Fonts.anton, fontSize = 19.sp, lineHeight = 21.sp, lineHeightStyle = tight)
    val title = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, lineHeight = 19.sp)
    val body = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp)
    val bodyB = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
    val small = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 15.sp)
    val thin = TextStyle(fontFamily = Fonts.inter, fontWeight = FontWeight.ExtraLight, fontSize = 64.sp, lineHeight = 60.sp, letterSpacing = (-1).sp)
    val label = TextStyle(fontFamily = Fonts.mono, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.4.sp)
    val labelB = TextStyle(fontFamily = Fonts.mono, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.6.sp)
    val mono = TextStyle(fontFamily = Fonts.mono, fontSize = 13.sp, lineHeight = 16.sp)
    val monoB = TextStyle(fontFamily = Fonts.mono, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp)
    val serif = TextStyle(fontFamily = Fonts.serif, fontSize = 40.sp, lineHeight = 38.sp)
}

@Composable
fun SonataTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.PAPER -> false
        ThemeMode.INK -> true
        ThemeMode.AUTO -> isSystemInDarkTheme()
    }
    val palette = if (dark) InkPalette else PaperPalette
    val live = remember { Live() }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalLive provides live,
        LocalSettings provides settings,
    ) {
        LiveDriver(live, settings, dark)
        content()
    }
}

/**
 * Runs every frame: moves the accent hue with the clock and makes it breathe with the beat
 * using the song's pulse map at the exact playback position.
 */
@Composable
private fun LiveDriver(live: Live, settings: Settings, dark: Boolean) {
    val s by rememberUpdatedState(settings)
    val isDark by rememberUpdatedState(dark)
    LaunchedEffect(live) {
        val app = SonataApp.instance
        var env = 0f
        var kick = 0f
        var level = 0f
        var floor = 0.2f
        var lastPunch = 0f
        var lastBeatMs = 0L
        var lastNanos = 0L
        var lastHueWrite = 0L
        while (true) {
            // when nothing is playing and the pulse has settled, tick slowly to save battery
            if (!app.engine.player.isPlaying && env < 0.002f && kick < 0.002f) {
                kotlinx.coroutines.delay(110)
                lastNanos = 0L
            }
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1e9f).coerceIn(0.001f, 0.1f)
                lastNanos = now
                val engine = app.engine
                val playing = engine.player.isPlaying
                val st = s
                val ms = System.currentTimeMillis()
                var target = 0f
                var punch = 0f
                var loud = 0f
                val pos = engine.positionMs()
                if (pos != live.positionMs) live.positionMs = pos
                if (playing) {
                    val map = app.pulse.current.value
                    if (map != null) {
                        punch = map.punchAt(pos + 40)
                        loud = map.levelAt(pos + 40)
                        target = map.energyAt(pos + 40)
                    } else {
                        // no analysis yet: a steady 120 bpm throb so it still feels alive
                        val ph = (ms % 500L) / 500f
                        punch = exp(-ph * 9f)
                        loud = 0.5f
                        target = punch * 0.6f
                    }
                    live.frame++
                }
                // beats: punch jumping clearly above its own recent floor
                floor += (punch - floor) * (1f - exp(-dt / 0.9f))
                val rising = punch - lastPunch
                lastPunch = punch
                if (playing && punch > floor * 1.25f + 0.12f && rising > 0.035f && ms - lastBeatMs > 180) {
                    lastBeatMs = ms
                    kick = 1f
                    live.beat++
                    live.beatAt = ms
                } else {
                    kick *= exp(-dt / 0.15f)
                }
                level += (loud - level) * (1f - exp(-dt / 0.35f))
                // fast attack, quick decay: reads as a hit, not a breath
                env = if (target > env) env + (target - env) * 0.8f else env * exp(-dt / 0.16f)

                // 60% (the default) is already a strong pulse; 100% goes all out
                val strength = if (st.reduceMotion) 0f else (st.pulse.coerceIn(0f, 1f) / 0.6f).coerceAtMost(1.67f)
                val shaped = (env * 1.35f).coerceAtMost(1f)
                val p = (shaped * strength).coerceIn(0f, 1f)
                val k = (kick * strength).coerceIn(0f, 1f)
                val lv = (level * strength).coerceIn(0f, 1f)
                if (abs(p - live.pulse) > 0.002f || (p == 0f && live.pulse != 0f)) live.pulse = p
                if (abs(k - live.kick) > 0.002f || (k == 0f && live.kick != 0f)) live.kick = k
                if (abs(lv - live.level) > 0.004f || (lv == 0f && live.level != 0f)) live.level = lv

                if (playing || ms - lastHueWrite > 90) {
                    lastHueWrite = ms
                    val hue = Accent.hueAt(ms, st)
                    live.hue = hue
                    val base = Color(Accent.argb(hue, isDark))
                    live.accentBase = base
                    live.accent = Color(Accent.argb(hue, isDark, (p * 0.7f + k * 0.5f).coerceAtMost(1f)))
                }
            }
        }
    }
}
