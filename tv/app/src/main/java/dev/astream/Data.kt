package dev.astream

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class Title(
    val id: Int,
    val type: String,
    val name: String,
    val overview: String,
    val poster: String?,
    val backdrop: String?,
    val year: String,
    val rating: Double,
    val genre: String = "",
) {
    val key get() = "$type/$id"
    val film get() = if (type == "movie") Films.match(name, year) else null

    fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("name", name)
        .put("overview", overview).put("poster", poster ?: "").put("backdrop", backdrop ?: "")
        .put("year", year).put("rating", rating).put("genre", genre)

    companion object {
        fun from(o: JSONObject) = Title(
            o.getInt("id"), o.getString("type"), o.getString("name"), o.getString("overview"),
            o.getString("poster").ifEmpty { null }, o.getString("backdrop").ifEmpty { null },
            o.getString("year"), o.getDouble("rating"), o.optString("genre"),
        )
    }
}

data class Person(val name: String, val role: String, val photo: String?)

/** Artwork for a card: a clean picture plus the title's own logo, or a poster with the title already printed on it. */
data class CardArt(val picture: String?, val logo: String?, val wide: String?, val wideLogo: String?, val genre: String, val big: String? = null, val bigLogo: String? = null, val short: String = "")

data class Episode(val season: Int, val number: Int, val name: String, val overview: String, val still: String?, val date: String, val minutes: Int)

/** A season and how many episodes it has, known before the episodes themselves are loaded. */
data class Season(val number: Int, val count: Int)

data class Clip(val name: String, val type: String, val key: String, val picture: String?)

data class Details(
    val rated: String?,
    val facts: String,
    val clips: List<Clip>,
    val info: List<Pair<String, String>>,
    val seasons: List<Season>,
    val logo: String?,
    val trailer: String?,
    val meta: String,
    val short: String,
    val cast: List<Person>,
    val related: List<Title>,
)

/** A freely licensed or public domain film. The app can only stream torrents listed here. */
data class Film(
    val id: String,
    val name: String,
    val year: String,
    val video: String,
    val image: String,
    val subtitle: String,
    val overview: String,
) {
    /** The same file on the film's official host, used when the torrent is slow. */
    val direct: String
        get() = if (image.startsWith("https://webtorrent.io")) image.substringBeforeLast('/') + "/" + video.replace(" ", "%20")
        else "https://archive.org/download/$id/$video"
}

object Films {
    private const val W = "https://webtorrent.io/torrents"
    private const val A = "https://archive.org"

    val all = listOf(
        Film("sintel", "Sintel", "2010", "Sintel.mp4", "$W/Sintel/poster.jpg", "$W/Sintel/Sintel.en.srt",
            "A lonely young woman searches the world for the baby dragon she once rescued."),
        Film("big-buck-bunny", "Big Buck Bunny", "2008", "Big Buck Bunny.mp4", "$W/Big%20Buck%20Bunny/poster.jpg", "",
            "A gentle giant rabbit takes creative revenge on three rodents who bully the forest."),
        Film("tears-of-steel", "Tears of Steel", "2012", "Tears of Steel.webm", "$W/Tears%20of%20Steel/poster.jpg",
            "$W/Tears%20of%20Steel/Tears%20of%20Steel.en.srt",
            "In a future Amsterdam, a group of scientists stage a moment from the past to stop a robot uprising."),
        Film("cosmos-laundromat", "Cosmos Laundromat", "2015", "Cosmos Laundromat.mp4", "$W/Cosmos%20Laundromat/poster.jpg",
            "$W/Cosmos%20Laundromat/Cosmos%20Laundromat.en.srt",
            "On a desolate island, a gloomy sheep meets a salesman who offers him the gift of a lifetime."),
        Film("his_girl_friday", "His Girl Friday", "1940", "his_girl_friday.mp4", "$A/services/img/his_girl_friday",
            "$A/download/his_girl_friday/his_girl_friday.asr.srt",
            "A newspaper editor uses every trick he knows to keep his ex-wife and star reporter from remarrying."),
        Film("house_on_haunted_hill_ipod", "House on Haunted Hill", "1959", "house_on_haunted_hill.mp4",
            "$A/services/img/house_on_haunted_hill_ipod",
            "$A/download/house_on_haunted_hill_ipod/house_on_haunted_hill.asr.srt",
            "A millionaire offers five strangers a fortune to survive one night in a haunted mansion."),
        Film("Sita_Sings_the_Blues", "Sita Sings the Blues", "2008", "Sita_Sings_the_Blues_medium.mp4",
            "$A/services/img/Sita_Sings_the_Blues", "",
            "The Ramayana, told alongside a modern break-up and set to 1920s jazz."),
    )

    fun byId(id: String?) = all.find { it.id == id }

    fun match(name: String, year: String) = all.find { it.name.equals(name, true) && it.year == year }

    fun offline(f: Film) = Title(-1 - all.indexOf(f), "movie", f.name, f.overview, f.image, f.image, f.year, 0.0)
}

private val GENRES = mapOf(28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary", 18 to "Drama",
    10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi",
    53 to "Thriller", 10752 to "War", 37 to "Western", 10759 to "Action", 10762 to "Kids", 10764 to "Reality", 10765 to "Sci-Fi", 10767 to "Talk", 10768 to "Politics")

/** A coloured card in Search, and the list it opens. */
class Category(val name: String, val color: Long, private val path: String, private val type: String, private vararg val query: Pair<String, String>) {
    suspend fun titles(): List<Title> = found ?: (Tmdb.list(path, type, *query) + Tmdb.list(path, type, *query, "page" to "2")).distinctBy { it.key }.also { found = it }
    private var found: List<Title>? = null

    companion object {
        private fun film(name: String, color: Long, genre: String) = Category(name, color, "discover/movie", "movie", "with_genres" to genre)
        val all = listOf(
            Category("Movies", 0xFFB48CFF, "movie/popular", "movie"), Category("TV Shows", 0xFFB6E04A, "tv/popular", "tv"),
            film("Kids & Family", 0xFFFF6F91, "10751"), film("Dramas", 0xFF7FC4F5, "18"), film("Comedies", 0xFFFFC447, "35"), film("Action", 0xFFFF7A59, "28"),
            film("Sci-Fi", 0xFF5FE0D0, "878"), film("Thrillers", 0xFF9AA7FF, "53"),
            Category("Anime", 0xFFFF8AD8, "discover/tv", "tv", "with_genres" to "16", "with_original_language" to "ja"),
            film("Non-Fiction", 0xFF9BE08A, "99"), film("Horror", 0xFFE0564F, "27"), film("Romance", 0xFFFF9EB5, "10749"),
        )
    }
}

object Tmdb {
    lateinit var http: OkHttpClient
    private const val IMG = "https://image.tmdb.org/t/p/"
    private val details = HashMap<String, Details>()
    private var free: List<Title>? = null

    fun init(c: Context) {
        val many = Dispatcher().apply { maxRequests = 32; maxRequestsPerHost = 16 }
        http = OkHttpClient.Builder().dispatcher(many).cache(Cache(File(c.cacheDir, "http"), 30L shl 20)).build()
        saved = c.getSharedPreferences("art", Context.MODE_PRIVATE)
    }

    private val art = ConcurrentHashMap<String, CardArt>()
    private val gate = Semaphore(14)
    private lateinit var saved: SharedPreferences

    /** Which pictures a card uses never needs asking twice, so the answers are kept on the device. */
    fun cachedArt(t: Title): CardArt? = art[t.key] ?: saved.getString(t.key, null)?.split('\n')?.takeIf { it.size == 8 }?.let { f ->
        fun at(i: Int) = f[i].ifEmpty { null }
        CardArt(at(0), at(1), at(2), at(3), f[4], at(5), at(6), f[7]).also { art[t.key] = it }
    }

    private fun remember(t: Title, a: CardArt) {
        art[t.key] = a
        val e = saved.edit()
        if (saved.all.size > 1500) e.clear()
        e.putString(t.key, listOf(a.picture, a.logo, a.wide, a.wideLogo, a.genre, a.big, a.bigLogo, a.short).joinToString("\n") { it.orEmpty() }).apply()
    }

    suspend fun art(t: Title): CardArt {
        cachedArt(t)?.let { return it }
        if (t.id < 0 || Store.key.isEmpty()) return CardArt(t.poster, null, t.backdrop, null, "")
        return gate.withPermit {
            val o = get("${t.type}/${t.id}", "append_to_response" to "images", "include_image_language" to "en,null")
            withContext(Dispatchers.Default) {
                val images = o.optJSONObject("images")
                fun pick(kind: String, language: String?) = images?.optJSONArray(kind).objects()
                    .firstOrNull { (if (it.isNull("iso_639_1")) null else it.optString("iso_639_1")) == language && it.optString("file_path").endsWith(if (kind == "logos") ".png" else "g") }
                val logo = (pick("logos", "en") ?: pick("logos", null))?.let { img(it, "file_path", "w300") }
                val clean = pick("posters", null)?.let { img(it, "file_path", "w342") }
                val large = pick("posters", null)?.let { img(it, "file_path", "w780") }
                val printed = pick("posters", "en")?.let { img(it, "file_path", "w342") }
                val titledWide = pick("backdrops", "en")?.let { img(it, "file_path", "w780") }
                val composed = clean != null && logo != null
                CardArt(
                    picture = if (composed) clean else printed ?: t.poster ?: clean,
                    logo = if (composed) logo else null,
                    wide = titledWide ?: t.backdrop?.replace("/w1280/", "/w780/"),
                    wideLogo = if (titledWide == null) logo else null,
                    genre = o.optJSONArray("genres").objects().firstOrNull()?.optString("name")?.substringBefore(" &") ?: "",
                    big = large ?: t.backdrop,
                    bigLogo = logo?.replace("/w300/", "/w500/"),
                    short = kind(t, o),
                )
            }.also { remember(t, it) }
        }
    }

    fun reset() { free = null; details.clear(); art.clear(); episodes.clear(); saved.edit().clear().apply(); Snapshot.clear() }

    private fun kind(t: Title, o: JSONObject) = (listOf(if (t.type == "tv") "TV Show" else "Movie") +
        o.optJSONArray("genres").objects().take(2).map { it.optString("name") }).joinToString(" · ")

    private fun date(s: String): String? = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(s)?.let { SimpleDateFormat("MMM d, yyyy", Locale.US).format(it) }
    } catch (e: ParseException) { null }

    private fun length(minutes: Int) = when {
        minutes >= 60 -> "${minutes / 60} hr ${minutes % 60} min"
        minutes > 0 -> "$minutes min"
        else -> null
    }

    private val episodes = ConcurrentHashMap<String, List<Episode>>()

    suspend fun season(t: Title, n: Int): List<Episode> = episodes["${t.key}/$n"] ?: get("tv/${t.id}/season/$n").let { o ->
        o.optJSONArray("episodes").objects().map {
            Episode(n, it.optInt("episode_number"), it.optString("name"), it.optString("overview"), img(it, "still_path", "w500"),
                date(it.optString("air_date")) ?: "", it.optInt("runtime"))
        }.also { list -> episodes["${t.key}/$n"] = list }
    }

    private fun img(o: JSONObject, field: String, size: String) =
        o.optString(field).takeIf { it.startsWith("/") }?.let { "$IMG$size$it" }

    private suspend fun get(path: String, vararg q: Pair<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val key = Store.key
        val url = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder()
        q.forEach { url.addQueryParameter(it.first, it.second) }
        val req = Request.Builder()
        // TMDB issues a short v3 key and a long v4 token. Both work here.
        if (key.length > 40) req.header("Authorization", "Bearer $key") else url.addQueryParameter("api_key", key)
        http.newCall(req.url(url.build()).build()).execute().use {
            if (it.code == 401) throw IOException("TMDB did not accept that key. Check it in Settings.")
            if (!it.isSuccessful) throw IOException("TMDB returned error ${it.code}.")
            JSONObject(it.body!!.string())
        }
    }

    private fun titles(a: JSONArray?, type: String?): List<Title> = a.objects().mapNotNull { o ->
        val t = o.optString("media_type").ifEmpty { type ?: "" }
        if (t != "movie" && t != "tv") return@mapNotNull null
        Title(
            o.getInt("id"), t, o.optString("title").ifEmpty { o.optString("name") }, o.optString("overview"),
            img(o, "poster_path", "w342"), img(o, "backdrop_path", "w1280"),
            o.optString("release_date").ifEmpty { o.optString("first_air_date") }.take(4), o.optDouble("vote_average", 0.0),
            o.optJSONArray("genre_ids")?.optInt(0)?.let { GENRES[it] } ?: "",
        )
    }.distinctBy { it.key }

    /** The website sends either TMDB's own path or a full address, sometimes wrapped in a resizing service's. */
    fun picture(path: String, size: String) = FILE.find(path)?.let { "$IMG$size/${it.groupValues[1]}" }
    private val FILE = Regex("(?:/|%2F)(\\w+\\.(?:jpg|png|webp))")

    fun genre(id: Int) = GENRES[id]

    /** One title by its number, for things saved on other devices. */
    suspend fun find(type: String, id: Int): Title? {
        if (Store.key.isEmpty()) return null
        val o = get("$type/$id")
        o.put("genre_ids", JSONArray(o.optJSONArray("genres").objects().map { it.optInt("id") }))
        return titles(JSONArray(listOf(o)), type).firstOrNull()
    }

    suspend fun list(path: String, type: String? = null, vararg q: Pair<String, String>) =
        titles(get(path, *q).optJSONArray("results"), type).filter { it.backdrop != null }

    suspend fun search(text: String): List<Title> {
        val free = freeFilms().filter { it.name.contains(text, true) }
        if (Store.key.isEmpty()) return free
        val found = titles(get("search/multi", "query" to text, "include_adult" to "false").optJSONArray("results"), null)
        return (free + found.filter { it.poster != null }).distinctBy { it.key }
    }

    suspend fun freeFilms(): List<Title> {
        if (Store.key.isEmpty()) return Films.all.map(Films::offline)
        free?.let { return it }
        return coroutineScope {
            Films.all.map { f ->
                async {
                    try {
                        titles(get("search/movie", "query" to f.name, "year" to f.year).optJSONArray("results"), "movie")
                            .find { it.film == f && it.backdrop != null }
                    } catch (e: IOException) { null } ?: Films.offline(f)
                }
            }.awaitAll()
        }.also { found -> if (found.any { it.id > 0 }) free = found }
    }

    suspend fun details(t: Title): Details? {
        if (t.id < 0 || Store.key.isEmpty()) return null
        details[t.key]?.let { return it }
        val o = get("${t.type}/${t.id}", "append_to_response" to "images,videos,credits,recommendations,release_dates,content_ratings",
            "include_image_language" to "en,null")
        val logos = o.optJSONObject("images")?.optJSONArray("logos").objects()
            .filter { it.optString("file_path").endsWith(".png") }.sortedByDescending { it.optString("iso_639_1") == "en" }
        val videos = o.optJSONObject("videos")?.optJSONArray("results").objects().filter { it.optString("site") == "YouTube" }
        val minutes = o.optInt("runtime")
        val seasons = o.optInt("number_of_seasons")
        val meta = listOfNotNull(
            if (t.type == "tv") "TV Show" else "Movie",
            o.optJSONArray("genres").objects().take(2).joinToString(", ") { it.optString("name") }.ifEmpty { null },
            t.year.ifEmpty { null },
            when {
                minutes > 0 -> length(minutes)
                seasons == 1 -> "1 season"
                seasons > 1 -> "$seasons seasons"
                else -> null
            },
        ).joinToString(" · ")
        val rated = if (t.type == "tv") o.optJSONObject("content_ratings")?.optJSONArray("results").objects().find { it.optString("iso_3166_1") == "US" }?.optString("rating")
            else o.optJSONObject("release_dates")?.optJSONArray("results").objects().find { it.optString("iso_3166_1") == "US" }
                ?.optJSONArray("release_dates").objects().map { it.optString("certification") }.find { it.isNotEmpty() }
        val released = date(o.optString("release_date").ifEmpty { o.optString("first_air_date") })
        val span = if (t.type == "tv") (if (seasons == 1) "1 season" else "$seasons seasons").takeIf { seasons > 0 } else length(minutes)
        val stills = o.optJSONObject("images")?.optJSONArray("backdrops").objects().mapNotNull { img(it, "file_path", "w500") }
        return Details(
            rated = rated?.ifEmpty { null },
            facts = listOfNotNull(released, span).joinToString(" · "),
            clips = videos.filter { it.optString("type") in setOf("Trailer", "Teaser", "Clip", "Featurette", "Behind the Scenes") }
                .sortedBy { it.optString("type") != "Trailer" }.take(10).mapIndexed { i, v ->
                    Clip(v.optString("name"), v.optString("type"), v.optString("key"), stills.getOrNull((i + 1) % maxOf(1, stills.size)) ?: t.backdrop) },
            seasons = o.optJSONArray("seasons").objects().map { Season(it.optInt("season_number"), it.optInt("episode_count")) }.filter { it.number > 0 && it.count > 0 },
            info = listOfNotNull(
                released?.let { "Released" to it }, span?.let { (if (t.type == "tv") "Length" else "Run Time") to it },
                rated?.ifEmpty { null }?.let { "Rated" to it },
                o.optJSONArray("genres").objects().joinToString(", ") { it.optString("name") }.ifEmpty { null }?.let { "Genre" to it },
                o.optJSONArray("production_companies").objects().take(2).joinToString(", ") { it.optString("name") }.ifEmpty { null }?.let { "Studio" to it },
                if (t.rating > 0) "TMDB Score" to "%.1f out of 10".format(t.rating) else null,
            ),
            logo = logos.firstOrNull()?.let { img(it, "file_path", "w500") },
            trailer = (videos.find { it.optString("type") == "Trailer" } ?: videos.firstOrNull())?.optString("key"),
            meta = meta,
            short = kind(t, o),
            cast = o.optJSONObject("credits")?.optJSONArray("cast").objects().take(16)
                .map { Person(it.optString("name"), it.optString("character"), img(it, "profile_path", "w185")) },
            related = titles(o.optJSONObject("recommendations")?.optJSONArray("results"), t.type).filter { it.backdrop != null },
        ).also { details[t.key] = it }
    }
}

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Everything personal lives in this one on-device file. Nothing here is ever sent anywhere, except the key to TMDB. */
/** Something started on another device. It shows progress here, though only the free films can play. */
class Watching(val title: Title, val fraction: Float, val tag: String, val at: Long)

object Store {
    private lateinit var p: SharedPreferences
    var key by mutableStateOf("")
        private set
    var watchlist by mutableStateOf<List<Title>>(emptyList())
        private set
    var resume by mutableStateOf<Map<String, Float>>(emptyMap())
        private set
    var watching by mutableStateOf<List<Watching>>(emptyList())
        private set

    fun init(c: Context) {
        p = c.getSharedPreferences("astream", Context.MODE_PRIVATE)
        key = p.getString("key", null) ?: BuildConfig.TMDB_API_KEY
        watchlist = JSONArray(p.getString("watchlist", "[]")).objects().map(Title::from)
        watching = JSONArray(p.getString("watching", "[]")).objects().map { Watching(Title.from(it), it.getDouble("fraction").toFloat(), it.getString("tag"), it.getLong("at")) }
        loadResume()
    }

    fun saveKey(k: String) {
        key = k.trim()
        p.edit().putString("key", key).apply()
        Tmdb.reset()
    }

    fun toggle(t: Title) {
        val adding = watchlist.none { it.key == t.key }
        keepWatchlist(if (adding) listOf(t) + watchlist else watchlist.filter { it.key != t.key })
        Account.changed(t, adding)
    }

    fun keepWatchlist(l: List<Title>) {
        watchlist = l
        p.edit().putString("watchlist", JSONArray(watchlist.map { it.json() }).toString()).apply()
    }

    /** Time left, written the way it appears on a card: "1h 29m". */
    fun left(id: String): String {
        val m = ((p.getLong("dur:$id", 0) - p.getLong("pos:$id", 0)) / 60_000).coerceAtLeast(1)
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }

    fun position(id: String) = p.getLong("pos:$id", 0)

    fun savePosition(id: String, pos: Long, duration: Long) {
        if (duration <= 0) return
        write(id, pos, duration, System.currentTimeMillis())
        if (Account.signedIn) { p.edit().putString("push:$id", "$pos|$duration").apply(); Account.syncSoon() }
    }

    private fun write(id: String, pos: Long, duration: Long, at: Long) {
        val e = p.edit().putLong("at:$id", at)
        if (pos < 10_000 || pos > duration * 95 / 100) e.remove("pos:$id").remove("dur:$id")
        else e.putLong("pos:$id", pos).putLong("dur:$id", duration)
        e.apply()
        loadResume()
    }

    /** When a film was last watched, on any device. */
    fun at(id: String) = p.getLong("at:$id", 0)

    fun length(id: String) = p.getLong("dur:$id", 0)

    /** A position the server does not have yet. */
    fun unsent(id: String): Pair<Long, Long>? = p.getString("push:$id", null)?.split('|')?.let { it[0].toLong() to it[1].toLong() }

    fun sent(id: String, pos: Long) { if (unsent(id)?.first == pos) p.edit().remove("push:$id").apply() }

    /** Takes over a position from the server, unless this device has a newer one on its way. */
    fun receive(id: String, pos: Long, duration: Long, at: Long) {
        if (duration > 0 && unsent(id) == null && pos / 1000 != position(id) / 1000) write(id, pos, duration, at)
    }

    fun drop(id: String) {
        p.edit().remove("pos:$id").remove("dur:$id").remove("at:$id").apply()
        loadResume()
    }

    fun keepWatching(l: List<Watching>) {
        watching = l
        p.edit().putString("watching", JSONArray(l.map { it.title.json().put("fraction", it.fraction.toDouble()).put("tag", it.tag).put("at", it.at) }).toString()).apply()
    }

    fun clearHistory() {
        val e = p.edit()
        p.all.keys.filter { k -> listOf("pos:", "dur:", "at:", "push:").any(k::startsWith) }.forEach { e.remove(it) }
        e.remove("watchlist").remove("watching").apply()
        watchlist = emptyList()
        watching = emptyList()
        resume = emptyMap()
    }

    private fun loadResume() {
        resume = Films.all.mapNotNull { f ->
            val d = p.getLong("dur:${f.id}", 0)
            if (d > 0) f.id to p.getLong("pos:${f.id}", 0).toFloat() / d else null
        }.toMap()
    }
}
