@file:OptIn(ExperimentalComposeUiApi::class)

package dev.astream

import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Date
import kotlin.math.abs

class Entry(val name: String, @param:DrawableRes val icon: Int)

object Menu {
    val entries = listOf(
        Entry("Search", R.drawable.ic_search), Entry("Home", R.drawable.ic_home),
        Entry("Library", R.drawable.ic_library), Entry("Settings", R.drawable.ic_settings),
    )
    var open by mutableStateOf(false)

    /** Title pages have no side menu. */
    var available = true

    fun show() { if (available) open = true }
}

@Composable
fun Icon(@DrawableRes id: Int, size: Dp, color: Color = Color.White) =
    Image(painterResource(id), null, Modifier.size(size), colorFilter = ColorFilter.tint(color))

private val RowHeight = 33.dp
private val Pitch = 38.dp
private val Inset = 17.dp
private const val Shrink = 8

/** A small blurred snapshot of the page, taken as the menu opens. Blurring once keeps the animation at full speed. */
class Glass(private val layer: GraphicsLayer) {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    private var wanted by mutableStateOf(false)

    val source = Modifier.drawWithContent {
        if (wanted) layer.record(IntSize((240.dp.toPx() / Shrink).toInt(), (350.dp.toPx() / Shrink).toInt())) {
            drawRect(PageColor)
            scale(1f / Shrink, Offset.Zero) { this@drawWithContent.drawContent() }
        }
        drawContent()
    }

    suspend fun take() {
        wanted = true
        repeat(2) { withFrameNanos { } }
        image = try {
            val shot = layer.toImageBitmap()
            withContext(Dispatchers.Default) { blur(shot.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), 5).asImageBitmap() }
        } catch (e: IllegalStateException) { null } // No frame yet: the plain tint is used.
        wanted = false
    }

    fun clear() { image = null }
}

@Composable
fun rememberGlass(): Glass {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Glass(layer) }
}

/** The small "‹ Home" pill. Pressing Left or Back grows it into the full menu. */
@Composable
fun MenuPill(tab: String, visible: Boolean, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "pill")
    val entry = Menu.entries.first { it.name == tab }
    Row(
        modifier.padding(start = 20.dp, top = 29.dp).graphicsLayer { this.alpha = alpha }
            .focusProperties { canFocus = false }.clickable(enabled = visible, onClick = Menu::show),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(R.drawable.ic_back, 17.dp, Color.White.copy(alpha = .8f))
        Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .35f)).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(23.dp).clip(CircleShape).background(Color.White.copy(alpha = .22f)), Alignment.Center) { Icon(entry.icon, 13.dp) }
            Label(entry.name, 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, end = 13.dp))
        }
    }
}

@Composable
fun SideMenu(tab: String, glass: Glass, select: (String) -> Unit) {
    val open = Menu.open
    val current = Menu.entries.indexOfFirst { it.name == tab }
    var index by remember { mutableIntStateOf(current) }
    val focus = remember { FocusRequester() }
    val shown by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 230 else 200, easing = FastOutSlowInEasing), label = "menu")
    val slide by animateFloatAsState(index.toFloat(), tween(130, easing = FastOutSlowInEasing), label = "highlight")
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    LaunchedEffect(open, tab) {
        if (!open) {
            // Reset once the panel is out of sight, so it always opens on the current page.
            delay(220)
            index = current
            glass.clear()
            return@LaunchedEffect
        }
        runCatching { focus.requestFocus() }
        while (true) { time = DateFormat.getTimeFormat(context).format(Date()); delay(5000) }
    }
    LaunchedEffect(open) { if (open) glass.take() }
    if (open) Box(Modifier.fillMaxSize().focusProperties { canFocus = false }.clickable(null, null) { Menu.open = false })
    val reveal = remember { Path() }
    Column(
        Modifier.padding(start = Inset, top = Inset).width(179.dp)
            .graphicsLayer {
                alpha = (shown * 1.4f).coerceAtMost(1f)
                val s = .8f + .2f * shown
                scaleX = s; scaleY = s
                transformOrigin = TransformOrigin(.06f, .04f)
            }
            // The panel unrolls downwards while it scales up.
            .drawWithContent {
                if (shown > 0f) {
                    val r = CornerRadius(28.dp.toPx())
                    reveal.reset()
                    reveal.addRoundRect(RoundRect(0f, 0f, size.width, size.height * (.25f + .75f * shown), r))
                    clipPath(reveal) { this@drawWithContent.drawContent() }
                }
            }
            .drawBehind {
                val shot = glass.image
                if (shot != null) drawImage(shot, dstOffset = IntOffset(-Inset.roundToPx(), -Inset.roundToPx()),
                    dstSize = IntSize(shot.width * Shrink, shot.height * Shrink), filterQuality = FilterQuality.Medium)
                drawRect(Color(0xFF1E1E20), alpha = if (shot != null) .66f else .92f)
            }.border(.6.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(28.dp))
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) when (e.key) {
                    Key.DirectionUp -> index = (index - 1).coerceAtLeast(0)
                    Key.DirectionDown -> index = (index + 1).coerceAtMost(Menu.entries.lastIndex)
                    Key.DirectionRight -> Menu.open = false
                }
                // Select on release, so the same press cannot also click something on the page.
                if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter)) select(Menu.entries[index].name)
                true
            }
            .focusProperties { canFocus = open }.focusRequester(focus).focusable()
            .padding(start = 9.5.dp, end = 9.5.dp, top = 14.5.dp, bottom = 5.dp),
    ) {
        Row(Modifier.padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            val who = Account.profile
            if (who?.avatar != null) AsyncImage(who.avatar, null, Modifier.size(25.dp).clip(CircleShape).background(Color(0xFF9A9CA6)), contentScale = ContentScale.Crop)
            else Image(painterResource(R.drawable.logo), null, Modifier.size(25.dp))
            Label(who?.name ?: "Rusil Stream", 12.5.sp, Color.White.copy(alpha = .75f), FontWeight.Medium, modifier = Modifier.padding(start = 7.dp).weight(1f))
            Label(time, 11.sp, Color.White.copy(alpha = .4f), FontWeight.Medium)
        }
        Spacer(Modifier.height(28.dp))
        Box(Modifier.drawBehind {
            // The resting mark on the current page, then the white highlight, which is slightly larger than its row.
            fun pill(at: Float, grow: Float, color: Color) {
                val h = RowHeight.toPx() + 2 * grow
                drawRoundRect(color, Offset(-grow, Pitch.toPx() * at - grow), Size(size.width + 2 * grow, h), CornerRadius(h / 2))
            }
            pill(current.toFloat(), 0f, Color.White.copy(alpha = .1f))
            pill(slide, 2.2.dp.toPx(), Color(0xFFEBEBED))
        }) {
            Column {
                Menu.entries.forEachIndexed { i, entry ->
                    val on by remember(i) { derivedStateOf { abs(slide - i) < .5f } }
                    Row(
                        Modifier.fillMaxWidth().height(Pitch).padding(bottom = Pitch - RowHeight)
                            .focusProperties { canFocus = false }.clickable(null, null, enabled = open) { select(entry.name) }
                            .padding(start = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background((if (on) Color.Black else Color.White).copy(alpha = .1f)), Alignment.Center) {
                            Icon(entry.icon, 13.dp, if (on) Color.Black else Color.White.copy(alpha = .9f))
                        }
                        Label(entry.name, 13.sp, if (on) Color.Black else Color.White.copy(alpha = .88f), FontWeight.Medium, modifier = Modifier.padding(start = 7.dp))
                    }
                }
            }
        }
    }
}
