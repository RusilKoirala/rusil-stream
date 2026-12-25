package dev.astream

import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Image
import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The screen shown while the app starts. It leaves once Home can appear with its pictures already in place. */
object Opening {
    var showing by mutableStateOf(true)
        private set

    fun done() { showing = false }

    /** Covers Home again while it loads, after signing in. */
    fun begin() { showing = true }

    /** Loads what the first screen shows, and the two rows under it. Slow connections get the page anyway after a while. */
    suspend fun prepare(c: Context, page: Page, ratio: Float) {
        val loader = SingletonImageLoader.get(c)
        withTimeoutOrNull(9000) {
            coroutineScope {
                val banner = page.hero.take(2).map { t ->
                    async {
                        quietly { loader.execute(backdrop(c, t.backdrop, ratio)) }
                        quietly { Tmdb.details(t)?.logo?.let { loader.execute(ImageRequest.Builder(c).data(it).build()) } }
                    }
                }
                val cards = page.rows.take(2).flatMap { r -> r.items.take(if (r.style == Style.Big) 4 else 7).map { it to r.style } }.map { (t, style) ->
                    async { quietly { cardPicture(c, Tmdb.art(t), style)?.let { loader.execute(it) } } }
                }
                (banner + cards).awaitAll()
            }
        }
    }

    private suspend fun quietly(work: suspend () -> Unit) {
        try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { /* a missing picture must not hold up the page */ }
    }
}

@Composable
fun OpeningScreen() {
    val shown by animateFloatAsState(if (Opening.showing) 1f else 0f, tween(480), label = "opening")
    if (!Opening.showing && shown == 0f) return
    var logo by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        logo = true
        delay(900)
        waiting = true
        delay(19_000)
        Opening.done() // Whatever happens, never stay stuck here.
    }
    val mark by animateFloatAsState(if (logo) 1f else 0f, tween(420), label = "logo")
    val spin by animateFloatAsState(if (waiting) 1f else 0f, tween(420), label = "spinner")
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }.background(Color.Black), Alignment.Center) {
        Image(painterResource(R.drawable.logo), "Rusil Stream", Modifier.height(96.dp).graphicsLayer { alpha = mark; val s = .96f + .04f * mark; scaleX = s; scaleY = s })
        Box(Modifier.offset(y = 110.dp).graphicsLayer { alpha = spin }) { Spinner(24.dp) }
    }
}

/** Twelve fading spokes, the way Apple draws a wait. */
@Composable
fun Spinner(size: Dp = 32.dp) {
    val turn by rememberInfiniteTransition(label = "spinner").animateFloat(0f, 12f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val spoke = Size(w * .085f, w * .27f)
        for (i in 0 until 12) rotate(i * 30f) {
            val age = (turn.toInt() - i + 12) % 12
            drawRoundRect(Color.White.copy(alpha = (1f - age / 12f) * .75f + .15f), Offset((w - spoke.width) / 2, 0f), spoke, CornerRadius(spoke.width / 2))
        }
    }
}
