@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package dev.astream

import android.content.Context
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Inter: an open font drawn to the same proportions as Apple's, which is not licensed for Android apps. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
)

val Dim = Color.White.copy(alpha = .62f)
val CardColor = Color(0xFF3A3A3D)
val PageColor = Color(0xFF2C2C2E)

@Composable
fun Label(
    text: String, size: TextUnit = 14.sp, color: Color = Color.White, weight: FontWeight = FontWeight.Normal,
    lines: Int = 1, modifier: Modifier = Modifier,
) = Text(text, modifier, style = TextStyle(color = color, fontSize = size, fontWeight = weight, lineHeight = size * 1.3f, fontFamily = Inter, letterSpacing = (-.012).em),
    maxLines = lines, overflow = TextOverflow.Ellipsis)

/** Remembers which item opened a screen, so Back returns the remote to the same spot. */
object FocusMemory {
    val opened = HashMap<String, String>()
    var restore: String? = null
}

/** Left and Right stay inside a row. Left at the very start calls [left], which normally opens the side menu. */
@Composable
fun Modifier.sideways(left: () -> Unit = Menu::show): Modifier {
    val focus = LocalFocusManager.current
    return onKeyEvent {
        if (it.key != Key.DirectionLeft || it.type != KeyEventType.KeyDown) return@onKeyEvent false
        // Holding Left stops at the first item; a fresh press goes further.
        if (!focus.moveFocus(FocusDirection.Left) && it.nativeKeyEvent.repeatCount == 0) left()
        true
    }.focusProperties {
        onExit = {
            if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
        }
    }.focusGroup()
}

/** One focusable thing. Lifts on focus the way tvOS does; also works by touch. */
@Composable
fun Focusable(
    onClick: () -> Unit, modifier: Modifier = Modifier, lift: Float = 1.09f, id: String? = null,
    content: @Composable (focused: () -> Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    // Read only while placing and drawing, so moving focus never rebuilds a card.
    val focus = source.collectIsFocusedAsState()
    val isFocused = remember(focus) { { focus.value } }
    val scale by animateFloatAsState(if (focus.value) lift else 1f, tween(240, easing = LinearOutSlowInEasing), label = "lift")
    val requester = remember { FocusRequester() }
    if (id != null) LaunchedEffect(id) {
        if (FocusMemory.restore == id) {
            FocusMemory.restore = null
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
    Box(
        // The focus target sits outside the scaling, so lifting a card never changes where rows think it is.
        modifier.layout { m, c ->
            val p = m.measure(c)
            layout(p.width, p.height) { p.place(0, 0, if (focus.value) 1f else 0f) }
        }
            .focusRequester(requester)
            .clickable(source, indication = null, onClick = onClick)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) { content(isFocused) }
}

@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, id: String? = null) =
    Focusable(onClick, modifier, 1.06f, id) { focused ->
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(if (focused()) Color.White else Color.White.copy(alpha = .2f))
                .padding(horizontal = 24.dp, vertical = 11.dp),
        ) { Label(text, 14.sp, if (focused()) Color.Black else Color.White, FontWeight.SemiBold) }
    }

/** The finished picture for a card: kept from last time if there is one, otherwise put together now. */
fun cardPicture(c: Context, a: CardArt, style: Style): ImageRequest? {
    val big = style == Style.Big
    val poster = style == Style.Poster || style == Style.Ranked
    val url = (if (big) a.big ?: a.wide else if (poster) a.picture ?: a.wide else a.wide ?: a.picture) ?: return null
    val logo = if (big) a.bigLogo else if (poster) a.logo else a.wideLogo
    val name = "${if (poster) Style.Poster else style}|$url|$logo"
    val request = ImageRequest.Builder(c).size(if (big) 780 else 350, if (big) 780 else 525)
    val ready = Baked.find(name)
    return if (ready != null) request.data(ready).build() else request.data(url).transformations(LogoArt(c, logo, style, name)).build()
}

/** The picture on a card. Everything is already painted into one image, so it costs one draw. */
@Composable
fun Art(t: Title, style: Style, modifier: Modifier, focused: () -> Boolean) {
    val big = style == Style.Big
    val poster = style == Style.Poster || style == Style.Ranked
    val context = LocalContext.current
    val art by produceState(Tmdb.cachedArt(t), t.key) {
        if (value == null) value = try { Tmdb.art(t) } catch (e: CancellationException) { throw e }
        catch (e: Exception) { CardArt(t.poster, null, t.backdrop, null, "", t.backdrop) }
    }
    Box(modifier.graphicsLayer { shape = if (big) BigShape else CardShape; clip = true; shadowElevation = if (focused()) 16.dp.toPx() else 3.dp.toPx() }.background(CardColor)) {
        val a = art ?: return@Box
        val url = if (big) a.big ?: a.wide else if (poster) a.picture ?: a.wide else a.wide ?: a.picture
        if (url == null) Label(t.name, 14.sp, weight = FontWeight.SemiBold, lines = 3, modifier = Modifier.align(Alignment.Center).padding(12.dp))
        else AsyncImage(remember(a) { cardPicture(context, a, style) },
            t.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (poster && a.logo != null) Label(a.genre, 10.5.sp, if (focused()) Color.White else Color.White.copy(alpha = .55f), FontWeight.Medium,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        if (big) {
            if (a.bigLogo == null) Label(t.name, 26.sp, weight = FontWeight.Bold, lines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 54.dp))
            Label(a.short, 12.5.sp, weight = FontWeight.Medium, modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 16.dp, bottom = 30.dp))
        }
    }
}

enum class Style { Wide, Poster, Ranked, Big }

/** Opens a title along with the ones beside it, so Left and Right can move between them. */
typealias Open = (List<Title>, Int) -> Unit

@Composable
private fun ShelfTitle(name: String, edge: Dp, active: () -> Boolean) {
    val rise by animateFloatAsState(if (active()) 1f else 0f, tween(220), label = "title")
    Label(name, 15.5.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = edge)
        .graphicsLayer { alpha = .55f + .45f * rise; translationY = -7.dp.toPx() * rise })
}

/** A titled row. It only slides when the next card would leave the screen, exactly as far as needed. */
@Composable
fun Strip(
    name: String, edge: Dp, shown: () -> Float = { 1f }, left: () -> Unit = Menu::show,
    state: LazyListState = rememberLazyListState(cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .6f, behindFraction = .4f) }),
    header: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val pivot = with(LocalDensity.current) { edge.toPx() }
    val slide = remember(pivot) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
                offset < pivot -> offset - pivot
                offset + size > containerSize - pivot -> offset + size - containerSize + pivot
                else -> 0f
            }
        }
    }
    var active by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 13.dp).onFocusChanged { active = it.hasFocus }) {
        Box(Modifier.graphicsLayer { alpha = shown() }) { if (header != null) header() else ShelfTitle(name, edge) { active } }
        CompositionLocalProvider(LocalBringIntoViewSpec provides slide) {
            LazyRow(
                Modifier.sideways(left),
                state,
                contentPadding = PaddingValues(start = edge, end = edge, top = 7.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), content = content,
            )
        }
    }
}

@Composable
fun Shelf(name: String, items: List<Title>, edge: Dp, style: Style = Style.Poster, screen: String, shown: () -> Float = { 1f }, left: () -> Unit = Menu::show, open: Open) {
    if (items.isEmpty()) return
    Strip(name, edge, shown, left) {
        itemsIndexed(items, key = { _, t -> t.key }) { i, t ->
            val id = "$screen|$name|${t.key}"
            TitleCard(t, style, i, id) { FocusMemory.opened[screen] = id; open(items, i) }
        }
    }
}

@Composable
fun TitleCard(t: Title, style: Style, index: Int = 0, id: String? = null, onClick: () -> Unit) {
    val context = LocalContext.current
    val screen = LocalConfiguration.current
    var resting by remember { mutableStateOf(false) }
    // Resting on a card prepares its page, so the artwork is already there when it opens.
    if (resting) LaunchedEffect(t.key) {
        delay(350)
        SingletonImageLoader.get(context).enqueue(backdrop(context, t.backdrop, screen.screenWidthDp / screen.screenHeightDp.toFloat()))
        try { Tmdb.details(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { /* The page asks again. */ }
    }
    Box(Modifier.onFocusChanged { resting = it.hasFocus }) { Card(t, style, index, id, onClick) }
}

@Composable
private fun Card(t: Title, style: Style, index: Int, id: String?, onClick: () -> Unit) {
    if (style == Style.Wide) {
        val film = t.film
        val other = if (film == null) Store.watching.find { it.title.key == t.key } else null
        val progress = film?.let { Store.resume[it.id] } ?: other?.fraction
        Focusable(onClick, Modifier.width(160.dp), 1.09f, id) { f ->
            Box {
                Art(t, Style.Wide, Modifier.fillMaxWidth().height(114.dp), f)
                if (progress != null) Row(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    val ink = Color.White.copy(alpha = if (f()) 1f else .7f)
                    Icon(R.drawable.ic_play, 10.dp, ink)
                    Box(Modifier.width(18.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .4f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(.08f, 1f)).background(ink))
                    }
                    Label(if (film != null) Store.left(film.id) else other?.tag.orEmpty(), 11.sp, ink, FontWeight.Medium)
                }
            }
        }
    } else if (style == Style.Big) Focusable(onClick, Modifier.width(280.dp), 1.07f, id) { f ->
        Art(t, style, Modifier.fillMaxWidth().height(350.dp), f)
    } else Focusable(onClick, Modifier.width(130.dp), 1.1f, id) { f ->
        Box {
            Art(t, style, Modifier.fillMaxWidth().height(195.dp), f)
            if (style == Style.Ranked) Text("${index + 1}", Modifier.padding(start = 11.dp, top = 1.dp), style = Rank)
        }
    }
}

/** Large numerals that fade out towards the bottom. */
private val Rank = TextStyle(
    brush = Brush.verticalGradient(.35f to Color.White.copy(alpha = .95f), .85f to Color.White.copy(alpha = .35f)),
    fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = Inter, letterSpacing = (-.03).em,
    shadow = Shadow(Color.Black.copy(alpha = .45f), blurRadius = 14f),
)

val CardShape = RoundedCornerShape(10.dp)
private val BigShape = RoundedCornerShape(16.dp)
