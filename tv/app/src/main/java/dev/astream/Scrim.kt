package dev.astream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import coil3.transform.Transformation

/** Crops a backdrop to the banner and paints the dark edges into it once, so drawing it costs a single plain image. */
class Scrim(private val ratio: Float, private val name: String) : Transformation() {
    override val cacheKey = "scrim2-$ratio"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val scale = minOf(1f, input.width / (input.height * ratio))
        val srcW = (input.height * ratio * scale).toInt().coerceAtMost(input.width)
        val srcH = (srcW / ratio).toInt().coerceAtMost(input.height)
        val left = (input.width - srcW) / 2
        val out = createBitmap(srcW, srcH)
        val c = Canvas(out)
        c.drawBitmap(input, Rect(left, 0, left + srcW, srcH), Rect(0, 0, srcW, srcH), Paint(Paint.FILTER_BITMAP_FLAG))
        val w = srcW.toFloat()
        val h = srcH.toFloat()
        val p = Paint(Paint.DITHER_FLAG)
        fun shade(x0: Float, y0: Float, x1: Float, y1: Float, from: Int, to: Int) {
            p.shader = LinearGradient(x0, y0, x1, y1, from shl 24, to shl 24, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
        }
        shade(0f, 0f, 0f, h * .22f, 0x66, 0)
        shade(0f, 0f, w * .58f, 0f, 0xB8, 0)
        shade(0f, h * .45f, 0f, h, 0, 0xBF)
        Baked.keep(name, out)
        if (Build.VERSION.SDK_INT < 26) return out
        return out.copy(Bitmap.Config.HARDWARE, false) ?: out
    }
}

/** The page behind a scrolled title: its own artwork, heavily blurred and fading to black. Tiny, because it is stretched. */
class Frost : Transformation() {
    override val cacheKey = "frost"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val small = createBitmap(96, 54)
        Canvas(small).drawBitmap(input, null, Rect(0, 0, 96, 54), Paint(Paint.FILTER_BITMAP_FLAG))
        val out = blur(small, 6)
        val p = Paint(Paint.DITHER_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 54f, intArrayOf(0x59000000, 0x73000000, 0xE6000000.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        Canvas(out).drawRect(0f, 0f, 96f, 54f, p)
        return out
    }
}

/** Paints shading and the title's logo into the artwork once, so each card on screen is one plain image. */
class LogoArt(private val context: Context, private val logo: String?, private val style: Style, private val name: String) : Transformation() {
    override val cacheKey = "art-$style-$logo"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        var complete = true
        val big = style == Style.Big
        val wide = style == Style.Wide
        val w = if (big) 560 else if (wide) 350 else 286
        val h = if (big) 700 else if (wide) 250 else 429
        val out = createBitmap(w, h)
        val c = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val s = maxOf(w / input.width.toFloat(), h / input.height.toFloat())
        val dw = input.width * s
        val dh = input.height * s
        c.drawBitmap(input, null, RectF((w - dw) / 2, 0f, (w + dw) / 2, dh), smooth)
        if (logo != null || wide || big) {
            // Big cards fade into their own colour, the others into black.
            val ink = if (big) ground(out) else 0
            val from = h * if (wide) .6f else if (big) .42f else .5f
            val alphas = if (wide) intArrayOf(0, 0x40, 0x99) else if (big) intArrayOf(0, 0xE0, 0xFF) else intArrayOf(0, 0xB8, 0xF5)
            smooth.shader = LinearGradient(0f, from, 0f, h.toFloat(), IntArray(3) { alphas[it] shl 24 or ink }, floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, from, w.toFloat(), h.toFloat(), smooth)
            smooth.shader = null
        }
        if (logo != null) {
            val limit = if (big) 420 else 300
            val request = ImageRequest.Builder(context).data(logo).allowHardware(false).size(limit, limit).build()
            val mark = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            if (mark != null) {
                // Very wide logos get the full width, tall ones are held to a sensible height.
                val k = minOf((if (big) 380f else if (wide) 150f else 214f) / mark.width, (if (big) 125f else if (wide) 90f else 92f) / mark.height)
                val lw = mark.width * k
                val lh = mark.height * k
                val x = if (big) 40f else if (wide) 26f else (w - lw) / 2
                val y = if (big) h - 112f - lh else if (wide) (h - 40f - lh) / 2 else h - 60f - lh
                if (isDark(mark)) smooth.colorFilter = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
                c.drawBitmap(mark, null, RectF(x, y, x + lw, y + lh), smooth)
            } else complete = false
        }
        if (complete) Baked.keep(name, out)
        if (Build.VERSION.SDK_INT < 26) return out
        return out.copy(Bitmap.Config.HARDWARE, false) ?: out
    }

    /** A dark version of the colour along the bottom of the picture. */
    private fun ground(b: Bitmap): Int {
        var r = 0; var g = 0; var bl = 0; var n = 0
        for (y in b.height * 7 / 10 until b.height step 12) for (x in 0 until b.width step 12) {
            val p = b[x, y]
            r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255; n++
        }
        val k = .34f / n
        return ((r * k).toInt() shl 16) or ((g * k).toInt() shl 8) or (bl * k).toInt()
    }

    /** Black logos would vanish on the shading, so those are drawn in white. */
    private fun isDark(b: Bitmap): Boolean {
        var light = 0L
        var n = 0
        for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) {
            val p = b[x, y]
            if (p ushr 24 > 128) { light += maxOf(p shr 16 and 255, p shr 8 and 255, p and 255); n++ }
        }
        return n > 0 && light / n < 70
    }
}

/** Three quick box blurs, close to a real Gaussian. Only used on a thumbnail-sized picture. */
fun blur(b: Bitmap, radius: Int): Bitmap {
    val w = b.width
    val h = b.height
    var a = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    var t = IntArray(w * h)
    fun pass(n: Int, lines: Int, at: (Int, Int) -> Int) {
        for (l in 0 until lines) for (i in 0 until n) {
            var r = 0; var g = 0; var bl = 0
            for (k in -radius..radius) {
                val p = a[at(l, (i + k).coerceIn(0, n - 1))]
                r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255
            }
            val d = radius * 2 + 1
            t[at(l, i)] = (255 shl 24) or (r / d shl 16) or (g / d shl 8) or bl / d
        }
        val swap = a; a = t; t = swap
    }
    repeat(3) {
        pass(w, h) { l, i -> l * w + i }
        pass(h, w) { l, i -> i * w + l }
    }
    return createBitmap(w, h).also { it.setPixels(a, 0, w, 0, 0, w, h) }
}
