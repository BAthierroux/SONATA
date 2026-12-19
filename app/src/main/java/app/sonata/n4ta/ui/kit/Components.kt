@file:OptIn(ExperimentalFoundationApi::class)

package app.sonata.n4ta.ui.kit

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// ------------------------------------------------------------------ text

@Composable
fun SText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.ink,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (align != null) style.copy(color = color, textAlign = align) else style.copy(color = color),
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** Text in the live accent colour (redraws only, never recomposes). */
@Composable
fun AText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    base: Boolean = false,
) {
    val live = LocalLive.current
    BasicText(
        text = text,
        modifier = modifier,
        style = if (align != null) style.copy(textAlign = align) else style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        color = { if (base) live.accentBase else live.accent },
    )
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.grey, bold: Boolean = false) {
    SText(text.uppercase(), if (bold) Type.labelB else Type.label, modifier, color, maxLines = 1)
}

/**
 * A big poster title that never breaks inside a word: the type shrinks until the longest word
 * fits on its own line and the whole title fits in [maxLines].
 */
@Composable
fun FitTitle(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.ink,
    maxLines: Int = 3,
    minSize: TextUnit = 26.sp,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxW = constraints.maxWidth
        val sized = remember(text, maxW, style) {
            if (!constraints.hasBoundedWidth) return@remember style
            val words = text.split(' ', '\n').filter { it.isNotEmpty() }
            var size = style.fontSize.value
            var st = style
            while (size > minSize.value) {
                st = style.copy(fontSize = size.sp, lineHeight = (size * style.lineHeight.value / style.fontSize.value).sp)
                val wordsFit = words.all { measurer.measure(it, st, softWrap = false, maxLines = 1).size.width <= maxW }
                val lines = measurer.measure(text, st, constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxW)).lineCount
                if (wordsFit && lines <= maxLines) break
                size -= 3f
            }
            st
        }
        SText(text, sized, color = color, maxLines = maxLines)
    }
}

/** ソN4TA! — ソ in the accent, N4TA! in ink, never wider than the space it gets. */
@Composable
fun Logo(modifier: Modifier = Modifier, maxSize: TextUnit = 88.sp) {
    val pal = LocalPalette.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val ref = remember { Type.logo.copy(fontSize = 100.sp, lineHeight = 100.sp) }
        val refW = remember(measurer) { measurer.measure("ソN4TA!", ref, softWrap = false, maxLines = 1).size.width.coerceAtLeast(1) }
        val fit = if (constraints.hasBoundedWidth) 100f * constraints.maxWidth / refW * 0.97f else maxSize.value
        val sz = minOf(maxSize.value, fit)
        val style = Type.logo.copy(fontSize = sz.sp, lineHeight = sz.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            AText("ソ", style, maxLines = 1, base = true)
            SText("N4TA!", style, color = pal.ink, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}

@Composable
fun Marquee(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalPalette.current.ink, accent: Boolean = false) {
    val reduce = LocalSettings.current.reduceMotion
    val m = if (reduce) modifier else modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1800, repeatDelayMillis = 2500)
    if (accent) AText(text, style, m, maxLines = 1) else SText(text, style, m, color, maxLines = 1, overflow = TextOverflow.Clip)
}

// ------------------------------------------------------------------ modifiers

/** Fills the background with the live accent. */
@Composable
fun Modifier.accentBg(alpha: Float = 1f, base: Boolean = false): Modifier {
    val live = LocalLive.current
    return this.drawBehind { drawRect(if (base) live.accentBase else live.accent, alpha = alpha) }
}

/** Press feedback: a quick squash, haptic tick. */
@Composable
fun Modifier.press(
    onLongClick: (() -> Unit)? = null,
    haptic: Boolean = true,
    scaleTo: Float = 0.94f,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) scaleTo else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "press")
    val h = LocalHapticFeedback.current
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            onLongClick = onLongClick?.let { lc -> { if (haptic) h.performHapticFeedback(HapticFeedbackType.LongPress); lc() } },
            onClick = { if (haptic) h.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() },
        )
}

/** Graph paper, like the right side of the poster. */
@Composable
fun Modifier.gridPaper(cell: Dp = 18.dp, alpha: Float = 1f): Modifier {
    val line = LocalPalette.current.line
    return this.drawBehind {
        val c = cell.toPx()
        var x = 0f
        while (x < size.width) { drawLine(line.copy(alpha = line.alpha * alpha), Offset(x, 0f), Offset(x, size.height), 1f); x += c }
        var y = 0f
        while (y < size.height) { drawLine(line.copy(alpha = line.alpha * alpha), Offset(0f, y), Offset(size.width, y), 1f); y += c }
    }
}

/** Static film grain over everything. */
@Composable
fun Modifier.grain(enabled: Boolean): Modifier {
    if (!enabled) return this
    val ink = LocalPalette.current.isInk
    val bmp = remember(ink) {
        val n = 160
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(42)
        val px = IntArray(n * n) {
            val v = rnd.nextInt(256)
            val a = (rnd.nextFloat() * rnd.nextFloat() * 255).toInt()
            if (ink) (a shl 24) or (v shl 16) or (v shl 8) or v else (a shl 24) or ((v / 3) shl 16) or ((v / 3) shl 8) or (v / 3)
        }
        b.setPixels(px, 0, n, 0, 0, n, n)
        b.asImageBitmap()
    }
    return this.drawWithCache {
        val brush = ShaderBrush(ImageShader(bmp, TileMode.Repeated, TileMode.Repeated))
        onDrawWithContent {
            drawContent()
            drawRect(brush, alpha = if (ink) 0.07f else 0.09f)
        }
    }
}

/** A thin accent "detection box" with a tag, like the tracked figures in the poster. */
@Composable
fun Modifier.detectBox(tag: String, show: Boolean = true): Modifier {
    if (!show) return this
    val live = LocalLive.current
    val measurer = rememberTextMeasurer()
    val style = Type.label.copy(fontSize = 8.sp)
    return this.drawWithCache {
        val layout = measurer.measure(tag, style)
        onDrawWithContent {
            drawContent()
            val c = live.accent
            drawRect(c, style = Stroke(1.2.dp.toPx()))
            drawText(layout, color = c, topLeft = Offset(3.dp.toPx(), -layout.size.height - 1.dp.toPx()))
        }
    }
}

/** Corner crop marks. */
@Composable
fun Modifier.cropMarks(len: Dp = 10.dp, inset: Dp = 0.dp): Modifier {
    val ink = LocalPalette.current.ink
    return this.drawBehind {
        val l = len.toPx(); val i = inset.toPx(); val w = 1.dp.toPx()
        val r = size.width - i; val b = size.height - i
        drawLine(ink, Offset(i, i), Offset(i + l, i), w); drawLine(ink, Offset(i, i), Offset(i, i + l), w)
        drawLine(ink, Offset(r, i), Offset(r - l, i), w); drawLine(ink, Offset(r, i), Offset(r, i + l), w)
        drawLine(ink, Offset(i, b), Offset(i + l, b), w); drawLine(ink, Offset(i, b), Offset(i, b - l), w)
        drawLine(ink, Offset(r, b), Offset(r - l, b), w); drawLine(ink, Offset(r, b), Offset(r, b - l), w)
    }
}

// ------------------------------------------------------------------ small pieces

@Composable
fun Squares(n: Int = 3, size: Dp = 6.dp, gap: Dp = 5.dp, modifier: Modifier = Modifier) {
    val live = LocalLive.current
    Canvas(modifier.size(width = size * n + gap * (n - 1), height = size)) {
        val s = size.toPx(); val g = gap.toPx()
        for (i in 0 until n) drawRect(live.accent, Offset(i * (s + g), 0f), Size(s, s))
    }
}

@Composable
fun Rule(modifier: Modifier = Modifier, color: Color = LocalPalette.current.ink, thickness: Dp = 1.dp) {
    Box(modifier.fillMaxWidth().height(thickness).background(color))
}

@Composable
fun AccentRule(modifier: Modifier = Modifier, thickness: Dp = 3.dp) {
    Box(modifier.fillMaxWidth().height(thickness).accentBg())
}

@Composable
fun SectionHeader(index: String, title: String, modifier: Modifier = Modifier, right: @Composable (() -> Unit)? = null) {
    val pal = LocalPalette.current
    Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        AText(index, Type.labelB)
        Spacer(Modifier.width(8.dp))
        SText(title.uppercase(), Type.h3, color = pal.ink, maxLines = 1, modifier = Modifier.weight(1f))
        right?.invoke()
    }
}

@Composable
fun PosterButton(
    text: String,
    modifier: Modifier = Modifier,
    glyph: G? = null,
    filled: Boolean = true,
    small: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val pal = LocalPalette.current
    val h = if (small) 34.dp else 46.dp
    val base = modifier
        .heightIn(min = h)
        .press(onLongClick = onLongClick, onClick = onClick)
    val styled = if (filled) base.accentBg() else base.border(1.5.dp, pal.ink)
    Row(
        styled.padding(horizontal = if (small) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            Glyph(glyph, size = if (small) 16.dp else 20.dp, tint = if (filled) OnAccent else pal.ink)
            Spacer(Modifier.width(8.dp))
        }
        SText(text.uppercase(), if (small) Type.labelB else Type.monoB, color = if (filled) OnAccent else pal.ink, maxLines = 1)
    }
}

@Composable
fun IconBox(
    g: G,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color? = LocalPalette.current.ink,
    filled: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val m = modifier.size(size).press(onLongClick = onLongClick, onClick = onClick)
    Box(if (filled) m.accentBg() else m, contentAlignment = Alignment.Center) {
        Glyph(g, size = iconSize, tint = if (filled) OnAccent else tint)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val m = modifier.height(30.dp).press(onLongClick = onLongClick, scaleTo = 0.92f, onClick = onClick)
    Box(
        (if (selected) m.accentBg() else m.border(1.dp, pal.ink.copy(alpha = 0.55f))).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        SText(text.uppercase(), Type.labelB, color = if (selected) OnAccent else pal.ink, maxLines = 1)
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val pal = LocalPalette.current
    Row(modifier.fillMaxWidth().border(1.dp, pal.ink)) {
        options.forEachIndexed { i, (v, label) ->
            val sel = v == selected
            val m = Modifier.weight(1f).height(36.dp).press(scaleTo = 0.96f) { onSelect(v) }
            Box((if (sel) m.accentBg() else m), contentAlignment = Alignment.Center) {
                SText(label.uppercase(), Type.labelB, color = if (sel) OnAccent else pal.ink, maxLines = 1)
            }
            if (i < options.lastIndex) Box(Modifier.width(1.dp).height(36.dp).background(pal.ink))
        }
    }
}

@Composable
fun Toggle(checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val pal = LocalPalette.current
    val t by animateFloatAsState(if (checked) 1f else 0f, spring(0.6f, 700f), label = "toggle")
    val live = LocalLive.current
    Box(
        modifier
            .size(width = 48.dp, height = 26.dp)
            .border(1.5.dp, pal.ink)
            .press(scaleTo = 0.92f) { onChange(!checked) }
            .drawBehind {
                val pad = 4.dp.toPx()
                val knob = size.height - pad * 2
                val x = pad + (size.width - pad * 2 - knob) * t
                if (t > 0f) drawRect(live.accent.copy(alpha = t * 0.25f))
                drawRect(if (checked) live.accent else pal.ink, Offset(x, pad), Size(knob, knob))
            },
    )
}

@Composable
fun SettingRow(title: String, sub: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    val pal = LocalPalette.current
    val m = if (onClick != null) modifier.press(scaleTo = 0.98f, onClick = onClick) else modifier
    Row(m.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SText(title, Type.bodyB, color = pal.ink)
            if (sub != null) SText(sub, Type.small, color = pal.grey)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

// ------------------------------------------------------------------ ruler slider

/**
 * Horizontal slider drawn like a printed ruler. Fluid (no steps) unless [step] > 0.
 * Double tap resets to [default]. Fills from the default value outwards.
 */
@Composable
fun RulerSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    default: Float,
    modifier: Modifier = Modifier,
    step: Float = 0f,
    ticks: Int = 40,
    onChange: (Float) -> Unit,
) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val h = LocalHapticFeedback.current
    var width by remember { mutableFloatStateOf(1f) }
    val cur by androidx.compose.runtime.rememberUpdatedState(value)
    fun toValue(x: Float): Float {
        val f = (x / width).coerceIn(0f, 1f)
        var v = range.start + f * (range.endInclusive - range.start)
        if (step > 0f) v = (v / step).roundToInt() * step
        // gentle snap to the default
        if (abs(v - default) < (range.endInclusive - range.start) * 0.012f) v = default
        return v.coerceIn(range.start, range.endInclusive)
    }
    fun emit(v: Float) {
        if ((cur - default) * (v - default) <= 0f && v != cur && (v == default)) h.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChange(v)
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(range, default, step) {
                detectTapGestures(
                    onDoubleTap = { h.performHapticFeedback(HapticFeedbackType.LongPress); onChange(default) },
                    onTap = { emit(toValue(it.x)) },
                )
            }
            .pointerInput(range, default, step) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    emit(toValue(change.position.x))
                }
            }
            .drawBehind {
                val span = range.endInclusive - range.start
                val mid = size.height * 0.62f
                // ticks
                for (i in 0..ticks) {
                    val x = size.width * i / ticks
                    val major = i % 5 == 0
                    val th = if (major) 10.dp.toPx() else 5.dp.toPx()
                    drawLine(pal.ink.copy(alpha = if (major) 0.7f else 0.35f), Offset(x, mid - th), Offset(x, mid), 1f)
                }
                drawLine(pal.ink, Offset(0f, mid), Offset(size.width, mid), 1.5f)
                val fx = ((value - range.start) / span).coerceIn(0f, 1f) * size.width
                val dx = ((default - range.start) / span).coerceIn(0f, 1f) * size.width
                val bar = 6.dp.toPx()
                drawRect(live.accent, Offset(minOf(fx, dx), mid), Size(abs(fx - dx), bar))
                // default marker
                drawRect(pal.ink, Offset(dx - 1f, mid - 14.dp.toPx()), Size(2f, 14.dp.toPx()))
                // thumb
                val tw = 10.dp.toPx(); val thh = 22.dp.toPx()
                drawRect(pal.ink, Offset(fx - tw / 2, mid - thh * 0.62f), Size(tw, thh))
                drawRect(live.accent, Offset(fx - tw / 2 + 2.dp.toPx(), mid - thh * 0.62f + 2.dp.toPx()), Size(tw - 4.dp.toPx(), 4.dp.toPx()))
            },
    )
}

// ------------------------------------------------------------------ swipe to hide

/**
 * Swipe a row all the way left to hide the song. Past the threshold the stamp fills in;
 * let go and the row slides out.
 */
@Composable
fun SwipeToHide(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = "HIDE",
    onHide: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!enabled) {
        Box(modifier, content = content)
        return
    }
    val pal = LocalPalette.current
    val live = LocalLive.current
    val h = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    var armed by remember { mutableStateOf(false) }
    val threshold = 0.55f
    val measurer = rememberTextMeasurer()
    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .drawWithCache {
                val stamp = measurer.measure(label, Type.h2)
                onDrawBehind {
                    val o = -offset.value
                    if (o > 1f) {
                        val f = (o / (width * threshold)).coerceIn(0f, 1f)
                        drawRect(if (f >= 1f) live.accent else pal.paper3, Offset(size.width - o, 0f), Size(o, size.height))
                        val tx = size.width - minOf(o, stamp.size.width + 24.dp.toPx()) + 12.dp.toPx()
                        drawText(stamp, color = if (f >= 1f) OnAccent else pal.ink.copy(alpha = 0.3f + 0.7f * f), topLeft = Offset(tx, (size.height - stamp.size.height) / 2))
                    }
                }
            }
            .pointerInput(enabled) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (-offset.value > width * threshold) {
                                offset.animateTo(-width, tween(160))
                                onHide()
                                offset.snapTo(0f)
                            } else {
                                offset.animateTo(0f, spring(0.7f, 500f))
                            }
                            armed = false
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f); armed = false } },
                ) { change, delta ->
                    val next = (offset.value + delta).coerceIn(-width, 0f)
                    if (next < 0f || offset.value < 0f) change.consume()
                    scope.launch { offset.snapTo(next) }
                    val nowArmed = -next > width * threshold
                    if (nowArmed != armed) {
                        armed = nowArmed
                        h.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            },
    ) {
        // see-through so the poster backdrop shows behind the list
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }, content = content)
    }
}

// ------------------------------------------------------------------ vertical title

/** Big thin title running up the side, like "Fade into you". Auto-sizes to fit. */
@Composable
fun VerticalTitle(text: String, modifier: Modifier = Modifier, maxSize: Float = 92f, style: TextStyle = Type.thin) {
    val measurer = rememberTextMeasurer()
    val live = LocalLive.current
    Box(
        modifier.drawWithCache {
            val along = size.height.toInt().coerceAtLeast(1)
            val across = size.width
            fun measureAt(fs: Float) = measurer.measure(
                text,
                style.copy(fontSize = fs.sp, lineHeight = (fs * 0.92f).sp),
                maxLines = 2,
                constraints = Constraints(maxWidth = along),
            )
            var fs = maxSize
            var layout = measureAt(fs)
            while ((layout.hasVisualOverflow || layout.size.height > across) && fs > 16f) {
                fs *= 0.9f
                layout = measureAt(fs)
            }
            val l = layout
            onDrawBehind {
                // rotated -90°: reads bottom to top, hugging the right edge
                withTransform({
                    translate(size.width - l.size.height, size.height)
                    rotate(-90f, pivot = Offset.Zero)
                }) {
                    drawText(l, color = live.accent)
                }
            }
        },
    )
}

// ------------------------------------------------------------------ dialogs

@Composable
fun PosterDialog(onDismiss: () -> Unit, title: String, index: String = "■", content: @Composable () -> Unit) {
    val pal = LocalPalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(20.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .background(pal.paper)
                .border(1.5.dp, pal.ink)
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AText(index, Type.labelB)
                Spacer(Modifier.width(8.dp))
                SText(title.uppercase(), Type.h2, color = pal.ink, modifier = Modifier.weight(1f), maxLines = 2)
                IconBox(G.CLOSE, size = 36.dp, iconSize = 18.dp, onClick = onDismiss)
            }
            AccentRule(Modifier.padding(vertical = 10.dp))
            content()
        }
    }
}

@Composable
fun TextPrompt(title: String, initial: String = "", confirm: String = "SAVE", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val pal = LocalPalette.current
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    PosterDialog(onDismiss, title) {
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(60) },
            singleLine = true,
            textStyle = Type.h2.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.ink),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onConfirm(text.trim()) }),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, pal.ink)
                .padding(12.dp)
                .focusRequester(focus),
        )
        Spacer(Modifier.height(14.dp))
        PosterButton(confirm, Modifier.fillMaxWidth()) { if (text.isNotBlank()) onConfirm(text.trim()) }
    }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
}

@Composable
fun Confirm(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val pal = LocalPalette.current
    PosterDialog(onDismiss, title) {
        SText(body, Type.body, color = pal.ink)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PosterButton("CANCEL", Modifier.weight(1f), filled = false, onClick = onDismiss)
            PosterButton(confirm, Modifier.weight(1f), onClick = onConfirm)
        }
    }
}

// ------------------------------------------------------------------ formatting

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** "23H 41M" style for totals. */
fun fmtTotal(ms: Long): String {
    val m = ms / 60000
    val h = m / 60
    return when {
        h >= 100 -> "${h}H"
        h > 0 -> "%dH %02dM".format(h, m % 60)
        m >= 10 -> "${m}M"
        m > 0 -> "%dM %02dS".format(m, (ms / 1000) % 60)
        else -> "${ms / 1000}S"
    }
}

fun pad3(n: Int) = "%03d".format(n)

/** "1 TRACK", "4 TRACKS". */
fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}S"
