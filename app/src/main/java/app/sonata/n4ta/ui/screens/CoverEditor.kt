package app.sonata.n4ta.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.art.Halftone
import app.sonata.n4ta.art.Seeds
import app.sonata.n4ta.data.Covers
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.AccentRule
import app.sonata.n4ta.ui.kit.Chip
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.RulerSlider
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.cropMarks
import app.sonata.n4ta.ui.kit.duotone
import app.sonata.n4ta.ui.kit.gridPaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private enum class Look(val label: String) { PHOTO("PHOTO"), DUOTONE("DUOTONE"), HALFTONE("HALFTONE") }

/** brightness -0.5..0.5, contrast 0.5..1.8, saturation 0..1.6 as one 4x5 colour matrix */
private fun adjustMatrix(brightness: Float, contrast: Float, saturation: Float): FloatArray {
    val s = saturation
    val lr = 0.2126f * (1 - s); val lg = 0.7152f * (1 - s); val lb = 0.0722f * (1 - s)
    val c = contrast
    val t = (0.5f - 0.5f * c + brightness) * 255f
    return floatArrayOf(
        c * (lr + s), c * lg, c * lb, 0f, t,
        c * lr, c * (lg + s), c * lb, 0f, t,
        c * lr, c * lg, c * (lb + s), 0f, t,
        0f, 0f, 0f, 1f, 0f,
    )
}

private class Framing {
    var scale by mutableFloatStateOf(1f)
    var rotation by mutableFloatStateOf(0f)
    var tx by mutableFloatStateOf(0f) // fraction of the frame width
    var ty by mutableFloatStateOf(0f)
    var brightness by mutableFloatStateOf(0f)
    var contrast by mutableFloatStateOf(1f)
    var saturation by mutableFloatStateOf(1f)

    fun reset() {
        scale = 1f; rotation = 0f; tx = 0f; ty = 0f
        brightness = 0f; contrast = 1f; saturation = 1f
    }

    /** The same framing as the preview, rendered square at [n] px. */
    fun render(src: Bitmap, n: Int): Bitmap {
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.WHITE)
        val base = max(n / src.width.toFloat(), n / src.height.toFloat())
        val m = Matrix().apply {
            setScale(base, base)
            postTranslate((n - src.width * base) / 2f, (n - src.height * base) / 2f)
            postTranslate(-n / 2f, -n / 2f)
            postScale(scale, scale)
            postRotate(rotation)
            postTranslate(n / 2f + tx * n, n / 2f + ty * n)
        }
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(android.graphics.ColorMatrix(adjustMatrix(brightness, contrast, saturation)))
        }
        c.drawBitmap(src, m, p)
        return out
    }
}

private fun decode(context: android.content.Context, uri: Uri, maxSide: Int = 2048): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
} catch (_: Exception) {
    null
}

/**
 * The portrait editor: your own cover (pick a photo, frame it with two fingers, tune it, see it
 * as the app will print it) plus the title / artist / album the whole app shows.
 */
@Composable
fun CoverEditor(song: Song) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val live = LocalLive.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val original = remember(song.key) { app.library.original(song.key) ?: song }
    val framing = remember(song.key) { Framing() }
    var picked by remember { mutableStateOf<Bitmap?>(null) }
    var removeCover by remember { mutableStateOf(false) }
    var look by remember { mutableStateOf(Look.PHOTO) }
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var album by remember { mutableStateOf(song.album) }
    var saving by remember { mutableStateOf(false) }
    var frameSize by remember { mutableFloatStateOf(1f) }
    val close = { nav.editSong = null }
    BackHandler(onBack = close)

    // what we're framing: a freshly picked photo, else your current cover, else the file's art
    val base by produceState<Bitmap?>(null, song.key, song.coverRev) {
        value = withContext(Dispatchers.IO) {
            if (song.coverRev > 0) Covers.file(context, song.key).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
            else app.art.fileArt(song, 1024)
        }
    }
    val fileArt by produceState<Bitmap?>(null, song.key) { value = withContext(Dispatchers.IO) { app.art.fileArt(song, 1024) } }
    val working: Bitmap? = picked ?: if (removeCover) fileArt else base
    val image: ImageBitmap? = remember(working) { working?.asImageBitmap() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val b = withContext(Dispatchers.IO) { decode(context, uri) }
            if (b != null) {
                picked = b
                removeCover = false
                framing.reset()
            } else {
                nav.toast("COULD NOT OPEN THAT IMAGE")
            }
        }
    }

    // halftone preview, re-rendered shortly after the framing settles
    val halftone by produceState<ImageBitmap?>(null, look, working, framing.scale, framing.rotation, framing.tx, framing.ty,
        framing.brightness, framing.contrast, framing.saturation) {
        if (look != Look.HALFTONE) { value = null; return@produceState }
        val src = working ?: return@produceState
        delay(120)
        value = withContext(Dispatchers.Default) {
            val crop = framing.render(src, 384)
            Halftone.render(crop, 720, 720 / 62f, Seeds.angle(song.key)).asImageBitmap()
        }
    }

    val zoom by animateFloatAsState(framing.scale, spring(dampingRatio = 0.8f, stiffness = 900f), label = "zoom")
    val adjust = remember(framing.brightness, framing.contrast, framing.saturation) {
        ColorFilter.colorMatrix(ColorMatrix(adjustMatrix(framing.brightness, framing.contrast, framing.saturation)))
    }

    Box(Modifier.fillMaxSize().background(pal.paper).gridPaper(22.dp, 0.6f)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(Modifier.padding(top = 14.dp)) {
                Column(Modifier.weight(1f)) {
                    Squares()
                    Spacer(Modifier.height(6.dp))
                    Label("Subject              ${song.key.takeLast(6)}")
                    Label("Exposure             ${"%+.2f".format(framing.brightness)}")
                    Label("Frame                ${(framing.scale * 100).roundToInt()}%")
                }
                IconBox(G.CLOSE, size = 40.dp, iconSize = 18.dp, onClick = close)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                SText("PORTRAIT", Type.hero, color = pal.ink)
            }
            AText("EDITOR", Type.h1)
            AccentRule(Modifier.padding(vertical = 10.dp))

            // ------------------------------------------------ frame
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .onSizeChanged { frameSize = it.width.toFloat().coerceAtLeast(1f) }
                    .border(2.dp, pal.ink)
                    .background(pal.paper2)
                    .clipToBounds()
                    .pointerInput(working) {
                        detectTransformGestures { _, pan, gesture, rot ->
                            framing.scale = (framing.scale * gesture).coerceIn(0.5f, 6f)
                            framing.rotation += rot
                            framing.tx += pan.x / frameSize
                            framing.ty += pan.y / frameSize
                        }
                    }
                    .pointerInput(working) {
                        detectTapGestures(onDoubleTap = {
                            framing.scale = 1f; framing.rotation = 0f; framing.tx = 0f; framing.ty = 0f
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    image == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SText(song.initial, Type.hero, color = pal.grey)
                        Label("NO COVER YET · PICK A PHOTO")
                    }
                    look == Look.HALFTONE -> {
                        Box(Modifier.fillMaxSize().drawBehind {
                            drawCircle(live.accent, size.width * 0.34f * (1f + live.pulse * 0.08f), Offset(size.width * 0.56f, size.height * 0.44f))
                        })
                        halftone?.let { Image(it, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(pal.ink)) }
                    }
                    else -> Image(
                        image, null,
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom; scaleY = zoom
                                rotationZ = framing.rotation
                                translationX = framing.tx * size.width
                                translationY = framing.ty * size.height
                            },
                        contentScale = ContentScale.Crop,
                        colorFilter = if (look == Look.DUOTONE) duotone(pal.ink, live.accentBase) else adjust,
                    )
                }
                // thirds + crop marks, like a contact sheet
                Box(Modifier.fillMaxSize().cropMarks(14.dp, 8.dp).drawWithContent {
                    drawContent()
                    val c = pal.paper.copy(alpha = 0.55f)
                    for (i in 1..2) {
                        drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1f)
                        drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1f)
                    }
                })
            }
            Label("two fingers: move · zoom · turn  —  double-tap to re-centre", Modifier.padding(top = 6.dp))

            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Look.entries.forEach { l -> Chip(l.label, look == l) { look = l } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosterButton("PICK PHOTO", Modifier.weight(1.3f), G.FOLDER) {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                PosterButton("TURN 90°", Modifier.weight(1f), G.REPEAT, filled = false, small = true) {
                    framing.rotation = ((framing.rotation / 90f).roundToInt() + 1) * 90f
                }
            }
            if (song.coverRev > 0 || picked != null) {
                PosterButton("BACK TO THE FILE'S ART", Modifier.fillMaxWidth().padding(top = 8.dp), G.UNDO, filled = false, small = true) {
                    picked = null
                    removeCover = true
                    framing.reset()
                }
            }

            // ------------------------------------------------ tune
            Spacer(Modifier.height(8.dp))
            Tune("EXPOSURE", "%+.2f".format(framing.brightness), framing.brightness, -0.5f..0.5f, 0f) { framing.brightness = it }
            Tune("CONTRAST", "${(framing.contrast * 100).roundToInt()}%", framing.contrast, 0.5f..1.8f, 1f) { framing.contrast = it }
            Tune("COLOUR", if (framing.saturation == 0f) "B&W" else "${(framing.saturation * 100).roundToInt()}%", framing.saturation, 0f..1.6f, 1f) { framing.saturation = it }

            // ------------------------------------------------ info
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AText("■", Type.labelB)
                Spacer(Modifier.width(8.dp))
                SText("CREDITS", Type.h2, color = pal.ink)
            }
            Rule(thickness = 2.dp)
            Field("TITLE", title, original.title) { title = it }
            Field("ARTIST", artist, original.artist) { artist = it }
            Field("ALBUM", album, original.album) { album = it }

            Spacer(Modifier.height(16.dp))
            PosterButton(if (saving) "SAVING…" else "SAVE PORTRAIT", Modifier.fillMaxWidth().height(58.dp), G.CHECK) {
                if (saving) return@PosterButton
                saving = true
                val src = working
                val changedFrame = picked != null || framing.scale != 1f || framing.rotation != 0f || framing.tx != 0f || framing.ty != 0f ||
                    framing.brightness != 0f || framing.contrast != 1f || framing.saturation != 1f
                scope.launch {
                    withContext(Dispatchers.IO) {
                        when {
                            removeCover && picked == null && !changedFrame -> app.library.clearCover(song.key)
                            src != null && (changedFrame || removeCover) -> app.library.setCover(song.key, framing.render(src, 1024))
                        }
                    }
                    app.library.setInfo(song, original, title, artist, album)
                    nav.burst(BurstKind.STAMP, "PORTRAIT SAVED", title)
                    close()
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    LaunchedEffect(song.key) { framing.reset() }
}

@Composable
private fun Tune(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, default: Float, onChange: (Float) -> Unit) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Label(label, Modifier.width(84.dp))
        SText(value, Type.monoB, color = pal.ink)
    }
    RulerSlider(v, range, default, onChange = onChange)
}

@Composable
private fun Field(label: String, value: String, fileValue: String, onChange: (String) -> Unit) {
    val pal = LocalPalette.current
    Column(Modifier.padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(label, Modifier.weight(1f))
            if (value != fileValue) {
                SText("RESET", Type.labelB, color = pal.grey, modifier = Modifier.pointerInput(fileValue) { detectTapGestures { onChange(fileValue) } })
            }
        }
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(120)) },
            singleLine = true,
            textStyle = Type.h3.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).border(1.dp, pal.ink).background(pal.paper).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        if (value != fileValue) Label("file says: $fileValue", Modifier.padding(top = 2.dp))
    }
}
