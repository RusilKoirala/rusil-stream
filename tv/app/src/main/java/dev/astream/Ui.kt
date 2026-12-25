@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package dev.astream

import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class Row(val name: String, val items: List<Title>, val style: Style = Style.Poster)
/** One step into the app: a title with its neighbours, or a category. */
class Stop(val titles: List<Title>, val index: Int, val category: Category? = null) {
    val key get() = category?.name ?: titles[index].key
}

class Page(val hero: List<Title>, val rows: List<Row>)

private val pages = HashMap<String, Page>()

/** Calls [part] each time another row is ready, so the first visit fills in from the top. */
private suspend fun loadPage(part: (Page) -> Unit): Page = coroutineScope {
    val free = async { Tmdb.freeFilms() }
    if (Store.key.isEmpty()) return@coroutineScope Page(free.await(), listOf(Row("Free to Watch", free.await())))
    fun movies(vararg q: Pair<String, String>): suspend () -> List<Title> = { Tmdb.list("discover/movie", "movie", *q) }
    fun shows(vararg q: Pair<String, String>): suspend () -> List<Title> = { Tmdb.list("discover/tv", "tv", *q) }
    val anime = shows("with_genres" to "16", "with_original_language" to "ja")
    val hero = async { Tmdb.list("trending/all/day").take(8) }
    // Same rhythm as Apple's page: a Top 10, then big cards, then a few rows of posters, then big cards again.
    val rows = listOf<Triple<String, Style, suspend () -> List<Title>>>(
        Triple("Top 10 This Week", Style.Ranked) { Tmdb.list("trending/all/week").take(10) },
        Triple("Make It a Movie Night", Style.Big, movies("vote_average.gte" to "7.4", "vote_count.gte" to "3000")),
        Triple("Popular Movies", Style.Poster) { Tmdb.list("movie/popular", "movie") },
        Triple("Your Next Watch", Style.Big, shows("vote_average.gte" to "8", "vote_count.gte" to "1500")),
        Triple("Popular TV Shows", Style.Poster) { Tmdb.list("tv/popular", "tv") },
        Triple("Nail-Biting Suspense", Style.Poster, movies("with_genres" to "53")),
        Triple("Anime", Style.Big, anime),
        Triple("Big-Time Action", Style.Poster, movies("with_genres" to "28")),
        Triple("Free to Watch", Style.Poster) { free.await() },
    ).let { it.take(2) + it.last() + it.drop(2).dropLast(1) }.map { (n, s, f) -> async { Row(n, f(), s) } }
    var page = Page(hero.await(), emptyList())
    rows.forEach { page = Page(page.hero, page.rows + it.await()); part(page) }
    page
}

fun play(c: Context, f: Film) = c.startActivity(Intent(c, PlayerActivity::class.java).putExtra("film", f.id))

fun trailer(c: Context, key: String) = try {
    c.startActivity(Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=$key".toUri()))
} catch (e: ActivityNotFoundException) {
    Toast.makeText(c, "Install YouTube or a browser to watch trailers.", Toast.LENGTH_LONG).show()
}

@Composable
fun Root() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val edge = if (maxWidth > 700.dp) 40.dp else 20.dp
    val height = maxHeight
    var tab by rememberSaveable { mutableStateOf("Home") }
    val stack = remember { mutableStateListOf<Stop>() }
    val holder = rememberSaveableStateHolder()
    val density = LocalDensity.current
    // Scroll only as far as needed, leaving room for row titles above and card labels below.
    val vertical = remember(density) {
        val top = with(density) { 84.dp.toPx() }
        val bottom = with(density) { 40.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
                offset < top -> offset - top
                offset + size > containerSize - bottom -> offset + size - containerSize + bottom
                else -> 0f
            }
        }
    }
    val open: Open = { items, i -> stack.add(Stop(items, i)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(Account.profile) {
        // Changes made on the website or a phone show up here within a minute.
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { Account.sync(); delay(60_000) } }
    }
    if (Account.asking) {
        LaunchedEffect(Unit) { if (!Account.fromSettings) { stack.clear(); tab = "Home" } }
        Welcome(maxWidth > 700.dp)
        OpeningScreen()
        return@BoxWithConstraints
    }
    fun screenOf(depth: Int) = if (depth == 0) "tab" else "$depth:${stack[depth - 1].key}"

    SideEffect { Menu.available = stack.isEmpty() }
    BackHandler(stack.isNotEmpty()) {
        val leaving = screenOf(stack.size)
        stack.removeAt(stack.lastIndex)
        holder.removeState(leaving)
        FocusMemory.restore = FocusMemory.opened[if (stack.isEmpty()) tab else screenOf(stack.size)]
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides vertical) {
        AnimatedContent(
            stack.size to stack.lastOrNull(), label = "screen",
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(260)) },
        ) { (depth, at) ->
            val screen = if (at == null) "tab" else "$depth:${at.key}"
            holder.SaveableStateProvider(screen) {
                if (at?.category != null) CategoryScreen(at.category, screen, edge, open)
                else if (at != null) DetailScreen(at.titles, at.index, screen, edge, height, open)
                else Main(tab, { tab = it }, edge, height, open) { stack.add(Stop(emptyList(), 0, it)) }
            }
        }
    }
    OpeningScreen()
}

@Composable
private fun Main(tab: String, select: (String) -> Unit, edge: Dp, height: Dp, open: Open, browse: (Category) -> Unit) {
    var atTop by remember { mutableStateOf(true) }
    var focused by remember { mutableStateOf(false) }
    val content = remember { FocusRequester() }
    val holder = rememberSaveableStateHolder()
    val browsing = tab == "Home"
    LaunchedEffect(browsing) { if (!browsing) Opening.done() }
    // Back opens the menu; Back again, with the menu open, leaves the app.
    BackHandler(!Menu.open) { Menu.show() }
    LaunchedEffect(tab, Menu.open) {
        if (Menu.open) return@LaunchedEffect
        if (FocusMemory.restore != null) delay(700)
        // A new page may still be loading, so keep offering it the focus for a few seconds.
        repeat(300) {
            if (focused) return@LaunchedEffect
            runCatching { content.requestFocus() }
            delay(80)
        }
    }
    val glass = rememberGlass()
    Box(Modifier.fillMaxSize()) {
        Crossfade(tab, glass.source, animationSpec = tween(300), label = "tab") { t ->
            Box(Modifier.sideways().then(if (t == tab) Modifier.onFocusChanged { focused = it.hasFocus } else Modifier)) {
                Box((if (t == tab) Modifier.focusRequester(content) else Modifier).focusRestorer().focusGroup()) {
                    holder.SaveableStateProvider(t) {
                        when (t) {
                            "Search" -> SearchScreen(edge, open, browse)
                            "Library" -> LibraryScreen(edge, open)
                            "Settings" -> SettingsScreen(edge)
                            else -> BrowseScreen(t, edge, height, { if (t == tab) atTop = it }, open)
                        }
                    }
                }
            }
        }
        MenuPill(tab, !Menu.open && (!browsing || atTop))
        SideMenu(tab, glass) { select(it); Menu.open = false }
    }
}

/** Pages never scroll by themselves: [Settled] moves them, and only when the remote reaches another row. */
val Still = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

private val Glide = CubicBezierEasing(.22f, .7f, .2f, 1f)

/** Brings a row to the middle of the screen when it gains focus. Moving left and right inside it leaves the page still. */
@Composable
fun Settled(list: LazyListState, index: Int, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val nudge = with(LocalDensity.current) { 8.dp.toPx() } // Row titles sit above the cards, so the cards' middle is a little lower.
    var had by remember { mutableStateOf(false) }
    Box(Modifier.onFocusChanged { now ->
        if (now.hasFocus && !had) scope.launch {
            fun find() = list.layoutInfo.visibleItemsInfo.find { it.index == index }
            if (find() == null) list.animateScrollToItem(index, -list.layoutInfo.viewportSize.height / 4)
            val row = find() ?: return@launch
            val by = if (index == 0) row.offset.toFloat() else row.offset + row.size / 2f + nudge - list.layoutInfo.viewportSize.height / 2f
            var done = 0f
            // Outranks the framework's own focus scrolling, which would otherwise cut this short.
            if (by != 0f) list.scroll(MutatePriority.UserInput) { animate(0f, by, animationSpec = tween(420, easing = Glide)) { v, _ -> done += scrollBy(v - done) } }
        }
        had = now.hasFocus
    }) { content() }
}

@Composable
private fun BrowseScreen(tab: String, edge: Dp, height: Dp, atTop: (Boolean) -> Unit, open: Open) {
    val cacheKey = "$tab|${Store.key}"
    var page by remember(cacheKey) { mutableStateOf(pages[cacheKey]) }
    var error by remember(cacheKey) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val ratio = LocalConfiguration.current.let { it.screenWidthDp / height.value }
    LaunchedEffect(cacheKey, attempt) {
        if (page != null) { Opening.done(); return@LaunchedEffect }
        error = null
        val kept = withContext(Dispatchers.IO) { Snapshot.read() }
        if (kept != null) {
            if (Opening.showing) Opening.prepare(context, kept, ratio)
            page = kept
            pages[cacheKey] = kept
            if (Snapshot.age() < 3_600_000) return@LaunchedEffect
            delay(5000) // Let the page on screen finish loading its pictures first.
        }
        try {
            // A kept page stays put while it is being used. The newer one appears the next time the app opens.
            val fresh = loadPage { if (kept == null && !Opening.showing) page = it }
            if (kept == null) {
                if (Opening.showing) Opening.prepare(context, fresh, ratio)
                page = fresh
                pages[cacheKey] = fresh
            }
            withContext(Dispatchers.IO) { if (Store.key.isNotEmpty()) Snapshot.write(fresh) }
        }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (page == null) error = e.message ?: "Could not load. Check your internet connection." }
    }
    LaunchedEffect(page == null, error) {
        if (page != null) delay(450) // Time for the page to be drawn behind the opening screen.
        if (page != null || error != null) Opening.done()
    }
    val list = rememberLazyListState(cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) })
    val top by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 120 } }
    LaunchedEffect(top) { atTop(top) }

    val p = page
    if (p == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            if (error == null) Spinner()
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label(error!!, 16.sp, lines = 3)
                Spacer(Modifier.height(18.dp))
                Pill("Try Again", { attempt++ })
            }
        }
        return
    }
    // Rows below the fold are only prepared after a scroll. Nudge by a pixel while idle so the first Down is smooth.
    LaunchedEffect(Unit) {
        delay(900)
        if (list.firstVisibleItemIndex == 0 && !list.isScrollInProgress) { list.scrollBy(1f); delay(50); list.scrollBy(-1f) }
    }
    val resume = Store.resume
    CompositionLocalProvider(LocalBringIntoViewSpec provides Still) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = height * .3f)) {
        item(key = "hero") {
            Settled(list, 0) { Hero(p.hero, tab, edge, height, list, open) }
        }
        val going = if (tab != "Home") emptyList() else (p.rows.flatMap { it.items }.mapNotNull { t -> t.film?.takeIf { it.id in resume }?.let { t to Store.at(it.id) } } +
            Store.watching.map { it.title to it.at }).sortedByDescending { it.second }.map { it.first }.distinctBy { it.key }
        if (going.isNotEmpty()) item(key = "continue") { Settled(list, 1) { Shelf("Continue Watching", going, edge, Style.Wide, screen = tab, open = open) } }
        val before = if (going.isEmpty()) 1 else 2
        itemsIndexed(p.rows, key = { _, r -> r.name }) { i, r -> Settled(list, i + before) { Shelf(r.name, r.items, edge, r.style, tab, open = open) } }
    } }
}

/** One fixed size, so a picture prepared ahead of time is found again in memory. */
fun backdrop(c: Context, url: String?, ratio: Float): ImageRequest {
    val name = "back|$ratio|$url"
    val ready = Baked.find(name) ?: return ImageRequest.Builder(c).data(url).size(1280, 720).transformations(Scrim(ratio, name)).build()
    return ImageRequest.Builder(c).data(ready).size(1280, 720).build()
}

@Composable
fun Backdrop(url: String?, ratio: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val request = remember(url, ratio) { backdrop(context, url, ratio) }
    AsyncImage(request, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
}

@Composable
fun Logo(t: Title, d: Details?) {
    var failed by remember(t.key) { mutableStateOf(false) }
    if (d?.logo != null && !failed) AsyncImage(d.logo, t.name, onError = { failed = true }, modifier = Modifier.widthIn(max = 240.dp).height(88.dp),
        contentScale = ContentScale.Fit, alignment = Alignment.BottomStart)
    else Label(t.name, 34.sp, weight = FontWeight.Bold, lines = 2)
}

/** Round glass buttons that turn white on focus. With [text] they become the wide main button. */
@Composable
fun HeroButton(icon: Int, text: String? = null, plain: Boolean = false, modifier: Modifier = Modifier, id: String? = null, onClick: () -> Unit) =
    Focusable(onClick, modifier, 1.08f, id) { focused ->
        val ink = if (focused()) Color.Black else Color.White
        Row(
            Modifier.height(34.dp).then(if (text == null) Modifier.width(34.dp) else Modifier.widthIn(min = 112.dp).padding(end = 4.dp))
                .clip(CircleShape).background(if (focused()) Color(0xFFEBEBED) else if (plain) Color.Transparent else Color.Black.copy(alpha = .5f))
                .padding(horizontal = if (text == null) 0.dp else 18.dp),
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            Icon(icon, 19.dp, ink)
            if (text != null) Label(text, 14.5.sp, ink, FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
        }
    }

@Composable
private fun Hero(items: List<Title>, tab: String, edge: Dp, height: Dp, list: LazyListState, open: Open) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    var index by rememberSaveable { mutableIntStateOf(0) }
    var step by remember { mutableIntStateOf(1) }
    fun move(by: Int) { step = by; index = (index + by + items.size) % items.size }
    LaunchedEffect(index, items, Menu.open) { if (!Menu.open) { delay(9000); move(1) } }
    val t = items[index % items.size]
    val d = rememberDetails(t)
    val ratio = LocalConfiguration.current.let { it.screenWidthDp / height.value }
    val info = { FocusMemory.opened[tab] = "$tab|hero"; open(items, index % items.size) }
    // The first row overlaps the bottom of the artwork.
    // Everything in the banner leaves a little faster than the page scrolls; the artwork faster still.
    val drift = { by: Float -> if (list.firstVisibleItemIndex == 0) -by * list.firstVisibleItemScrollOffset else 0f }
    Box(Modifier.fillMaxWidth().height(height * .815f).graphicsLayer { translationY = drift(.21f) }) {
        AnimatedContent(
            index % items.size, Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(height)
                .graphicsLayer { translationY = drift(.23f) }.clipToBounds(),
            transitionSpec = {
                val by = step
                slideInHorizontally(tween(650, easing = FastOutSlowInEasing)) { it * by } togetherWith
                    slideOutHorizontally(tween(650, easing = FastOutSlowInEasing)) { -it * by / 4 }
            }, label = "hero",
        ) { i -> Backdrop(items[i].backdrop, ratio) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = edge, end = edge, bottom = 84.dp).widthIn(max = 330.dp)) {
            Crossfade(t to d, animationSpec = tween(450), label = "text") { (title, details) ->
                Column(Modifier.height(190.dp), Arrangement.Bottom) {
                    Logo(title, details)
                    Label(details?.short ?: title.year, 12.5.sp, weight = FontWeight.Medium, modifier = Modifier.padding(top = 13.dp))
                    Label(title.overview, 12.sp, Color.White.copy(alpha = .5f), FontWeight.Medium, lines = 2, modifier = Modifier.padding(top = 9.dp))
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = edge, bottom = 36.dp)
                .sideways { if (index % items.size == 0) Menu.show() else move(-1) },
            Arrangement.spacedBy(11.dp),
        ) {
            val f = t.film
            val key = d?.trailer
            // One button whose meaning changes, so the remote keeps its place when the banner moves on.
            HeroButton(
                if (f == null && key == null) R.drawable.ic_info else R.drawable.ic_play,
                if (f != null) (if (f.id in Store.resume) "Resume" else "Play") else if (key != null) "Trailer" else "Details", id = "$tab|play",
            ) { if (f != null) play(context, f) else if (key != null) trailer(context, key) else info() }
            val saved = Store.watchlist.any { it.key == t.key }
            HeroButton(if (saved) R.drawable.ic_check else R.drawable.ic_plus) { Store.toggle(t) }
            HeroButton(R.drawable.ic_info, id = "$tab|hero", onClick = info)
            HeroButton(R.drawable.ic_next, plain = true) { move(1) }
        }
        Row(Modifier.align(Alignment.BottomCenter).clip(CircleShape).background(Color.Black.copy(alpha = .3f)).padding(horizontal = 6.dp, vertical = 4.dp),
            Arrangement.spacedBy(6.dp)) {
            items.indices.forEach {
                val on = it == index % items.size
                Box(Modifier.height(5.dp).width(if (on) 14.dp else 5.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 1f else .35f)))
            }
        }
    }
}

@Composable
fun rememberDetails(t: Title): Details? {
    var d by remember(t.key) { mutableStateOf<Details?>(null) }
    LaunchedEffect(t.key) {
        try { d = Tmdb.details(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { /* page still works without extras */ }
    }
    return d
}

@Composable
fun Field(value: String, hint: String, change: (String) -> Unit, modifier: Modifier = Modifier, done: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    BasicTextField(
        value, change, modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, singleLine = true,
        textStyle = TextStyle(Color.White, 18.sp, fontFamily = Inter), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { done(); focus.moveFocus(FocusDirection.Down) },
        decorationBox = { inner ->
            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = if (focused) .24f else .12f)).padding(horizontal = 18.dp, vertical = 13.dp)) {
                if (value.isEmpty()) Label(hint, 18.sp, Dim)
                inner()
            }
        },
    )
}

@Composable
fun TitleGrid(items: List<Title>, screen: String, edge: Dp, open: Open) = LazyVerticalGrid(
    GridCells.Adaptive(130.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = edge, end = edge, top = 14.dp, bottom = 40.dp),
    horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
) {
    itemsIndexed(items, key = { _, t -> t.key }) { i, t ->
        val id = "$screen|${t.key}"
        TitleCard(t, Style.Poster, id = id) { FocusMemory.opened[screen] = id; open(items, i) }
    }
}

@Composable
private fun LibraryScreen(edge: Dp, open: Open) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) context.startActivity(Intent(context, PlayerActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 84.dp)) {
        Pill("Open a Video File", {
            try { picker.launch(arrayOf("video/*")) }
            catch (e: ActivityNotFoundException) { Toast.makeText(context, "This device has no file picker. Install a file manager first.", Toast.LENGTH_LONG).show() }
        }, Modifier.padding(start = edge))
        Label("Watchlist", 17.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = edge, top = 22.dp))
        if (Store.watchlist.isEmpty()) Label("Titles you add to your watchlist appear here.", 14.sp, Dim, modifier = Modifier.padding(start = edge, top = 10.dp))
        else TitleGrid(Store.watchlist, "Library", edge, open)
    }
}

@Composable
private fun SettingsScreen(edge: Dp) {
    val context = LocalContext.current
    var key by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    fun save() { if (key.isNotBlank()) Store.saveKey(key); editing = false; Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(start = edge, end = edge, top = 84.dp, bottom = 40.dp).widthIn(max = 620.dp),
        Arrangement.spacedBy(12.dp)) {
        Label("Rusil Stream Account", 17.sp, weight = FontWeight.SemiBold)
        Label("Signed in as ${Account.profile?.name.orEmpty()}. Your watchlist, Continue Watching and searches match your phone and computer.", 13.sp, Dim, lines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill("Switch Profile", { Account.switchProfile() })
            Pill("Sign Out", { Account.signOut() })
        }
        Spacer(Modifier.height(10.dp))
        Label("TMDB key", 17.sp, weight = FontWeight.SemiBold)
        Label("Adds posters, banners, trailers and search for all movies and shows. Get a free key at themoviedb.org/settings/api.", 13.sp, Dim, lines = 3)
        if (editing) {
            Field(key, "Paste your key", { key = it }) { save() }
            Pill("Save Key", { save() })
        } else Pill(if (Store.key.isEmpty()) "Add Key" else "Change Key", { key = ""; editing = true })
        Spacer(Modifier.height(10.dp))
        Label("Privacy", 17.sp, weight = FontWeight.SemiBold)
        Label("No tracking. Your watchlist, progress and searches are saved to your Rusil Stream account. While a torrent film plays, others sharing it can see your IP address.", 13.sp, Dim, lines = 4)
        Spacer(Modifier.height(10.dp))
        Label("This product uses the TMDB API but is not endorsed or certified by TMDB.", 12.sp, Dim, lines = 2)
    }
}
