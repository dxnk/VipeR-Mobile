package app.viper

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class HttpError(val code: Int, message: String) : java.io.IOException(message)
fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

fun http(url: String, body: String? = null, headers: Map<String, String> = emptyMap(), method: String? = null): String {
    val c = URL(url).openConnection() as HttpURLConnection
    method?.let { c.requestMethod = it }
    c.connectTimeout = 15000
    c.readTimeout = 15000
    c.setRequestProperty("User-Agent", "Mozilla/5.0")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    if (body != null) {
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
    }
    val ok = c.responseCode < 400
    val text = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
    if (!ok) {
        val j = runCatching { JSONObject(text) }.getOrNull()
        throw HttpError(c.responseCode, j?.str("msg")?.ifEmpty { j.str("error_description").ifEmpty { j.str("message") } }?.ifEmpty { null } ?: "HTTP ${c.responseCode}")
    }
    return text
}

data class Track(val id: Long, val title: String, val artist: String, val art: String, val hls: Boolean, val duration: Long = 0) {
    fun item(wave: Boolean = false): MediaItem {
        val uri = Uri.parse("viper://${if (hls) "hls" else "file"}/$id")
        val meta = MediaMetadata.Builder().setTitle(title).setArtist(artist)
            .setArtworkUri(if (art.isEmpty()) null else Uri.parse(art))
            .setExtras(Bundle().apply { putBoolean("wave", wave); putLong("duration", duration) }).build()
        return MediaItem.Builder().setMediaId("$id").setUri(uri).setMediaMetadata(meta)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build()).build()
    }
}

/** A search result that is not a track: an artist or a playlist. */
data class Entry(val id: Long, val title: String, val art: String)

object Sc {
    @Volatile private var clientId = ""

    private fun findId(): String {
        val scripts = Regex("src=\"(https://a-v2\\.sndcdn\\.com/assets/[^\"]+\\.js)\"")
            .findAll(http("https://soundcloud.com/")).map { it.groupValues[1] }.toList()
        for (js in scripts.reversed()) {
            val m = Regex("client_id\\s*[:=]\\s*\"([A-Za-z0-9]{32})\"").find(http(js))
            if (m != null) return m.groupValues[1]
        }
        error("client_id не найден")
    }

    @Synchronized private fun id(stale: String = ""): String {
        if (clientId.isEmpty() || clientId == stale) clientId = findId()
        return clientId
    }

    private fun get(url: String): String {
        val full = if (url.startsWith("http")) url else "https://api-v2.soundcloud.com/$url"
        fun call(cid: String) = http(full + (if ('?' in full) "&" else "?") + "client_id=" + cid)
        val cid = id()
        return try { call(cid) } catch (e: HttpError) { if (e.code != 401 && e.code != 403) throw e; call(id(cid)) }
    }

    private fun options(t: JSONObject) = t.optJSONObject("media")?.optJSONArray("transcodings")?.objects().orEmpty()
        .filter { !it.optBoolean("snipped") && it.getJSONObject("format").str("protocol") in listOf("progressive", "hls") }

    private fun rank(x: JSONObject): Int {
        val preset = x.str("preset")
        val hls = x.getJSONObject("format").str("protocol") == "hls"
        return when {
            preset.startsWith("abr") -> 3
            Store.saver && "96" in preset -> -1
            hls && "aac" in preset -> 0
            hls -> 1
            else -> 2
        }
    }
    private fun best(t: JSONObject) = options(t).minByOrNull(::rank)
    fun radio(id: Long) = tracks(collection("tracks/$id/related?limit=30"))

    private fun art(u: String) = u.replace("-large.", "-t500x500.")

    private fun tracks(a: JSONArray) = a.objects().mapNotNull { t ->
        val x = best(t) ?: return@mapNotNull null
        if (t.str("policy") == "SNIP" || t.optLong("duration") <= 45000) return@mapNotNull null
        val user = t.getJSONObject("user")
        Track(t.getLong("id"), t.str("title"), user.str("username"),
            art(t.str("artwork_url").ifEmpty { user.str("avatar_url") }),
            x.getJSONObject("format").str("protocol") == "hls", t.optLong("duration"))
    }

    private fun collection(path: String) = JSONObject(get(path)).getJSONArray("collection")

    fun search(q: String) = tracks(collection("search/tracks?limit=40&q=${enc(q)}"))
    fun entries(q: String, users: Boolean) =
        collection("search/${if (users) "users" else "playlists"}?limit=30&q=${enc(q)}").objects().map {
            Entry(it.getLong("id"), it.str(if (users) "username" else "title"),
                art(it.str(if (users) "avatar_url" else "artwork_url")))
        }
    fun artist(id: Long) = tracks(collection("users/$id/tracks?limit=100"))
    fun byIds(ids: List<Long>) = ids.chunked(50).flatMap { tracks(JSONArray(get("tracks?ids=${it.joinToString(",")}"))) }
    fun playlist(id: Long): List<Track> {
        val ids = JSONObject(get("playlists/$id")).getJSONArray("tracks").objects().take(50).map { it.getLong("id") }
        return byIds(ids)
    }

    private val junk = Regex("type[\\s_-]*beat|free[\\s_-]*beat|instrumental", RegexOption.IGNORE_CASE)
    val vibes = mapOf(
        "underground" to listOf("kai angel", "9mice", "madk1d", "темный принц", "dabbackwood", "FORTUNA 812"),
        "hyperpop" to listOf("hyperpop", "glitchcore", "digicore"), "phonk" to listOf("phonk", "drift phonk"),
        "plugg" to listOf("plugg", "rage", "pluggnb"), "chill" to listOf("cloud rap", "chill ambient"),
        "trending" to listOf("new underground rap", "new hyperpop"))

    // several seeds in parallel plus similar tracks, like the desktop wave; one failed request does not break it
    suspend fun wave(skip: Set<String> = emptySet(), vibe: String = "underground", page: Int = 0): List<Track> = coroutineScope {
        var failure: Throwable? = null
        suspend fun load(paths: List<String>) = paths.map { path ->
            async(Dispatchers.IO) { runCatching { tracks(collection(path)) }.onFailure { failure = it }.getOrDefault(emptyList()) }
        }.awaitAll().flatten().filter { "${it.id}" !in skip && !junk.containsMatchIn(it.title) }.distinctBy { it.id }
        var found = load(vibes.getValue(vibe).shuffled().take(4).map { "search/tracks?limit=50&offset=${page % 4 * 50}&q=${enc(it)}" })
        if (found.size < 20) {
            val from = (found.map { "${it.id}" } + skip).shuffled().take(4)
            found = (found + load(from.map { "tracks/$it/related?limit=50" })).distinctBy { it.id }
        }
        if (found.isEmpty()) failure?.let { throw it }
        found.shuffled().take(30)
    }

    fun stream(id: Long): String {
        val t = JSONObject(get("tracks/$id"))
        val protocol = best(t)?.getJSONObject("format")?.str("protocol")
        var reason = "Трек недоступен"
        for (x in options(t).filter { it.getJSONObject("format").str("protocol") == protocol }.sortedBy(::rank)) {
            try {
                return JSONObject(get(x.str("url") + "?track_authorization=" + t.str("track_authorization"))).getString("url")
            } catch (e: Exception) { reason = e.message ?: reason }
        }
        throw java.io.IOException(reason)
    }

    fun comments(id: Long) = collection("tracks/$id/comments?threaded=0&limit=100").objects().map {
        val at = it.optLong("timestamp") / 1000
        "%d:%02d  %s\n%s".format(at / 60, at % 60, it.getJSONObject("user").str("username"), it.str("body"))
    }
    fun lyrics(title: String, artist: String): String {
        val found = JSONArray(http("https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"))
        return found.objects().firstNotNullOfOrNull { it.str("syncedLyrics").ifEmpty { it.str("plainLyrics") }.ifEmpty { null } } ?: "Текст не найден"
    }
}

data class Playlist(val title: String, val owner: String, val cover: String, val tracks: JSONArray) {
    fun list() = Sc.byIds(tracks.objects().map {
        // desktop playlists store no protocol, so fetch the tracks again from SoundCloud
        it.getLong("id")
    })
}

object Cloud {
    private const val URL_BASE = "https://ldlxpuwmwnpjlkgyfgnq.supabase.co"
    private const val KEY = "sb_publishable_n_m4DMTj3rKnKOc2qKtLaA_rbNnYAWN"
    private fun call(path: String, body: JSONObject? = null, token: String = KEY, method: String? = null, prefer: String = "") =
        http(URL_BASE + path, body?.toString(), mapOf("apikey" to KEY, "Authorization" to "Bearer $token", "Prefer" to prefer), method)

    private fun keep(s: JSONObject): JSONObject {
        if (s.str("access_token").isNotEmpty()) {
            s.put("until", System.currentTimeMillis() + (s.optLong("expires_in", 3600) - 60) * 1000)
            Store.session = s.toString()
            Store.save()
        }
        return s
    }
    @Synchronized private fun session(): JSONObject {
        val s = runCatching { JSONObject(Store.session) }.getOrNull() ?: error("Выйдите из аккаунта и войдите заново")
        return if (System.currentTimeMillis() < s.optLong("until")) s
        else keep(JSONObject(call("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", s.str("refresh_token")))))
    }
    private fun JSONObject.uid() = getJSONObject("user").getString("id")

    fun publish(localId: String, title: String, tracks: JSONArray) {
        val s = session()
        val body = JSONObject().put("owner_id", s.uid()).put("local_id", localId).put("title", title).put("tracks_json", tracks)
        call("/rest/v1/published_playlists?on_conflict=owner_id,local_id", body, s.str("access_token"), "POST", "resolution=merge-duplicates")
    }
    fun unpublish(localId: String) {
        val s = session()
        call("/rest/v1/published_playlists?owner_id=eq.${s.uid()}&local_id=eq.$localId", token = s.str("access_token"), method = "DELETE")
    }
    fun bio(text: String) {
        val s = session()
        call("/rest/v1/profiles?id=eq.${s.uid()}", JSONObject().put("bio", text), s.str("access_token"), "PATCH")
    }

    /** Returns the user id, or null when the email still has to be confirmed. */
    fun auth(email: String, password: String, name: String?, captcha: String, device: String): String? {
        val body = JSONObject().put("email", email).put("password", password)
            .put("gotrue_meta_security", JSONObject().put("captcha_token", captcha))
        if (name != null) body.put("data", JSONObject().put("username", name).put("device_id", device))
        val s = keep(JSONObject(call(if (name != null) "/auth/v1/signup" else "/auth/v1/token?grant_type=password", body)))
        return if (s.str("access_token").isEmpty()) null else s.getJSONObject("user").getString("id")
    }
    fun verify(email: String, code: String): String =
        keep(JSONObject(call("/auth/v1/verify", JSONObject().put("type", "email").put("email", email).put("token", code))))
            .getJSONObject("user").getString("id")
    fun profile(id: String) = JSONArray(call("/rest/v1/profiles?id=eq.$id")).optJSONObject(0)
    fun playlists() = JSONArray(call("/rest/v1/published_playlists?order=created_at.desc&limit=50")).objects().map {
        Playlist(it.str("title"), it.str("owner_name"), it.str("cover_url"), it.getJSONArray("tracks_json"))
    }
}
