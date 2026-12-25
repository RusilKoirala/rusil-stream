package dev.astream

import android.app.Application
import android.annotation.SuppressLint
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionContext
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory

class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Account.init(this)
        Store.init(this)
        Tmdb.init(this)
        Baked.init(this)
        Snapshot.init(this)
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Tmdb.http.newBuilder().cache(null).build() })) }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("image_cache")).maxSizeBytes(60L shl 20).build() }
        .build()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Menu.open = false
        window.setBackgroundDrawable(PageColor.toArgb().toDrawable()) // The theme starts black, to match the opening screen.
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        setContent(fullSpeedClock()) { Root() }
    }

    // Compose uses the Back key to drop focus, which strands a TV remote. Send it to our back handlers instead.
    @SuppressLint("RestrictedApi", "GestureBackNavigation")
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val back = e.keyCode == KeyEvent.KEYCODE_BACK
        if (Opening.showing && (back || e.keyCode in Remote.keys)) {
            if (back && e.action == KeyEvent.ACTION_UP) finish()
            return true
        }
        if (!back) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) onBackPressedDispatcher.onBackPressed()
        return true
    }
}

/**
 * Many TVs are set to run animations at a fraction of their length, which turns glides into jumps.
 * Play ours at the designed length, unless animations are switched off completely.
 */
fun ComponentActivity.fullSpeedClock(): CompositionContext {
    val system = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val scale = object : MotionDurationScale {
        override val scaleFactor = if (system == 0f) 0f else 1f
    }
    return window.decorView.createLifecycleAwareWindowRecomposer(scale, lifecycle)
}
