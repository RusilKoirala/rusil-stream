package dev.astream

import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionParams
import com.frostwire.jlibtorrent.SettingsPack
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/** Downloads one bundled film torrent, in the order the player needs it. Data is deleted on close. */
class TorrentStream(private val context: Context, val film: Film) {
    private val lock = Any()
    private var session: SessionManager? = null
    private var handle: TorrentHandle? = null
    private var closed = false
    private val dir = File(context.cacheDir, "torrents")

    lateinit var file: File
        private set
    var size = 0L
        private set

    /** True when this device cannot hold the film, so it plays from the official host without the torrent. */
    @Volatile var directOnly = false
        private set
    private var offset = 0L
    private var pieceLength = 1

    /** Blocks until the torrent is running. Safe to call more than once. */
    fun start() = synchronized(lock) {
        if (closed) throw IOException("Stream closed")
        if (handle != null || directOnly) return@synchronized
        val info = TorrentInfo(context.assets.open("torrents/${film.id}.torrent").use { it.readBytes() })
        val files = info.files()
        val index = (0 until info.numFiles()).first { files.filePath(it).substringAfterLast('/') == film.video }
        size = files.fileSize(index)
        offset = files.fileOffset(index)
        pieceLength = info.pieceLength()
        file = File(dir, files.filePath(index))

        dir.deleteRecursively()
        dir.mkdirs()
        // Very large files do not fit in a 32-bit app's memory map.
        if (dir.usableSpace < size + (200L shl 20) || (!Process.is64Bit() && size > (600L shl 20))) {
            directOnly = true
            return@synchronized
        }
        val s = session ?: SessionManager().also {
            session = it
            it.start(SessionParams(SettingsPack().uploadRateLimit(20 * 1024).connectionsLimit(80)))
        }
        val priorities = Array(info.numFiles()) { if (it == index) Priority.NORMAL else Priority.IGNORE }
        s.download(info, dir, null, priorities, null, TorrentFlags.UPDATE_SUBSCRIBE)
        var tries = 0
        while (true) {
            val h = s.find(info)
            if (h != null && h.isValid) { handle = h; break }
            if (++tries > 100) throw IOException("The torrent could not be started.")
            Thread.sleep(50)
        }
    }

    /** Asks for the pieces just ahead of [position] first. */
    fun focus(position: Long, reset: Boolean) = synchronized(lock) {
        val h = handle ?: return@synchronized
        if (closed) return@synchronized
        if (reset) h.clearPieceDeadlines()
        val first = ((offset + position) / pieceLength).toInt()
        val last = ((offset + size - 1) / pieceLength).toInt()
        val ahead = ((24 shl 20) / pieceLength).coerceIn(4, 64)
        for (i in 0 until ahead) {
            val piece = first + i
            if (piece > last) break
            if (!h.havePiece(piece)) h.setPieceDeadline(piece, 200 + i * 300)
        }
    }

    /** Waits for the piece at [position]. Returns how many bytes can be read from there, or 0 if it took too long. */
    fun await(position: Long, limitMs: Long): Long {
        val end = SystemClock.elapsedRealtime() + limitMs
        val absolute = offset + position
        val piece = (absolute / pieceLength).toInt()
        while (true) {
            val ready = synchronized(lock) {
                if (closed) throw IOException("Stream closed")
                handle!!.havePiece(piece)
            }
            if (ready && file.exists()) break
            if (SystemClock.elapsedRealtime() > end) return 0
            try { Thread.sleep(60) } catch (e: InterruptedException) { throw InterruptedIOException() }
        }
        return minOf((piece + 1L) * pieceLength - absolute, size - position)
    }

    fun status(): String = synchronized(lock) {
        val h = handle
        if (directOnly) return@synchronized "Loading…"
        if (closed || h == null) return@synchronized "Starting…"
        val s = h.status()
        val peers = s.numPeers()
        "$peers ${if (peers == 1) "source" else "sources"}  ·  %.1f MB/s".format(s.downloadPayloadRate() / 1048576.0)
    }

    fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true
        handle = null
        session?.stop()
        session = null
        dir.deleteRecursively()
        Unit
    }
}

@OptIn(UnstableApi::class)
class TorrentDataSource(private val stream: TorrentStream) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var input: RandomAccessFile? = null
    private var position = 0L
    private var remaining = 0L
    private var ready = 0L
    private var direct: Response? = null

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        stream.start()
        uri = spec.uri
        position = spec.position
        if (position > stream.size) throw IOException("Position is past the end of the file")
        remaining = stream.size - position
        if (spec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining, spec.length)
        ready = 0
        stream.focus(position, reset = true)
        transferStarted(spec)
        return remaining
    }

    override fun read(buffer: ByteArray, start: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        if (ready <= 0 && direct == null) {
            if (!stream.directOnly) {
                stream.focus(position, reset = false)
                ready = stream.await(position, 4000)
            }
            if (ready == 0L) direct = openDirect()
        }
        direct?.let { d ->
            val n = d.body!!.byteStream().read(buffer, start, minOf(length.toLong(), remaining, CHUNK - directRead).toInt())
            if (n < 0) throw IOException("The connection to the film host ended early")
            position += n
            remaining -= n
            directRead += n
            bytesTransferred(n)
            // Go back to the torrent every so often, in case it has caught up.
            if (directRead >= CHUNK) closeDirect()
            return n
        }
        val f = input ?: RandomAccessFile(stream.file, "r").also { it.seek(position); input = it }
        val n = f.read(buffer, start, minOf(length.toLong(), remaining, ready).toInt())
        if (n < 0) throw IOException("Film data is missing on disk")
        position += n
        remaining -= n
        ready -= n
        bytesTransferred(n)
        return n
    }

    private var directRead = 0L

    private fun openDirect(): Response {
        val last = minOf(position + CHUNK, stream.size) - 1
        val request = Request.Builder().url(stream.film.direct).header("Range", "bytes=$position-$last").build()
        val response = Tmdb.http.newCall(request).execute()
        if (response.code != 206) {
            response.close()
            throw IOException("The film host returned error ${response.code}")
        }
        directRead = 0
        return response
    }

    private fun closeDirect() {
        direct?.close()
        direct = null
        input?.close()
        input = null
        ready = 0
    }

    override fun getUri() = uri

    override fun close() {
        closeDirect()
        if (uri != null) { uri = null; transferEnded() }
    }
}

private const val CHUNK = 32L shl 20
