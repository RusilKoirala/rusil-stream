@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package dev.astream

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// Measured from the Apple TV app: the card's margins, and the gap to its neighbours.
private val Side = 56.5.dp
private val Top = 19.dp
private val Gap = 20.dp
private val Ease = CubicBezierEasing(.25f, .75f, .2f, 1f)

/** The visible part of the artwork: a rounded card that grows into the whole screen as [open] reaches 1. */
private class Window(private val open: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val x = Side.toPx() * (1 - open)
        // The bottom runs off the screen, so only the top corners are seen.
        Outline.Rounded(RoundRect(x, Top.toPx() * (1 - open), size.width - x, size.height + 40.dp.toPx(), CornerRadius(17.dp.toPx() * (1 - open))))
    }
}

/**
 * A title opens as a large card with its neighbours at the sides. Left and Right move between them. Down or OK fills the
 * screen and hands the remote to the buttons. Back undoes one step at a time: to the top, to the card, to the list.
 */
@Composable
fun DetailScreen(titles: List<Title>, start: Int, screen: String, edge: Dp, height: Dp, open: Open) {
    val scope = rememberCoroutineScope()
    val width = LocalConfiguration.current.screenWidthDp
    val tv = width > 700
    var index by rememberSaveable { mutableIntStateOf(start) }
    var full by rememberSaveable { mutableStateOf(!tv || titles.size == 1) }
    val at = remember { Animatable(index.toFloat()) }
    val grow = remember { Animatable(if (full) 1f else 0f) }
    val enter = remember { Animatable(if (FocusMemory.restore != null || !tv) 1f else 0f) }
    val card = remember { FocusRequester() }
    val main = remember { FocusRequester() }
    val list = rememberLazyListState()
    val t = titles[index]
    val d = rememberDetails(t)
    val scrolled = remember { { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / 420f).coerceAtMost(1f) } }
    val down by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 40 } }

    LaunchedEffect(Unit) { enter.animateTo(1f, tween(480, easing = Ease)) }
    LaunchedEffect(Unit) {
        if (FocusMemory.restore != null) delay(900) // The card that was opened from here takes the focus back itself.
        FocusMemory.restore?.let { FocusMemory.restore = null } ?: if (full && down) return@LaunchedEffect else Unit
        repeat(20) { if (runCatching { (if (full) main else card).requestFocus() }.isSuccess) return@LaunchedEffect; withFrameNanos { } }
    }
    fun move(by: Int) {
        val next = index + by
        if (next !in titles.indices) return
        index = next
        scope.launch { at.animateTo(next.toFloat(), tween(520, easing = Ease)) }
    }
    fun expand() {
        full = true
        scope.launch { withFrameNanos { }; runCatching { main.requestFocus() } }
        scope.launch { grow.animateTo(1f, tween(420, easing = Ease)) }
    }
    BackHandler(down || (full && tv && titles.size > 1)) {
        if (down) { runCatching { main.requestFocus() }; scope.launch { list.animateScrollToItem(0) } }
        else {
            full = false
            scope.launch { withFrameNanos { }; runCatching { card.requestFocus() } }
            scope.launch { grow.animateTo(0f, tween(380, easing = Ease)) }
        }
    }

    Box(Modifier.fillMaxSize().background(PageColor)) {
        for (i in (index - 2).coerceAtLeast(0)..(index + 2).coerceAtMost(titles.lastIndex)) key(titles[i].key) {
            if (i == index || !full || grow.isRunning) Box(Modifier.fillMaxSize().graphicsLayer {
                val away = i - at.value
                val zoom = .86f + .14f * enter.value
                scaleX = zoom; scaleY = zoom
                translationX = away * (size.width - 2 * Side.toPx() + Gap.toPx()) * zoom + (if (i == index) 0f else away * grow.value * Side.toPx() * 2)
                shape = Window(grow.value); clip = grow.value < 1f
            }.background(Color(0xFF1C1C1E)).drawWithContent {
                drawContent()
                val dim = abs(i - at.value).coerceAtMost(1f) * .55f
                if (dim > 0f) drawRect(Color.Black, alpha = dim)
            }) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val s = 1f - 2 * Side.toPx() * (1 - grow.value) / size.width
                    transformOrigin = TransformOrigin(.5f, 0f)
                    // Reaches a little past the card's lower edge, because the card is taller than the shrunken picture.
                    scaleX = maxOf(s, 1f - Top.toPx() * (1 - grow.value) / size.height); scaleY = scaleX
                    translationY = Top.toPx() * (1 - grow.value)
                }) { Backdrop(titles[i].backdrop, width / height.value) }
            }
        }
        val context = LocalContext.current
        AsyncImage(remember(t.key) { ImageRequest.Builder(context).data(t.backdrop).size(320, 180).memoryCacheKey("frost-${t.key}").transformations(Frost()).build() },
            null, Modifier.fillMaxSize().graphicsLayer { alpha = scrolled() }, contentScale = ContentScale.FillBounds)

        // Text keeps its size while the card grows; it only slides out to the screen's margins.
        val shift = remember { { side: Float -> side * (1 - grow.value) } }
        CompositionLocalProvider(LocalBringIntoViewSpec provides Still) {
            LazyColumn(
                Modifier.fillMaxSize().graphicsLayer { alpha = (1 - abs(index - at.value) * 2.5f).coerceIn(0f, 1f) * ((enter.value - .6f) / .4f).coerceIn(0f, 1f) }
                    .focusProperties { canFocus = full; onEnter = { if (!full) cancelFocusChange() } },
                list, contentPadding = PaddingValues(bottom = height * .3f), userScrollEnabled = full,
            ) {
                item(key = "top") { Settled(list, 0) { Front(t, d, edge, height, tv, main, shift, scrolled) } }
                if (d != null || t.id < 0) details(t, d, edge, list, screen, scrolled, open)
            }
        }
        if (!full) Box(
            Modifier.fillMaxSize().focusRequester(card).onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> move(-1)
                    Key.DirectionRight -> move(1)
                    Key.DirectionDown -> expand()
                    Key.DirectionUp -> Unit
                    else -> return@onKeyEvent false
                }
                true
            }.clickable(remember { MutableInteractionSource() }, indication = null) { expand() },
        )
    }
}

@Composable
private fun Front(t: Title, d: Details?, edge: Dp, height: Dp, tv: Boolean, main: FocusRequester, shift: (Float) -> Float, scrolled: () -> Float) {
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().height(height - 60.dp)) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = edge, bottom = 22.dp)
            .graphicsLayer { translationX = shift(37.5.dp.toPx()); alpha = 1 - scrolled() }) {
            Column(Modifier.widthIn(max = 335.dp).padding(end = 6.dp)) {
                Logo(t, d)
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Label(d?.short ?: if (t.type == "tv") "TV Show" else "Movie", 12.5.sp, weight = FontWeight.Medium)
                    d?.rated?.let { Rated(it) }
                }
                Label(t.overview, 12.sp, Color.White.copy(alpha = .62f), FontWeight.Medium, 4, Modifier.padding(top = 10.dp))
                Label(d?.facts?.ifEmpty { null } ?: t.year, 12.sp, Color.White.copy(alpha = .62f), FontWeight.Medium, modifier = Modifier.padding(top = 9.dp))
            }
            Row(Modifier.padding(top = 15.dp).sideways {}, Arrangement.spacedBy(12.dp)) {
                val f = t.film
                val clip = d?.trailer
                val saved = Store.watchlist.any { it.key == t.key }
                val add = { Store.toggle(t) }
                // One main button whose job changes as details arrive. Swapping it for another would leave the remote with nothing selected.
                val plays = f != null || clip != null || d == null
                HeroButton(
                    if (plays) R.drawable.ic_play else if (saved) R.drawable.ic_check else R.drawable.ic_plus,
                    if (f != null) (if (f.id in Store.resume) "Resume" else "Play") else if (plays) "Play Trailer" else if (saved) "In Watchlist" else "Add to Watchlist",
                    modifier = Modifier.focusRequester(main),
                ) { if (f != null) play(context, f) else if (clip != null) trailer(context, clip) else if (d != null) add() }
                if (plays) HeroButton(if (saved) R.drawable.ic_check else R.drawable.ic_plus, onClick = add)
                if (f != null && clip != null) HeroButton(R.drawable.ic_movies) { trailer(context, clip) }
            }
        }
        if (tv && !d?.cast.isNullOrEmpty()) Text(
            buildAnnotatedString {
                withStyle(SpanStyle(Color.White.copy(alpha = .45f))) { append("Starring ") }
                append(d!!.cast.take(3).joinToString(", ") { it.name })
            },
            Modifier.align(Alignment.BottomEnd).padding(end = 62.dp, bottom = 22.dp).width(165.dp).graphicsLayer { translationX = shift(-37.5.dp.toPx()); alpha = 1 - scrolled() },
            style = TextStyle(Color.White.copy(alpha = .75f), 12.5.sp, FontWeight.Medium, lineHeight = 16.sp, fontFamily = Inter), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        // Once the page scrolls, the title shrinks to a small mark above the first row.
        Box(Modifier.align(Alignment.BottomCenter).offset(y = (-44).dp).size(160.dp, 52.dp).graphicsLayer { alpha = ((scrolled() - .5f) * 2).coerceAtLeast(0f) }, Alignment.Center) {
            if (d?.logo != null) AsyncImage(d.logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else Label(t.name, 20.sp, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Rated(text: String) = Box(Modifier.border(1.dp, Color.White.copy(alpha = .75f), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp)) {
    Label(text, 9.sp, Color.White.copy(alpha = .85f), FontWeight.SemiBold)
}

private fun LazyListScope.details(
    t: Title, d: Details?, edge: Dp, list: LazyListState, screen: String, scrolled: () -> Float, open: Open,
) {
    // The row right under the buttons keeps its name hidden until the page moves, as Apple's does.
    var n = 1
    if (!d?.seasons.isNullOrEmpty()) { val at = n++; item(key = "episodes-${t.key}") { Settled(list, at) { Episodes(t, d!!.seasons, edge, scrolled) } } }
    if (d == null) return
    if (d.clips.isNotEmpty()) { val at = n++; item(key = "clips-${t.key}") { Settled(list, at) { Clips(d.clips, edge, if (at == 1) scrolled else Shown) } } }
    if (d.related.isNotEmpty()) { val at = n++; item(key = "related-${t.key}") { Settled(list, at) { Shelf("Related", d.related, edge, screen = screen, shown = if (at == 1) scrolled else Shown, open = open) } } }
    if (d.cast.isNotEmpty()) { val at = n++; item(key = "cast-${t.key}") { Settled(list, at) { Cast(d.cast, edge) } } }
    if (d.info.isNotEmpty()) { val at = n++; item(key = "info-${t.key}") { Settled(list, at) { About(t, d, edge) } } }
}

private val Shown = { 1f }

@Composable
private fun Frame(url: String?, big: Boolean, focused: () -> Boolean, content: @Composable () -> Unit) =
    Box(Modifier.size(205.dp, if (big) 137.dp else 115.dp).graphicsLayer { shape = CardShape; clip = true; shadowElevation = if (focused()) 14.dp.toPx() else 2.dp.toPx() }.background(CardColor)) {
        AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.55f to Color.Transparent, 1f to Color.Black.copy(alpha = .75f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 9.dp, end = 9.dp, bottom = 6.dp)) { content() }
    }

@Composable
private fun Time(text: String, focused: () -> Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
    val ink = Color.White.copy(alpha = if (focused()) 1f else .65f)
    Icon(R.drawable.ic_play, 10.dp, ink)
    Label(text, 11.sp, ink, FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))
}

/** Every season in one long row, with a tab for each. Moving onto a tab slides straight to that season. */
@Composable
private fun Episodes(t: Title, seasons: List<Season>, edge: Dp, shown: () -> Float) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded = remember(t.key) { mutableStateMapOf<Int, List<Episode>>() }
    val starts = remember(t.key) { seasons.runningFold(0) { sum, s -> sum + s.count } }
    var current by rememberSaveable(t.key) { mutableIntStateOf(0) }
    var target by rememberSaveable(t.key) { mutableIntStateOf(0) }
    val state = rememberLazyListState()
    val tab = remember { FocusRequester() }
    val entry = remember { FocusRequester() }
    fun choose(i: Int) {
        if (i == current) return
        current = i
        target = starts[i]
        scope.launch { state.animateScrollToItem(target) }
    }
    Strip("", edge, shown, {}, state, header = {
        LazyRow(
            // Coming down from the buttons goes to the episodes. The tabs are one press up from there.
            Modifier.sideways {}.focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Down) entry.requestFocus() } },
            contentPadding = PaddingValues(start = edge, end = edge), horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(seasons) { i, s ->
                Focusable({ choose(i) }, Modifier.then(if (i == current) Modifier.focusRequester(tab) else Modifier)
                    .focusProperties { down = entry }.onFocusChanged { if (it.isFocused) choose(i) }, 1.04f) { f ->
                    Box(Modifier.height(33.dp).clip(CircleShape).background(if (f()) Color(0xFFF2F2F2) else if (i == current) Color.White.copy(alpha = .14f) else Color.Transparent)
                        .padding(horizontal = 15.dp), Alignment.Center) {
                        Label("Season ${s.number}", 15.sp, if (f()) Color.Black else if (i == current) Color.White else Color.White.copy(alpha = .5f), FontWeight.SemiBold)
                    }
                }
            }
        }
    }) {
        items(starts.last(), key = { it }) { i ->
            val at = starts.indexOfLast { it <= i }.coerceAtMost(seasons.lastIndex)
            val number = seasons[at].number
            val list = loaded[number]
            LaunchedEffect(number) {
                // A quick slide past a season should not load it.
                delay(120)
                if (number !in loaded) try { loaded[number] = Tmdb.season(t, number) } catch (e: CancellationException) { throw e } catch (e: Exception) { loaded[number] = emptyList() }
            }
            val e = list?.getOrNull(i - starts[at])
            Focusable({ Toast.makeText(context, "This episode can't be played here. Rusil Stream on TV plays its free films and your own videos.", Toast.LENGTH_LONG).show() },
                Modifier.width(205.dp).then(if (i == target) Modifier.focusRequester(entry) else Modifier).focusProperties { up = tab }
                    .onFocusChanged { if (it.isFocused) { target = i; current = at } }, 1f) { f ->
                Column {
                    Box(Modifier.graphicsLayer { val s = if (f()) 1.08f else 1f; scaleX = s; scaleY = s }) {
                        if (e == null) Box(Modifier.size(205.dp, 115.dp).clip(CardShape).background(Color(0xFF1C1C1E)), Alignment.Center) {
                            if (list == null) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { repeat(3) { Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(alpha = .3f))) } }
                        } else Frame(e.still ?: t.backdrop, false, f) { if (e.minutes > 0) Time(if (e.minutes >= 60) "${e.minutes / 60}h ${e.minutes % 60}m" else "${e.minutes}m", f) }
                    }
                    Column(Modifier.padding(top = 9.dp).fillMaxWidth().height(136.dp).clip(CardShape)
                        .background(if (f()) Color.White.copy(alpha = .16f) else Color.Transparent).padding(horizontal = 9.dp, vertical = 7.dp)) {
                        Label("EPISODE ${e?.number ?: (i - starts[at] + 1)}", 10.5.sp, Color.White.copy(alpha = .6f), FontWeight.Medium)
                        if (e != null) {
                            Label(e.name, 12.sp, weight = FontWeight.Medium)
                            Label(e.overview, 11.5.sp, Color.White.copy(alpha = .6f), FontWeight.Medium, 4, Modifier.padding(top = 1.dp))
                            Label(e.date, 11.sp, Color.White.copy(alpha = .6f), FontWeight.Medium, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Clips(clips: List<Clip>, edge: Dp, shown: () -> Float) {
    val context = LocalContext.current
    Strip("Trailers", edge, shown) {
        items(clips, key = { it.key }) { c ->
            Focusable({ trailer(context, c.key) }, Modifier.width(205.dp), 1.08f) { f ->
                Frame(c.picture, true, f) {
                    Label(c.name, 12.sp, weight = FontWeight.Medium)
                    Time(c.type, f)
                }
            }
        }
    }
}

@Composable
private fun Cast(cast: List<Person>, edge: Dp) = Strip("Cast & Crew", edge) {
    itemsIndexed(cast) { _, p ->
        Focusable({}, Modifier.width(110.dp), 1.08f) { focused ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(106.dp).clip(CircleShape).background(CardColor), Alignment.Center) {
                    if (p.photo != null) AsyncImage(p.photo, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Label(p.name.take(1), 32.sp, Dim)
                }
                Label(p.name, 12.sp, if (focused()) Color.White else Color.White.copy(alpha = .8f), FontWeight.Medium, modifier = Modifier.padding(top = 9.dp))
                Label(p.role, 11.sp, Color.White.copy(alpha = .55f), FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun About(t: Title, d: Details, edge: Dp) = Focusable({}, Modifier.padding(start = edge, end = edge, top = 13.dp).fillMaxWidth(), 1f) { f ->
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = if (f()) .16f else .07f)).padding(20.dp), Arrangement.spacedBy(36.dp)) {
        Column(Modifier.weight(1.3f)) {
            Label("About", 15.5.sp, weight = FontWeight.SemiBold)
            Label(t.name, 12.5.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Label(t.overview, 12.sp, Color.White.copy(alpha = .62f), FontWeight.Medium, 9, Modifier.padding(top = 3.dp))
        }
        Column(Modifier.weight(1f)) {
            Label("Information", 15.5.sp, weight = FontWeight.SemiBold)
            d.info.forEach { (name, value) ->
                Label(name, 11.sp, Color.White.copy(alpha = .5f), FontWeight.Medium, modifier = Modifier.padding(top = 7.dp))
                Label(value, 12.sp, weight = FontWeight.Medium)
            }
        }
    }
}
