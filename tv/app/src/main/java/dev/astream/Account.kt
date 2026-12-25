package dev.astream

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class Profile(val id: String, val name: String, val avatar: String?, val locked: Boolean)

/** A code to approve on a phone. [token] starts working once it has been approved. */
class LinkCode(val code: String, val token: String?, val seconds: Int) {
    val url get() = "${Account.SITE}/link-device?code=$code"
}

/**
 * The Rusil Stream account. Keeps the watchlist, progress and searches the same as on the website.
 * The app opens only once someone is signed in; after that it also works offline.
 */
object Account {
    const val SITE = BuildConfig.SITE
    private lateinit var p: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val http by lazy { Tmdb.http.newBuilder().cache(null).callTimeout(25, TimeUnit.SECONDS).build() }

    var token by mutableStateOf<String?>(null)
        private set
    var profile by mutableStateOf<Profile?>(null)
        private set
    var searches by mutableStateOf<List<String>>(emptyList())
        private set

    /** The sign-in or profile screen is showing. */
    var asking by mutableStateOf(false)
        private set
    var fromSettings = false
        private set
    val signedIn get() = token != null && profile != null

    fun init(c: Context) {
        p = c.getSharedPreferences("account", Context.MODE_PRIVATE)
        token = p.getString("token", null)
        profile = p.getString("profile", null)?.let { Profile(it, p.getString("name", "")!!, p.getString("avatar", null), false) }
        searches = JSONArray(p.getString("searches", "[]")).strings()
        asking = token == null || profile == null
    }

    fun switchProfile() { fromSettings = true; asking = true }

    fun close() { asking = false; fromSettings = false }

    // Signing in

    suspend fun newCode(): LinkCode {
        val o = JSONObject(good(call("POST", "device-auth/generate", JSONObject().put("holdsToken", true), null)))
        return LinkCode(o.getString("code"), o.optString("deviceToken").ifEmpty { null }, o.optInt("expiresIn", 600))
    }

    /** "pending", "expired", or "activated", which also signs this device in. */
    suspend fun check(l: LinkCode): String {
        val o = JSONObject(good(if (l.token != null) call("GET", "device-auth/status", key = l.token) else call("GET", "device-auth/status?code=${l.code}", key = null)))
        val status = o.optString("status")
        if (status == "activated") {
            val t = l.token ?: o.getString("token")
            p.edit().putString("token", t).apply()
            token = t
        }
        return status
    }

    suspend fun profiles(): List<Profile> = JSONArray(good(call("GET", "profiles"))).objects().map {
        val picture = it.text("avatarUrl")
        Profile(it.getString("_id"), it.text("name"), if (picture.startsWith("/")) SITE + picture else picture.ifEmpty { null }, it.optBoolean("pinEnabled"))
    }

    suspend fun unlocks(who: Profile, pin: String) =
        JSONObject(good(call("POST", "profiles/${who.id}/verify-pin", JSONObject().put("pin", pin)))).optBoolean("valid")

    suspend fun choose(who: Profile) {
        // Another person's list must not be mixed into this one.
        lock.withLock {
            if (p.getString("profile", null).let { it != null && it != who.id }) forget()
            p.edit().putString("profile", who.id).putString("name", who.name).putString("avatar", who.avatar).apply()
            profile = who
        }
        if (!fromSettings) {
            Opening.begin()
            FocusMemory.restore = "Home|play"
        }
        close()
        sync()
    }

    fun signOut() {
        val old = token
        scope.launch {
            lock.withLock {
                forget()
                p.edit().clear().apply()
                lockOut()
                profile = null
            }
            try { call("DELETE", "device-auth/status", key = old) } catch (e: IOException) { /* Offline: this device has forgotten the token either way. */ }
        }
    }

    /** Back to the sign-in screen. */
    private fun lockOut() { token = null; fromSettings = false; asking = true }

    private fun forget() {
        Store.clearHistory()
        searches = emptyList()
        p.edit().remove("synced").remove("pending").remove("searches").apply()
    }

    // Keeping in step

    fun syncSoon() { if (signedIn) scope.launch { sync() } }

    /** Remembers a watchlist change until the server has it, so changes made offline are not lost. */
    fun changed(t: Title, added: Boolean) {
        if (!signedIn || t.id < 0) return
        pending = pending.filter { it.drop(1) != t.key } + ((if (added) "+" else "-") + t.key)
        syncSoon()
    }

    fun searched(text: String) {
        if (!signedIn || text.isBlank()) return
        val q = text.trim()
        keepSearches((listOf(q) + searches.filter { it != q }).take(10))
        val who = profile!!.id
        scope.launch { try { call("POST", "searches", JSONObject().put("profileId", who).put("query", q)) } catch (e: IOException) { /* Only a convenience. */ } }
    }

    private fun keepSearches(l: List<String>) {
        searches = l
        p.edit().putString("searches", JSONArray(l).toString()).apply()
    }

    private var pending: List<String>
        get() = JSONArray(p.getString("pending", "[]")).strings()
        set(v) = p.edit().putString("pending", JSONArray(v).toString()).apply()

    suspend fun sync() {
        lock.withLock {
            val who = profile?.id ?: return
            if (token == null) return
            try {
                // The first time, what was already saved on this device joins the account.
                val first = !p.getBoolean("synced", false)
                if (first) Store.watchlist.reversed().filter { it.id > 0 }.forEach { t -> if (pending.none { it.drop(1) == t.key }) pending = pending + "+${t.key}" }
                syncWatchlist(who)
                syncProgress(who, first)
                keepSearches(JSONArray(good(call("GET", "searches?profileId=$who"))).strings())
                p.edit().putBoolean("synced", true).apply()
            } catch (e: Unauthorized) {
                // The site also answers this way when its database is briefly unreachable, so make sure first.
                val gone = try { val r = call("GET", "device-auth/status"); r.code == 400 || (r.code == 200 && JSONObject(r.text).optString("status") == "expired") }
                    catch (e: IOException) { false } catch (e: JSONException) { false }
                if (gone) { p.edit().remove("token").apply(); lockOut() }
            } catch (e: IOException) { /* Offline. The next round catches up. */ } catch (e: JSONException) { /* Not our server's answer, such as a Wi-Fi login page. */ }
        }
    }

    private suspend fun syncWatchlist(who: String) {
        for (op in pending) {
            val type = op.drop(1).substringBefore('/')
            val id = op.substringAfter('/')
            val r = if (op[0] == '+') call("POST", "watchlist", JSONObject().put("profileId", who).put("contentId", id).put("contentType", type))
                else call("DELETE", "watchlist/$id?profileId=$who")
            // Already there and already gone are both fine.
            if (r.code != 409 && r.code != 404) good(r)
            pending = pending - op
        }
        val list = JSONArray(good(call("GET", "watchlist?profileId=$who"))).objects().map {
            Title(it.getInt("id"), it.text("type"), it.text("title"), it.text("overview"), Tmdb.picture(it.text("posterPath"), "w342"), Tmdb.picture(it.text("backdropPath"), "w1280"),
                it.text("releaseDate").take(4), it.optDouble("voteAverage", 0.0), it.optJSONArray("genreIds")?.optInt(0)?.let(Tmdb::genre) ?: "")
        }
        // Something may have changed while the answer was on its way.
        val late = pending
        Store.keepWatchlist(Store.watchlist.filter { t -> t.id < 0 || "+${t.key}" in late } + list.filter { "-${it.key}" !in late })
    }

    private suspend fun syncProgress(who: String, first: Boolean) {
        val films = Tmdb.freeFilms().filter { it.id > 0 && it.film != null }
        suspend fun send(t: Title, pos: Long, length: Long) {
            good(call("POST", "watch-progress", JSONObject().put("profileId", who).put("contentId", t.id).put("contentType", "movie")
                .put("currentTime", pos / 1000).put("duration", length / 1000).put("percentageWatched", (pos * 100.0 / length).coerceIn(0.0, 100.0))
                .put("title", t.name).put("year", t.year).put("rating", t.rating)
                .put("posterPath", t.poster?.let { "/" + it.substringAfterLast('/') } ?: JSONObject.NULL)
                .put("backdropPath", t.backdrop?.let { "/" + it.substringAfterLast('/') } ?: JSONObject.NULL)))
        }
        for (t in films) Store.unsent(t.film!!.id)?.let { (pos, length) -> send(t, pos, length); Store.sent(t.film!!.id, pos) }

        val seen = HashSet<String>()
        val others = ArrayList<Watching>()
        for (o in JSONArray(good(call("GET", "watch-progress?profileId=$who"))).objects()) {
            val id = o.getInt("contentId")
            val type = o.text("contentType")
            val now = (o.optDouble("currentTime", 0.0) * 1000).toLong()
            val length = (o.optDouble("duration", 0.0) * 1000).toLong()
            val at = time(o.text("lastWatchedAt"))
            val film = if (type == "movie") films.find { it.id == id }?.film else null
            if (film != null) { seen += film.id; Store.receive(film.id, now, length, at); continue }
            // One card per show, for the episode watched last.
            if (length <= 0 || others.any { it.title.key == "$type/$id" }) continue
            val title = Store.watching.find { it.title.key == "$type/$id" && it.title.backdrop != null }?.title
                ?: try { Tmdb.find(type, id) } catch (e: IOException) { null }
                ?: Title(id, type, o.text("title"), "", Tmdb.picture(o.text("posterPath"), "w342"), Tmdb.picture(o.text("backdropPath"), "w1280"), o.text("year"), 0.0)
            val left = ((length - now) / 60_000).coerceAtLeast(1)
            val tag = if (o.optInt("seasonNumber") > 0) "S${o.optInt("seasonNumber")} E${o.optInt("episodeNumber")}" else if (left >= 60) "${left / 60}h ${left % 60}m" else "${left}m"
            others += Watching(title, (now.toFloat() / length).coerceIn(0f, 1f), tag, at)
        }
        Store.keepWatching(others)
        for (t in films) {
            val id = t.film!!.id
            if (id in seen || id !in Store.resume || Store.unsent(id) != null) continue
            // Not on the server: new to it the first time, otherwise finished or removed somewhere else.
            if (first) send(t, Store.position(id), Store.length(id)) else Store.drop(id)
        }
    }

    // Talking to the server

    private class Reply(val code: Int, val text: String)

    private class Unauthorized : IOException()

    private suspend fun call(method: String, path: String, body: JSONObject? = null, key: String? = token): Reply = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$SITE/api/$path").header("User-Agent", "RusilStreamTV/${BuildConfig.VERSION_NAME}")
            .method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
        if (key != null) req.header("x-device-token", key)
        http.newCall(req.build()).execute().use { Reply(it.code, it.body?.string().orEmpty()) }
    }

    private fun good(r: Reply): String {
        if (r.code == 401) throw Unauthorized()
        if (r.code !in 200..299) throw IOException("Rusil Stream returned error ${r.code}.")
        return r.text
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) "" else optString(name)

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    private fun time(s: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time ?: 0
    } catch (e: ParseException) { 0 }
}
