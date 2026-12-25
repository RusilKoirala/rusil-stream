package dev.astream

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.lifecycle.lifecycleScope
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlin.concurrent.thread

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var remote: Remote
    private var stream: TorrentStream? = null
    private var film: Film? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        film = Films.byId(intent.getStringExtra("film"))
        val f = film
        val local = intent.data
        if (f == null && local == null) { finish(); return }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())

        val normal = DefaultDataSource.Factory(this)
        val torrent = f?.let { TorrentStream(applicationContext, it) }.also { stream = it }
        val sources = DataSource.Factory { SchemeDataSource(normal.createDataSource(), torrent) }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        val item = MediaItem.Builder().setUri(if (f != null) "torrent://film/${f.id}".toUri() else local)
        if (f != null && f.subtitle.isNotEmpty()) {
            item.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(f.subtitle.toUri())
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("en").build()))
        }
        val from = if (intent.getBooleanExtra("start", false)) 0L else f?.let { Store.position(it.id) } ?: 0L
        player.setMediaItem(item.build(), from)

        val view = PlayerView(this).apply {
            setBackgroundColor(Color.BLACK)
            useController = false
            player = this@PlayerActivity.player
            subtitleView?.apply {
                setApplyEmbeddedStyles(false)
                setFractionalTextSize(.036f)
                setStyle(CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK,
                    ResourcesCompat.getFont(context, R.font.inter_medium) ?: Typeface.DEFAULT))
            }
        }
        remote = Remote(player, f, if (f == null) local else f.direct.toUri(), f?.name ?: local?.lastPathSegment?.substringAfterLast('/').orEmpty(),
            exit = ::finish, open = { next -> startActivity(Intent(this, PlayerActivity::class.java).putExtra("film", next.id)); finish() })
        val controls = ComposeView(this).apply {
            setParentCompositionContext(fullSpeedClock())
            setContent {
                PlayerControls(remote, { stream?.status().orEmpty() }) { view.subtitleView?.setBottomPaddingFraction(it) }
            }
        }
        setContentView(FrameLayout(this).apply { addView(view); addView(controls) })
        player.addListener(remote)
        player.prepare()
        player.playWhenReady = true
        // Switching the TV off must not lose the place.
        lifecycleScope.launch { while (true) { delay(30_000); if (player.isPlaying) save() } }
    }

    // The remote is handled in one place instead of by focus, so every key always does the same thing.
    @SuppressLint("RestrictedApi", "GestureBackNavigation")
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::remote.isInitialized) return super.dispatchKeyEvent(e)
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) remote.back()
            return true
        }
        if (e.keyCode !in Remote.keys) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) remote.key(e.keyCode, e.repeatCount)
        return true
    }

    override fun onStop() {
        super.onStop()
        if (!::player.isInitialized) return
        player.pause()
    }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) save()
    }

    private fun save() { film?.let { Store.savePosition(it.id, player.currentPosition, player.duration) } }

    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        stream?.let { thread { it.close() } }
        super.onDestroy()
    }
}

/** Sends torrent:// to the film torrent and everything else (local files, subtitles) to the normal source. */
@OptIn(UnstableApi::class)
private class SchemeDataSource(private val normal: DataSource, stream: TorrentStream?) : DataSource {
    private val torrent = stream?.let(::TorrentDataSource)
    private var current: DataSource? = null

    override fun addTransferListener(l: TransferListener) {
        normal.addTransferListener(l)
        torrent?.addTransferListener(l)
    }

    override fun open(spec: DataSpec): Long {
        val s = if (spec.uri.scheme == "torrent") checkNotNull(torrent) else normal
        current = s
        return s.open(spec)
    }

    override fun read(b: ByteArray, o: Int, l: Int) = current!!.read(b, o, l)
    override fun getUri(): Uri? = current?.uri
    override fun close() { current?.close(); current = null }
}
