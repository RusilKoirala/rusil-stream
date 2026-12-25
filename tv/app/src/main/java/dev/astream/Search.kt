@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package dev.astream

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Kept while a result is open, so coming back shows the same results at once. */
private object Last {
    var text = ""
    var results: List<Title> = emptyList()
}

private val Line = Color.White.copy(alpha = .18f)

@Composable
fun SearchScreen(edge: Dp, open: Open, browse: (Category) -> Unit) {
    var text by remember { mutableStateOf(Last.text) }
    var results by remember { mutableStateOf(Last.results) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(text, Store.key) {
        if (text == Last.text && results.isNotEmpty()) return@LaunchedEffect
        Last.text = text
        note = ""
        if (text.isBlank()) { results = emptyList(); Last.results = results; return@LaunchedEffect }
        delay(300)
        try {
            results = Tmdb.search(text.trim())
            Last.results = results
            if (results.isEmpty()) note = "No results for “${text.trim()}”"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { note = e.message ?: "Search failed. Check your internet connection." }
    }
    if (LocalConfiguration.current.screenWidthDp > 700) TvSearch(text, { text = it }, results, note, edge, open, browse)
    else Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(top = 84.dp)) {
        Field(text, "Movies, Shows, and More", { text = it }, Modifier.padding(horizontal = edge)) {}
        if (note.isNotEmpty()) Label(note, 15.sp, Dim, lines = 3, modifier = Modifier.padding(start = edge, top = 18.dp, end = edge))
        else if (text.isBlank()) Browse(edge, {}, open, { text = it }, browse)
        else TitleGrid(results, "Search", edge) { items, i -> open(listOf(items[i]), 0) }
    }
}

@Composable
private fun TvSearch(text: String, type: (String) -> Unit, results: List<Title>, note: String, edge: Dp, open: Open, browse: (Category) -> Unit) {
    val back = remember { FocusMemory.restore != null }
    var typing by remember { mutableStateOf(!back) }
    // The keyboard slides away as soon as the remote moves into the results, which then use the whole width.
    val keys by animateFloatAsState(if (typing) 1f else 0f, tween(380, easing = CubicBezierEasing(.25f, .75f, .2f, 1f)), label = "keyboard")
    val first = remember { FocusRequester() }
    val keyboard = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!back) { delay(60); runCatching { first.requestFocus() } } }
    val toKeys = { runCatching { keyboard.requestFocus() }; Unit }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 43.dp, top = 74.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(R.drawable.ic_search, 32.dp, Color.White.copy(alpha = .45f))
            Label(text.ifEmpty { "Movies, Shows, and More" }, 28.sp, Color.White.copy(alpha = if (text.isEmpty()) .32f else .6f), FontWeight.Bold, modifier = Modifier.padding(start = 13.dp))
        }
        Keyboard(text, type, first, Modifier.offset(x = 37.dp, y = 134.dp)
            .graphicsLayer { alpha = keys; translationX = -90.dp.toPx() * (1 - keys) }
            .focusRequester(keyboard).onFocusChanged { if (it.hasFocus) typing = true })
        Box(Modifier.fillMaxSize().padding(top = 126.dp).graphicsLayer { translationX = 256.dp.toPx() * keys }
            .onFocusChanged { if (it.hasFocus) typing = false }.focusRestorer().focusGroup()) {
            when {
                note.isNotEmpty() -> Label(note, 17.sp, Dim, FontWeight.Medium, 3, Modifier.padding(start = edge, top = 24.dp).width(560.dp))
                text.isBlank() -> Browse(edge, toKeys, open, type, browse)
                else -> Results(results, edge, toKeys, open)
            }
        }
    }
}

private val Letters = ('a'..'z').map { it.toString() }
private val Digits = ('1'..'9').map { it.toString() } + listOf("0", "-", "'", "&", ".", ",", ":", "!", "?")

@Composable
private fun Keyboard(text: String, type: (String) -> Unit, first: FocusRequester, modifier: Modifier) {
    var numbers by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(modifier.width(222.dp).onKeyEvent {
        if (it.key != Key.DirectionLeft || it.type != KeyEventType.KeyDown) return@onKeyEvent false
        if (!focus.moveFocus(FocusDirection.Left) && it.nativeKeyEvent.repeatCount == 0) Menu.show()
        true
    }.focusRestorer(first).focusGroup()) {
        Row(Modifier.padding(start = 6.dp).clip(CircleShape).background(Color.White.copy(alpha = .03f)).padding(1.dp)) {
            listOf("abc", "123").forEachIndexed { i, name ->
                val on = numbers == (i == 1)
                Focusable({ numbers = i == 1 }, Modifier.width(104.dp).onFocusChanged { if (it.isFocused) numbers = i == 1 }, 1f) { f ->
                    Box(Modifier.fillMaxWidth().height(31.dp).clip(CircleShape).background(if (f()) Color.White else if (on) Color.White.copy(alpha = .14f) else Color.Transparent), Alignment.Center) {
                        Label(name, 13.sp, if (f()) Color.Black else Color.White.copy(alpha = if (on) 1f else .55f), FontWeight.SemiBold)
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        (if (numbers) Digits else Letters).chunked(6).forEachIndexed { r, row ->
            Row {
                row.forEachIndexed { c, k ->
                    Focusable({ type(text + k) }, Modifier.size(37.dp, 38.dp).then(if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier), 1f) { f ->
                        Box(Modifier.fillMaxSize().padding(horizontal = 2.dp).graphicsLayer { if (f()) { shadowElevation = 8.dp.toPx(); shape = RoundedCornerShape(8.dp) } }
                            .clip(RoundedCornerShape(8.dp)).background(if (f()) Color.White else Color.Transparent), Alignment.Center) {
                            Label(k, 21.sp, if (f()) Color.Black else Color.White.copy(alpha = .55f), FontWeight.Medium)
                        }
                    }
                }
            }
        }
        Row {
            Wide({ type("$text ") }) { ink -> Label("SPACE", 14.sp, ink, FontWeight.Medium) }
            Wide({ type(text.dropLast(1)) }) { ink -> Icon(R.drawable.ic_delete, 22.dp, ink) }
            Wide({ type("") }) { ink -> Label("CLEAR", 14.sp, ink, FontWeight.Medium) }
        }
    }
}

@Composable
private fun Wide(onClick: () -> Unit, content: @Composable (Color) -> Unit) = Focusable(onClick, Modifier.size(74.dp, 37.dp), 1f) { f ->
    Box(Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(8.dp)).background(if (f()) Color.White else Color.Transparent), Alignment.Center) {
        content(if (f()) Color.Black else Color.White.copy(alpha = .55f))
    }
}

@Composable
private fun Browse(edge: Dp, left: () -> Unit, open: Open, search: (String) -> Unit, browse: (Category) -> Unit) {
    val list = rememberLazyListState()
    val picks by produceState(emptyList<Title>()) {
        value = try { if (Store.key.isEmpty()) Tmdb.freeFilms() else Tmdb.list("trending/tv/week", "tv") } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }
    val free by produceState(emptyList<Title>()) { value = Tmdb.freeFilms() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides Still) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 140.dp)) {
            if (Store.key.isNotEmpty()) item(key = "browse") {
                Settled(list, 0) {
                    Column {
                        Box(Modifier.padding(start = edge, end = edge, top = 6.dp).fillMaxWidth().height(1.dp).background(Line))
                        Strip("Browse", edge, left = left) {
                            itemsIndexed(Category.all, key = { _, c -> c.name }) { i, c ->
                                val id = "Search|${c.name}"
                                Focusable({ FocusMemory.opened["Search"] = id; browse(c) }, Modifier.width(130.dp), 1.1f, id) { f -> CategoryCard(c, i, f) }
                            }
                        }
                    }
                }
            }
            val before = if (Account.searches.isEmpty()) 1 else 2
            if (before == 2) item(key = "recent") {
                Settled(list, 1) { Strip("Recent Searches", edge, left = left) { itemsIndexed(Account.searches, key = { _, q -> q }) { _, q -> Pill(q, { left(); search(q) }) } } }
            }
            item(key = "picks") { Settled(list, before) { Shelf("Popular Searches", picks, edge, screen = "Search", left = left, open = open) } }
            item(key = "free") { Settled(list, before + 1) { Shelf("Free to Watch", free, edge, screen = "Search", left = left, open = open) } }
        }
    }
}

/** A film still in two tones: black through to the category's colour. */
@Composable
private fun CategoryCard(c: Category, index: Int, focused: () -> Boolean) {
    val picture by produceState<String?>(null, c.name) {
        // Different places in each list, so neighbouring cards do not show the same film.
        value = try { c.titles().let { l -> l.getOrNull((index * 3 + 1) % l.size.coerceAtLeast(1)) }?.let { t -> Tmdb.art(t).let { it.big ?: it.picture } } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
    val ink = Color(c.color)
    val tint = remember(c.name) {
        fun row(k: Float) = floatArrayOf(.30f * k * 1.15f, .59f * k * 1.15f, .11f * k * 1.15f, 0f, 0f)
        ColorFilter.colorMatrix(ColorMatrix(row(ink.red) + row(ink.green) + row(ink.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
    }
    Box(Modifier.fillMaxWidth().height(195.dp).graphicsLayer { shape = CardShape; clip = true; shadowElevation = if (focused()) 16.dp.toPx() else 3.dp.toPx() }
        .background(ink.copy(alpha = 1f, red = ink.red * .4f, green = ink.green * .4f, blue = ink.blue * .4f))) {
        AsyncImage(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = tint)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.6f to Color.Transparent, 1f to Color.Black.copy(alpha = .55f))))
        Label(c.name, 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 8.dp, bottom = 9.dp))
    }
}

@Composable
private fun Results(results: List<Title>, edge: Dp, left: () -> Unit, open: Open) {
    val list = rememberLazyListState()
    val tabs = remember(results) {
        listOf("Top Results") + listOf("Movies" to "movie", "TV Shows" to "tv").filter { (_, type) -> results.any { it.type == type } }.map { it.first }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val on = tab.coerceAtMost(tabs.lastIndex)
    val current = remember { FocusRequester() }
    val shown = when (tabs[on]) { "Movies" -> results.filter { it.type == "movie" }; "TV Shows" -> results.filter { it.type == "tv" }; else -> results }
    if (results.isEmpty()) return
    CompositionLocalProvider(LocalBringIntoViewSpec provides Still) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 60.dp)) {
            item(key = "tabs") {
                Settled(list, 0) {
                    Row(Modifier.fillMaxWidth().padding(start = edge, end = edge, top = 12.dp, bottom = 26.dp), Arrangement.spacedBy(22.dp), Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(1.dp).background(Line))
                        Row(Modifier.sideways(left).focusRestorer(current)) {
                            tabs.forEachIndexed { i, name ->
                                Focusable({ tab = i }, Modifier.then(if (i == on) Modifier.focusRequester(current) else Modifier).onFocusChanged { if (it.isFocused) tab = i }, 1.04f) { f ->
                                    Box(Modifier.height(33.dp).clip(CircleShape).background(if (f()) Color(0xFFF2F2F2) else if (i == on) Color.White.copy(alpha = .15f) else Color.Transparent)
                                        .padding(horizontal = 16.dp), Alignment.Center) {
                                        Label(name, 14.5.sp, if (f()) Color.Black else Color.White, FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        Box(Modifier.weight(1f).height(1.dp).background(Line))
                    }
                }
            }
            itemsIndexed(shown.chunked(3), key = { _, r -> r.first().key }) { i, row ->
                Settled(list, i + 1) {
                    Row(Modifier.padding(start = edge, bottom = 20.dp).sideways(left), Arrangement.spacedBy(20.dp)) { row.forEach { Result(it, open) } }
                }
            }
        }
    }
}

@Composable
private fun Result(t: Title, open: Open) {
    val id = "Search|${t.key}"
    Focusable({ FocusMemory.opened["Search"] = id; Account.searched(Last.text); open(listOf(t), 0) }, Modifier.size(280.dp, 80.dp), 1.07f, id) { f ->
        Row(Modifier.fillMaxSize().graphicsLayer { shape = RoundedCornerShape(14.dp); clip = true; shadowElevation = if (f()) 14.dp.toPx() else 1.dp.toPx() }
            .background(if (f()) Color(0xFF565658) else Color(0xFF3F3F41)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(t.poster?.replace("/w342/", "/w185/"), null, Modifier.size(40.dp, 60.dp).clip(RoundedCornerShape(5.dp)).background(CardColor), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 10.dp)) {
                Label(t.name, 14.sp, weight = FontWeight.Medium)
                Label(listOf(if (t.type == "tv") "TV Show" else "Movie", t.genre, t.year).filter { it.isNotEmpty() }.joinToString(" · "),
                    12.sp, Color.White.copy(alpha = .5f), FontWeight.Medium)
            }
        }
    }
}

@Composable
fun CategoryScreen(c: Category, screen: String, edge: Dp, open: Open) {
    var error by remember { mutableStateOf<String?>(null) }
    val titles by produceState(emptyList<Title>(), c.name) {
        try { value = c.titles() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not load. Check your internet connection." }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(titles.isEmpty()) {
        if (titles.isNotEmpty() && FocusMemory.restore == null) repeat(10) { delay(50); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    Column(Modifier.fillMaxSize().background(PageColor).statusBarsPadding()) {
        Label(c.name, 28.sp, weight = FontWeight.Bold, modifier = Modifier.padding(start = edge, top = 34.dp, bottom = 6.dp))
        if (titles.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { if (error == null) Spinner() else Label(error!!, 16.sp, lines = 3) }
        else Box(Modifier.focusRequester(first).focusGroup()) { TitleGrid(titles, screen, edge, open) }
    }
}
