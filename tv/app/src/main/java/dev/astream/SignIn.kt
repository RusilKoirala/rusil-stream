package dev.astream

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONException
import java.io.IOException

private val Quiet = Color.White.copy(alpha = .66f)
private const val OFFLINE = "Could not reach Rusil Stream. Check your internet connection."

/** Sign in with a phone, then pick a profile. */
@Composable
fun Welcome(tv: Boolean) {
    BackHandler(Account.fromSettings && Account.signedIn) { Account.close() }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to Color(0xFF3A3A3D), .45f to Color(0xFF1B1B1D), 1f to Color(0xFF0B0B0C)))) {
        Crossfade(Account.token != null, animationSpec = tween(450), label = "welcome") { if (it) Profiles() else Link(tv) }
    }
}

@Composable
private fun Link(tv: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var link by remember { mutableStateOf<LinkCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val button = remember { FocusRequester() }
    LaunchedEffect(attempt) {
        error = null
        link = null
        try {
            while (true) {
                val l = Account.newCode()
                link = l
                Opening.done()
                var waited = 0
                // A fresh code takes over a little before this one runs out.
                while (waited < l.seconds - 10) {
                    delay(3000)
                    waited += 3
                    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue
                    val status = try { Account.check(l) } catch (e: IOException) { "pending" } catch (e: JSONException) { "pending" }
                    if (status == "activated") return@LaunchedEffect
                    if (status == "expired") break
                }
            }
        } catch (e: IOException) { error = OFFLINE } catch (e: JSONException) { error = OFFLINE }
        link = null
        Opening.done()
    }
    // The page being left can take the focus with it, so ask a few times. There is only one button to land on.
    LaunchedEffect(Unit) { repeat(12) { delay(80); runCatching { button.requestFocus() } } }

    val intro = @Composable {
        Image(painterResource(R.drawable.logo), "Rusil Stream", Modifier.height(58.dp))
        Label("Sign In or Sign Up", 37.sp, weight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Centered("Your profiles, watchlist, Continue Watching and searches stay the same on your TV, phone and computer.", 13.sp, Modifier.padding(top = 16.dp).width(370.dp))
        Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(R.drawable.ic_lock, 14.dp, Quiet)
            Label("Used only to sync. No tracking.", 13.sp, Quiet, FontWeight.Medium)
        }
    }
    val card = RoundedCornerShape(26.dp)
    if (tv) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) { intro() }
        Column(
            Modifier.padding(end = 56.dp).width(322.dp).fillMaxHeight(.8f).clip(card).background(Color.White.copy(alpha = .09f)).border(.6.dp, Color.White.copy(alpha = .1f), card)
                .padding(horizontal = 24.dp), Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(186.dp), Alignment.Center) {
                val l = link
                if (l != null) Code(l.url) else if (error != null) Centered(error!!, 14.sp) else Spinner()
            }
            Label(if (error == null) "Scan Code to Continue" else "No Connection", 16.sp, weight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Text(buildAnnotatedString {
                val strong = SpanStyle(Color.White.copy(alpha = .92f), fontWeight = FontWeight.Bold)
                append("Use the camera on your phone or tablet. Or go to ")
                withStyle(strong) { append("rusilstream.app/link-device") }
                append(" and enter code ")
                withStyle(strong) { append(link?.code ?: "······") }
                append(".")
            }, Modifier.padding(top = 5.dp), style = TextStyle(Quiet, 12.sp, FontWeight.Medium, fontFamily = Inter, textAlign = TextAlign.Center, lineHeight = 16.5.sp))
            Row(Modifier.padding(vertical = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(.7.dp).background(Color.White.copy(alpha = .2f)))
                Label("OR", 12.sp, Quiet, FontWeight.SemiBold)
                Box(Modifier.weight(1f).height(.7.dp).background(Color.White.copy(alpha = .2f)))
            }
            Choice(if (error == null) "Get a New Code" else "Try Again", Modifier.focusRequester(button)) { attempt++ }
        }
    } else Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        intro()
        Box(Modifier.height(30.dp))
        if (error != null) Centered(error!!, 13.sp, Modifier.padding(bottom = 12.dp))
        Choice(if (error == null) "Continue in Browser" else "Try Again", Modifier.focusRequester(button)) {
            val l = link
            if (l != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, l.url.toUri())) } else if (error != null) attempt++
        }
    }
}

@Composable
private fun Centered(text: String, size: TextUnit, modifier: Modifier = Modifier) =
    Text(text, modifier, style = TextStyle(Quiet, size, FontWeight.Medium, fontFamily = Inter, textAlign = TextAlign.Center, lineHeight = size * 1.42f))

@Composable
private fun Choice(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Focusable(onClick, modifier.fillMaxWidth(), 1.04f) { f ->
    Box(Modifier.fillMaxWidth().height(37.dp).clip(CircleShape).background(if (f()) Color(0xFFEDEDEF) else Color.White.copy(alpha = .14f)), Alignment.Center) {
        Label(text, 14.5.sp, if (f()) Color.Black else Color.White, FontWeight.SemiBold)
    }
}

/** A code made of dots with a camera in the middle. The highest error correction makes up for the missing centre. */
@Composable
private fun Code(url: String) = Box(contentAlignment = Alignment.Center) {
    val dots = remember(url) { Encoder.encode(url, ErrorCorrectionLevel.H).matrix }
    val ink = Color(0xFFF0F0F2)
    Canvas(Modifier.fillMaxSize()) {
        val n = dots.width
        val s = size.width / n
        val hole = (n * .13f).toInt()
        val middle = n / 2
        for (y in 0 until n) for (x in 0 until n) {
            val corner = (x < 7 || x >= n - 7) && y < 7 || x < 7 && y >= n - 7
            val centre = x in middle - hole..middle + hole && y in middle - hole..middle + hole
            if (!corner && !centre && dots.get(x, y).toInt() == 1) drawCircle(ink, s * .5f, Offset((x + .5f) * s, (y + .5f) * s))
        }
        for ((x, y) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            drawRoundRect(ink, Offset((x + .5f) * s, (y + .5f) * s), Size(s * 6, s * 6), CornerRadius(s * 1.7f), Stroke(s))
            drawRoundRect(ink, Offset((x + 2) * s, (y + 2) * s), Size(s * 3, s * 3), CornerRadius(s * .7f))
        }
    }
    Icon(R.drawable.ic_camera, 40.dp, ink)
}

@Composable
private fun Profiles() {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Profile>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var locked by remember { mutableStateOf<Profile?>(null) }
    val first = remember { FocusRequester() }
    fun choose(p: Profile) { if (p.locked) locked = p else scope.launch { Account.choose(p) } }
    LaunchedEffect(attempt) {
        error = null
        list = null
        try {
            val found = Account.profiles()
            if (found.size == 1 && !found[0].locked && !Account.fromSettings) { Account.choose(found[0]); return@LaunchedEffect }
            list = found
        } catch (e: IOException) { error = OFFLINE } catch (e: JSONException) { error = OFFLINE }
        Opening.done()
    }
    LaunchedEffect(list, error, locked) { if (locked == null) repeat(20) { delay(60); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    BackHandler(locked != null) { locked = null }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        val l = list
        val pin = locked
        if (pin != null) Pin(pin) { scope.launch { Account.choose(pin) } }
        else if (l == null && error == null) Spinner()
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label(if (error != null) "No Connection" else if (l!!.isEmpty()) "Create a Profile" else "Who’s Watching?", 30.sp, weight = FontWeight.Bold)
            if (error != null || l!!.isEmpty()) {
                Centered(error ?: "Your account has no profiles yet. Make one at rusilstream.app, then try again.", 14.sp, Modifier.padding(top = 12.dp, bottom = 24.dp).width(360.dp))
                Box(Modifier.width(230.dp)) { Choice("Try Again", Modifier.focusRequester(first)) { attempt++ } }
            } else Row(Modifier.padding(top = 38.dp), Arrangement.spacedBy(30.dp)) {
                l.forEachIndexed { i, p ->
                    Focusable({ choose(p) }, Modifier.width(112.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier), 1.1f) { f ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(104.dp).border(3.dp, if (f()) Color.White else Color.Transparent, CircleShape).padding(6.dp).clip(CircleShape).background(CardColor), Alignment.Center) {
                                Label(p.name.take(1).uppercase(), 36.sp, weight = FontWeight.SemiBold)
                                if (p.avatar != null) AsyncImage(p.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Row(Modifier.padding(top = 9.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                                val ink = if (f()) Color.White else Quiet
                                Label(p.name, 14.5.sp, ink, FontWeight.SemiBold, modifier = Modifier.weight(1f, false))
                                if (p.locked) Icon(R.drawable.ic_lock, 12.dp, ink)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pin(who: Profile, unlocked: () -> Unit) {
    var entered by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("Enter the PIN for ${who.name}") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(20) { delay(60); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    LaunchedEffect(entered) {
        if (entered.length < 4) return@LaunchedEffect
        note = try { if (Account.unlocks(who, entered)) { unlocked(); return@LaunchedEffect } else "That PIN is not right. Try again." }
            catch (e: IOException) { OFFLINE } catch (e: JSONException) { OFFLINE }
        entered = ""
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Label(note, 24.sp, weight = FontWeight.Bold, lines = 2)
        Row(Modifier.padding(vertical = 30.dp), Arrangement.spacedBy(16.dp)) {
            repeat(4) { Box(Modifier.size(15.dp).clip(CircleShape).background(if (it < entered.length) Color.White else Color.White.copy(alpha = .22f))) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { c -> if (c == ' ') Box(Modifier.size(62.dp, 44.dp)) else Digit(c, if (c == '1') Modifier.focusRequester(first) else Modifier) {
                        if (c == '<') entered = entered.dropLast(1) else if (entered.length < 4) entered += c
                    } }
                }
            }
        }
    }
}

@Composable
private fun Digit(c: Char, modifier: Modifier, onClick: () -> Unit) = Focusable(onClick, modifier.size(62.dp, 44.dp), 1.08f) { f ->
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(if (f()) Color(0xFFEDEDEF) else Color.White.copy(alpha = .1f)), Alignment.Center) {
        val ink = if (f()) Color.Black else Color.White
        if (c == '<') Icon(R.drawable.ic_delete, 20.dp, ink) else Label("$c", 19.sp, ink, FontWeight.SemiBold)
    }
}
