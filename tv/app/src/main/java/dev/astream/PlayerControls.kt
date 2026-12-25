package dev.astream

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

enum class Zone { Bar, Buttons, Tabs, Panel }

class Choice(val name: String, val on: Boolean, val pick: () -> Unit)

/** What each remote key does, and what is on screen because of it. Modelled on the Apple TV player. */
@OptIn(UnstableApi::class)
class Remote(val player: ExoPlayer, val film: Film?, val source: Uri?, val title: String, private val exit: () -> Unit, val open: (Film) -> Unit) : Player.Listener {
    var visible by mutableStateOf(true)
    var zone by mutableStateOf(Zone.Bar)
    var button by mutableIntStateOf(0)
    var tab by mutableIntStateOf(0)
    var card by mutableIntStateOf(0)
    var menu by mutableStateOf<List<Choice>?>(null)
    var line by mutableIntStateOf(0)
    /** Where the playhead has been moved to, before jumping there. */
    var scrub by mutableStateOf<Long?>(null)
    var forward by mutableStateOf(true)
    var playing by mutableStateOf(true)
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    /** Changes with every key press, which restarts the countdown that hides the controls. */
    var touched by mutableIntStateOf(0)
    var others by mutableStateOf<List<Title>>(emptyList())
    val tabs = if (film != null) listOf("Info", "Free to Watch") else emptyList()

    override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { playing = on; if (!on) { visible = true; touched++ } }

    override fun onPlaybackStateChanged(state: Int) {
        loading = state == Player.STATE_BUFFERING
        if (state == Player.STATE_ENDED) exit()
    }

    override fun onPlayerError(e: PlaybackException) {
        loading = false
        error = generateSequence<Throwable>(e) { it.cause }.last().message ?: "This video could not be played."
    }

    fun poll() {
        position = player.currentPosition
        duration = player.duration.coerceAtLeast(0)
    }

    fun toggle() {
        if (error != null) { error = null; player.prepare(); player.play() }
        else if (player.playWhenReady) player.pause() else { player.play(); touched++ }
    }

    fun move(by: Long) {
        if (duration <= 0) return
        forward = by > 0
        scrub = ((scrub ?: player.currentPosition) + by).coerceIn(0, duration - 1000)
    }

    fun jump() {
        val to = scrub ?: return
        player.seekTo(to)
        position = to
        scrub = null
    }

    fun hide() { visible = false; zone = Zone.Bar; menu = null }

    fun back() {
        touched++
        when {
            menu != null -> menu = null
            scrub != null -> scrub = null
            zone != Zone.Bar -> zone = Zone.Bar
            visible && playing && !loading && error == null -> hide()
            else -> exit()
        }
    }

    fun key(code: Int, repeat: Int) {
        touched++
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { if (repeat == 0) toggle(); return }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); return }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); return }
        }
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && repeat > 0) return
        val side = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 1
            else -> 0
        }
        val step = when (code) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        menu?.let { m ->
            line = (line + step).coerceIn(m.indices)
            if (ok) { m[line].pick(); menu = null }
            return
        }
        val shown = visible
        visible = true
        when (zone) {
            Zone.Bar -> when {
                ok -> if (scrub != null) { jump(); player.play() } else toggle()
                // Holding the key moves faster and faster.
                side != 0 -> move(side * if (repeat > 24) 60_000L else if (repeat > 8) 30_000L else 10_000L)
                !shown || scrub != null -> Unit
                step < 0 -> { zone = Zone.Buttons; button = 0 }
                step > 0 && tabs.isNotEmpty() -> { zone = Zone.Panel; tab = 0; card = 0 }
            }
            Zone.Buttons -> when {
                ok -> press(button)
                side != 0 -> button = (button + side).coerceIn(0, 1)
                step > 0 -> zone = Zone.Bar
            }
            Zone.Tabs -> when {
                side != 0 -> { tab = (tab + side).coerceIn(tabs.indices); card = 0 }
                step < 0 -> zone = Zone.Bar
                step > 0 || ok -> zone = Zone.Panel
            }
            Zone.Panel -> when {
                ok -> if (tab == 0) { player.seekTo(0); player.play(); zone = Zone.Bar } else others.getOrNull(card)?.film?.let(open)
                side != 0 -> if (tab == 1) card = (card + side).coerceIn(0, others.lastIndex.coerceAtLeast(0))
                step < 0 -> zone = Zone.Tabs
            }
        }
    }

    fun press(i: Int) {
        zone = Zone.Buttons
        button = i
        val type = if (i == 0) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO
        val found = player.currentTracks.groups.filter { it.type == type && it.isSupported }
        val choices = found.mapIndexed { n, g ->
            Choice(name(g, n), g.isSelected) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
            }
        }
        val off = Choice("Off", found.none { it.isSelected }) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
        }
        menu = if (i == 0) listOf(off) + choices else choices.ifEmpty { listOf(Choice("No sound", true) {}) }
        line = menu!!.indexOfFirst { it.on }.coerceAtLeast(0)
    }

    private fun name(g: Tracks.Group, n: Int): String {
        val f = g.getTrackFormat(0)
        return f.label ?: f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) } ?: if (n == 0) "Original" else "Track ${n + 1}"
    }

    companion object {
        val keys = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        )
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

private val Edge = 40.dp
private val Smoke = Color(0xFF1E1E20).copy(alpha = .82f)
private val Soft = CubicBezierEasing(.25f, .75f, .2f, 1f)

@Composable
fun PlayerControls(r: Remote, status: () -> String, captions: (Float) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { while (true) { r.poll(); delay(250) } }
    LaunchedEffect(Unit) {
        if (r.film != null) r.others = try { Tmdb.freeFilms() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    LaunchedEffect(r.touched, r.playing, r.loading, r.zone, r.menu, r.scrub) {
        // While the film runs, Left and Right jump by themselves. When it is paused, OK confirms the new spot.
        if (r.scrub != null && r.playing) { delay(650); r.jump() }
        if (r.playing && !r.loading && r.menu == null && r.scrub == null && r.zone != Zone.Panel && r.zone != Zone.Tabs) { delay(4000); r.hide() }
    }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(r.loading) {
        text = ""
        if (r.loading) { delay(1500); while (true) { text = withContext(Dispatchers.IO) { status() }; delay(1000) } }
    }
    val panel = r.zone == Zone.Panel || r.zone == Zone.Tabs
    SideEffect { captions(if (!r.visible) .07f else if (panel) .41f else .315f) }
    val scrubbing = r.scrub != null
    val shown by animateFloatAsState(if (r.visible) 1f else 0f, tween(if (r.visible) 220 else 380), label = "controls")
    val lift by animateFloatAsState(if (panel) 1f else 0f, tween(420, easing = Soft), label = "panel")
    val names by animateFloatAsState(if (scrubbing) 0f else 1f, tween(180), label = "names")

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { r.touched++; if (r.menu != null) r.menu = null else if (!r.visible) r.visible = true else r.toggle() } }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }.background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color.Black.copy(alpha = .82f))))
        if (r.loading || r.error != null) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            if (r.error == null) Spinner(36.dp)
            Label(r.error ?: text, 13.sp, Color.White.copy(alpha = .75f), FontWeight.Medium, 3)
        }
        // Title, buttons and bar. They fade out as the panel rises from below.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown * (1 - lift); translationY = -60.dp.toPx() * lift }) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = Edge + 3.dp, bottom = 99.dp).graphicsLayer { alpha = names }) {
                Label(if (r.film != null) "Free Film · ${r.film.year}" else "Your Video", 12.sp, Color.White.copy(alpha = .85f), FontWeight.Medium)
                Label(r.title, 28.sp, Color.White.copy(alpha = .92f), FontWeight.Bold, modifier = Modifier.padding(end = 130.dp))
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(end = Edge, bottom = 101.dp).graphicsLayer { alpha = names }, Arrangement.spacedBy(12.dp)) {
                listOf(R.drawable.ic_subtitles, R.drawable.ic_audio).forEachIndexed { i, icon ->
                    val on = r.zone == Zone.Buttons && r.button == i
                    val size by animateFloatAsState(if (on) 1.12f else 1f, tween(160), label = "button")
                    Box(Modifier.size(33.dp).graphicsLayer { scaleX = size; scaleY = size }.clip(CircleShape).background(if (on) Color(0xFFE6E6E6) else Smoke)
                        .border(.5.dp, Color.White.copy(alpha = .12f), CircleShape).clickable { r.touched++; r.press(i) }, Alignment.Center) {
                        Icon(icon, 17.dp, if (on) Color.Black else Color.White.copy(alpha = .9f))
                    }
                }
            }
            Bar(r, context)
        }
        if (r.tabs.isNotEmpty()) Panel(r, shown, names, lift)
        r.menu?.let { Choices(r, it) }
    }
}

@Composable
private fun Bar(r: Remote, context: Context) = BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = Edge)) {
    val at = r.scrub ?: r.position
    val total = r.duration.coerceAtLeast(1)
    val head = maxWidth * (at / total.toFloat()).coerceIn(0f, 1f)
    val played = maxWidth * (r.position / total.toFloat()).coerceIn(0f, 1f)
    val lit = r.zone == Zone.Bar
    Box(Modifier.align(Alignment.BottomStart).padding(bottom = 84.dp).fillMaxWidth().height(7.dp).clip(CircleShape).background(Color.White.copy(alpha = .24f))
        .pointerInput(Unit) { detectTapGestures { r.scrub = (r.duration * (it.x / size.width)).toLong(); r.jump(); r.touched++ } }) {
        if (lit) {
            Box(Modifier.width(maxOf(head, played)).height(7.dp).background(Color.White.copy(alpha = .2f)))
            Box(Modifier.width(minOf(head, played)).height(7.dp).background(Color.White.copy(alpha = .45f)))
        }
        Box(Modifier.offset(x = played).width(1.dp).height(7.dp).background(Color.White))
    }
    if (r.scrub != null) {
        Box(Modifier.align(Alignment.BottomStart).padding(bottom = 84.dp).offset(x = head).width(1.dp).height(19.dp).background(Color.White))
        Preview(r, context, Modifier.align(Alignment.BottomStart).padding(bottom = 103.dp).offset(x = (head - 100.dp).coerceIn(0.dp, maxWidth - 200.dp)))
    }
    val ink = Color.White.copy(alpha = if (lit) 1f else .5f)
    // The time stays under the playhead, but never runs into the time left or off the screen.
    Box(Modifier.align(Alignment.BottomStart).padding(bottom = 62.dp).offset(x = (head - 45.dp).coerceIn((-22).dp, maxWidth - 170.dp)).width(90.dp), Alignment.Center) { Time(clock(at), ink) }
    Box(Modifier.align(Alignment.BottomStart).padding(bottom = 61.dp).offset(x = (head - 45.dp).coerceIn((-22).dp, maxWidth - 170.dp) + if (total >= 3_600_000) 76.dp else 68.dp)) {
        if (r.scrub != null) Box(contentAlignment = Alignment.Center) {
            Box(Modifier.graphicsLayer { if (!r.forward) scaleX = -1f }) { Icon(R.drawable.ic_skip, 17.dp) }
            Label("10", 6.5.sp, weight = FontWeight.Bold)
        } else if (!r.playing) Icon(R.drawable.ic_pause, 16.dp, ink)
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 62.dp, end = 3.dp)) { Time("-" + clock((r.duration - at).coerceAtLeast(0)), ink) }
}

@Composable
private fun Time(text: String, ink: Color) = Label(text, 11.5.sp, ink, FontWeight.SemiBold)

/** A small picture of the spot the playhead has been moved to. */
@Composable
private fun Preview(r: Remote, context: Context, modifier: Modifier) {
    val frames = remember { Frames(context.applicationContext, r.source) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    val spot = (r.scrub ?: 0L) / 5000
    LaunchedEffect(spot) { delay(180); frames.at(spot * 5000)?.let { picture = it } }
    Box(modifier.size(200.dp, 83.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = .6f)).border(.6.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(10.dp))) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

private class Frames(private val context: Context, private val source: Uri?) {
    private val one = Dispatchers.IO.limitedParallelism(1)
    private val kept = HashMap<Long, Bitmap>()

    suspend fun at(ms: Long): Bitmap? = withContext(one) {
        kept[ms]?.let { return@withContext it }
        if (Build.VERSION.SDK_INT < 27 || source == null) return@withContext null
        val reader = MediaMetadataRetriever()
        try {
            if (source.scheme == "https") reader.setDataSource(source.toString(), emptyMap()) else reader.setDataSource(context, source)
            reader.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 400, 226)?.also { if (kept.size > 40) kept.clear(); kept[ms] = it }
        } catch (e: RuntimeException) { null } // The box simply stays empty.
        finally { runCatching { reader.release() } }
    }
}

@Composable
private fun Panel(r: Remote, shown: Float, names: Float, lift: Float) = Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown * names }) {
    Row(Modifier.align(Alignment.BottomStart).padding(start = Edge, bottom = 25.dp).graphicsLayer { translationY = -139.dp.toPx() * lift }, Arrangement.spacedBy(10.dp)) {
        r.tabs.forEachIndexed { i, name ->
            val focused = r.zone == Zone.Tabs && r.tab == i
            val on = r.zone == Zone.Panel && r.tab == i
            Box(Modifier.height(33.dp).clip(CircleShape).background(if (focused) Color(0xFFEDEDED) else if (on) Color(0xFF636365) else Smoke)
                .border(.5.dp, Color.White.copy(alpha = .12f), CircleShape).clickable { r.touched++; r.tab = i; r.card = 0; r.zone = Zone.Panel }.padding(horizontal = 15.dp), Alignment.Center) {
                Label(name, 14.5.sp, if (focused) Color.Black else Color.White, FontWeight.SemiBold)
            }
        }
    }
    if (lift > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(152.dp).graphicsLayer { alpha = lift; translationY = 90.dp.toPx() * (1 - lift) }) {
        if (r.tab == 0) Info(r) else {
            val list = rememberLazyListState()
            LaunchedEffect(r.card) { list.animateScrollToItem((r.card - 3).coerceAtLeast(0)) }
            LazyRow(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = Edge, end = Edge, top = 9.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(r.others) { i, t ->
                    val on = r.zone == Zone.Panel && r.card == i
                    val size by animateFloatAsState(if (on) 1.12f else 1f, tween(240), label = "card")
                    Box(Modifier.size(160.dp, 114.dp).graphicsLayer { scaleX = size; scaleY = size }.clip(CardShape).background(CardColor).clickable { t.film?.let(r.open) }) {
                        AsyncImage(t.backdrop?.replace("/w1280/", "/w500/"), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.5f to Color.Transparent, 1f to Color.Black.copy(alpha = .7f))))
                        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 9.dp, vertical = 8.dp)) {
                            if (t.film == r.film) Label("WATCHING", 9.sp, Color(0xFFA9D5EC), FontWeight.SemiBold)
                            Label(t.name, 12.sp, weight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Info(r: Remote) {
    val film = r.film ?: return
    val t = r.others.find { it.film == film }
    Row(Modifier.padding(start = Edge, end = Edge, top = 5.dp).fillMaxWidth().height(122.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF3A3A3D).copy(alpha = .72f)).padding(12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        AsyncImage(t?.backdrop?.replace("/w1280/", "/w500/") ?: film.image, null, Modifier.size(174.dp, 98.dp).clip(RoundedCornerShape(8.dp)).background(CardColor), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Label(film.name, 15.sp, weight = FontWeight.SemiBold)
            Label(t?.overview?.ifEmpty { null } ?: film.overview, 12.sp, Color.White.copy(alpha = .7f), FontWeight.Medium, 3, Modifier.padding(top = 4.dp))
            Label(listOf(film.year, clock(r.duration)).joinToString(" · "), 11.5.sp, Color.White.copy(alpha = .5f), FontWeight.Medium, modifier = Modifier.padding(top = 5.dp))
        }
        val on = r.zone == Zone.Panel
        Box(Modifier.height(34.dp).clip(CircleShape).background(if (on) Color(0xFFEDEDED) else Color.White.copy(alpha = .16f))
            .clickable { r.player.seekTo(0); r.player.play(); r.zone = Zone.Bar }.padding(horizontal = 18.dp), Alignment.Center) {
            Label("From Beginning", 14.sp, if (on) Color.Black else Color.White, FontWeight.SemiBold)
        }
    }
}

/** The small glass list above the subtitle and audio buttons. */
@Composable
private fun Choices(r: Remote, list: List<Choice>) = Box(Modifier.fillMaxSize().padding(end = Edge, bottom = 146.dp), Alignment.BottomEnd) {
    Column(Modifier.width(200.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF2A2A2D).copy(alpha = .96f)).border(.6.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(18.dp)).padding(7.dp)) {
        Label(if (r.button == 0) "Subtitles" else "Audio", 11.5.sp, Color.White.copy(alpha = .5f), FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 5.dp))
        list.forEachIndexed { i, c ->
            val on = r.line == i
            Row(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Color(0xFFEDEDED) else Color.Transparent)
                .clickable { c.pick(); r.menu = null }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(c.name, 13.5.sp, if (on) Color.Black else Color.White, FontWeight.Medium, modifier = Modifier.weight(1f))
                if (c.on) Icon(R.drawable.ic_check, 14.dp, if (on) Color.Black else Color.White)
            }
        }
    }
}
