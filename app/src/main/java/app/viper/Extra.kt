package app.viper

import android.app.Application
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.*

class App : Application() {
    override fun onCreate() { super.onCreate(); Store.init(getSharedPreferences("store", 0)) }
}

object Ctl {
    var player: MediaController? = null
    var tick by mutableIntStateOf(0)
    var openList: String? = null
    var menu by mutableStateOf<Track?>(null)
    var settings by mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())
    fun sleep(minutes: Int) {
        handler.removeCallbacksAndMessages(null)
        if (minutes > 0) handler.postDelayed({ player?.pause() }, minutes * 60000L)
    }
}

fun MediaItem.track() = Track(mediaId.toLong(), "${mediaMetadata.title}", "${mediaMetadata.artist}",
    mediaMetadata.artworkUri?.toString().orEmpty(), requestMetadata.mediaUri?.host == "hls", mediaMetadata.extras?.getLong("duration") ?: 0L)

private fun toJson(l: List<Track>) = JSONArray(l.map {
    JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist).put("art", it.art).put("hls", it.hls).put("duration", it.duration)
})
private fun fromJson(a: JSONArray) = a.objects().map {
    Track(it.getLong("id"), it.str("title"), it.str("artist"), it.str("art"), it.optBoolean("hls", true), it.optLong("duration"))
}

object Store {
    private lateinit var prefs: SharedPreferences
    private val system = ProxySelector.getDefault()
    var likes by mutableStateOf(listOf<Track>())
    var history by mutableStateOf(listOf<Track>())
    var lists by mutableStateOf(mapOf<String, List<Track>>())
    var autoplay by mutableStateOf(true)
    var saver by mutableStateOf(false)
    var proxy = ""
    var session = ""
    var boost by mutableStateOf(false)
    var eq by mutableStateOf(listOf(0f, 0f, 0f))
    var pubs by mutableStateOf(mapOf<String, String>())
    var follows by mutableStateOf(listOf<Entry>())

    fun init(p: SharedPreferences) {
        prefs = p
        fun read(k: String) = fromJson(JSONArray(p.getString(k, "[]")))
        likes = read("likes"); history = read("history")
        val all = JSONObject(p.getString("lists", "{}")!!)
        lists = all.keys().asSequence().associateWith { fromJson(all.getJSONArray(it)) }
        autoplay = p.getBoolean("autoplay", true); saver = p.getBoolean("saver", false)
        session = p.getString("session", "")!!; boost = p.getBoolean("boost", false)
        eq = p.getString("eq", "0,0,0")!!.split(",").map { it.toFloat() }
        val published = JSONObject(p.getString("pubs", "{}")!!)
        pubs = published.keys().asSequence().associateWith { published.getString(it) }
        follows = JSONArray(p.getString("follows", "[]")).objects().map { Entry(it.getLong("id"), it.str("title"), it.str("art")) }
        setProxy(p.getString("proxy", "")!!)
    }
    fun save() {
        val all = JSONObject()
        lists.forEach { (name, l) -> all.put(name, toJson(l)) }
        prefs.edit().putString("likes", "${toJson(likes)}").putString("history", "${toJson(history)}")
            .putString("lists", "$all").putString("session", session).putBoolean("boost", boost).putString("eq", eq.joinToString(","))
            .putString("pubs", "${JSONObject(pubs)}")
            .putString("follows", "${JSONArray(follows.map { JSONObject().put("id", it.id).put("title", it.title).put("art", it.art) })}").putBoolean("autoplay", autoplay).putBoolean("saver", saver).putString("proxy", proxy).apply()
    }
    fun like(t: Track) { likes = if (likes.any { it.id == t.id }) likes.filter { it.id != t.id } else listOf(t) + likes; save() }
    fun played(t: Track) { history = (listOf(t) + history.filter { it.id != t.id }).take(100); save() }
    fun add(name: String, t: Track) { lists = lists + (name to (lists[name].orEmpty().filter { it.id != t.id } + t)); save() }
    fun put(name: String, l: List<Track>) { lists = lists + (name to l); save() }
    fun remove(name: String, t: Track) { put(name, lists[name].orEmpty().filter { it.id != t.id }) }
    fun rename(old: String, new: String) {
        if (new in lists) return
        lists = lists.entries.associate { (if (it.key == old) new else it.key) to it.value }
        pubs = pubs.entries.associate { (if (it.key == old) new else it.key) to it.value }
        save()
    }
    fun follow(e: Entry) { follows = if (follows.any { it.id == e.id }) follows.filter { it.id != e.id } else follows + e; save() }
    fun drop(name: String) { lists = lists - name; save() }

    /** host:port or socks5://host:port; empty means the system setting. */
    fun setProxy(value: String) {
        proxy = value.trim()
        val m = Regex("(socks5h?://|https?://)?([^:/@ ]+):(\\d{1,5})/?").matchEntire(proxy)
        val port = m?.groupValues?.get(3)?.toInt()
        ProxySelector.setDefault(if (m == null || port == null || port > 65535) system else object : ProxySelector() {
            val type = if (m.groupValues[1].startsWith("socks")) Proxy.Type.SOCKS else Proxy.Type.HTTP
            override fun select(uri: URI?) = listOf(Proxy(type, InetSocketAddress.createUnresolved(m.groupValues[2], port)))
            override fun connectFailed(uri: URI?, address: SocketAddress?, e: IOException?) {}
        })
    }
}

@Composable
fun TrackMenu() {
    val t = Ctl.menu ?: return
    val scope = rememberCoroutineScope()
    var name by remember(t) { mutableStateOf("") }
    fun done() { Ctl.menu = null }
    AlertDialog(onDismissRequest = ::done, confirmButton = { TextButton(::done) { Text("Закрыть") } }, title = { Text(t.title, maxLines = 2) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton({ Store.like(t); done() }) { Text(if (Store.likes.any { it.id == t.id }) "Убрать из любимых" else "♥ В любимые") }
            TextButton({ Ctl.player?.run { addMediaItem(if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1, t.item()); prepare() }; done() }) { Text("Играть следующим") }
            TextButton({
                scope.launch {
                    val more = withContext(Dispatchers.IO) { runCatching { Sc.radio(t.id) }.getOrDefault(emptyList()) }
                    Ctl.player?.run { setMediaItems((listOf(t) + more).map { it.item() }); prepare(); play() }
                    done()
                }
            }) { Text("Радио по треку") }
            Ctl.openList?.let { n ->
                if (Store.lists[n].orEmpty().any { it.id == t.id }) TextButton({ Store.remove(n, t); done() }) { Text("Убрать из «$n»") }
            }
            Text("Добавить в плейлист")
            Store.lists.keys.forEach { k -> TextButton({ Store.add(k, t); done() }) { Text(k) } }
            OutlinedTextField(name, { name = it }, label = { Text("Новый плейлист") }, singleLine = true)
            TextButton({ Store.add(name.trim(), t); done() }, enabled = name.isNotBlank()) { Text("+ Создать и добавить") }
        }
    })
}

@Composable
fun Library(play: (List<Track>, Int) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var opened by remember { mutableStateOf<String?>(null) }
    var artist by remember { mutableStateOf<Entry?>(null) }
    var songs by remember { mutableStateOf(listOf<Track>()) }
    var dialog by remember { mutableIntStateOf(0) } // 1 create, 2 rename
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    BackHandler(opened != null || artist != null) { opened = null; artist = null }
    LaunchedEffect(opened, tab) { Ctl.openList = if (tab == 2) opened else null; status = "" }
    DisposableEffect(Unit) { onDispose { Ctl.openList = null } }
    LaunchedEffect(artist) {
        songs = emptyList()
        artist?.let { a -> songs = withContext(Dispatchers.IO) { runCatching { Sc.artist(a.id) }.getOrDefault(emptyList()) } }
    }
    fun cloud(done: String, work: () -> Unit) {
        status = "Подождите…"
        scope.launch { status = withContext(Dispatchers.IO) { runCatching { work(); done }.getOrElse { it.message ?: "Ошибка" } } }
    }
    if (dialog > 0) NameDialog(if (dialog == 1) "Новый плейлист" else "Переименовать", if (dialog == 2) opened.orEmpty() else "") { name ->
        if (name != null) {
            val old = opened
            if (dialog == 1) { if (name !in Store.lists) Store.put(name, emptyList()) }
            else if (old != null && name !in Store.lists) { Store.rename(old, name); opened = name }
        }
        dialog = 0
    }
    Column {
        Title("Медиатека")
        ScrollableTabRow(tab, containerColor = Color.Transparent, edgePadding = 0.dp) {
            listOf("Любимые", "История", "Плейлисты", "Подписки", "Сообщество").forEachIndexed { n, s ->
                Tab(tab == n, { tab = n; opened = null; artist = null }, text = { Text(s) })
            }
        }
        val name = opened
        val who = artist
        when {
            tab == 0 -> Tracks(Store.likes, play)
            tab == 1 -> Tracks(Store.history, play)
            tab == 4 -> Community(play)
            tab == 3 && who != null -> { Line(who.title, "‹ Назад", who.art) { artist = null }; Tracks(songs, play) }
            tab == 3 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                if (Store.follows.isEmpty()) Text("Подпишитесь на артиста через поиск")
                Store.follows.forEach { a -> Line(a.title, "", a.art) { artist = a } }
            }
            name != null -> {
                val list = Store.lists[name].orEmpty()
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ opened = null }) { Text("‹ $name") }
                    TextButton({ dialog = 2 }) { Text("Переименовать") }
                    TextButton({
                        val id = Store.pubs[name] ?: java.util.UUID.randomUUID().toString()
                        cloud("Опубликовано") { Cloud.publish(id, name, toJson(list)); Store.pubs = Store.pubs + (name to id); Store.save() }
                    }) { Text(if (name in Store.pubs) "Обновить в облаке" else "Опубликовать") }
                    Store.pubs[name]?.let { id ->
                        TextButton({ cloud("Снято с публикации") { Cloud.unpublish(id); Store.pubs = Store.pubs - name; Store.save() } }) { Text("Снять") }
                    }
                    TextButton({
                        if (name in Store.pubs) status = "Сначала снимите плейлист с публикации"
                        else { Store.drop(name); opened = null }
                    }) { Text("Удалить") }
                }
                if (status.isNotEmpty()) Text(status)
                Tracks(list, play)
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                Button({ dialog = 1 }, Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text("+ Создать плейлист") }
                Store.lists.forEach { (k, l) -> Line(k, "Треков: ${l.size}", l.firstOrNull()?.art) { opened = k } }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label); Switch(value, change) }

@Composable
fun SettingsScreen(skin: Int, pick: (Int) -> Unit, back: Brush, content: Color) {
    val scope = rememberCoroutineScope()
    var proxy by remember { mutableStateOf(Store.proxy) }
    var status by remember { mutableStateOf("") }
    BackHandler { Ctl.settings = false }
    Surface(color = Color.Transparent, contentColor = content) {
        Column(Modifier.fillMaxSize().background(back).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(10.dp)) {
            TextButton({ Ctl.settings = false }) { Text("‹ Назад") }
            Title("Настройки")
            Themes(skin, pick)
            EqPanel()
            Toggle("Автоплей похожих треков", Store.autoplay) { Store.autoplay = it; Store.save() }
            Toggle("Экономия трафика", Store.saver) { Store.saver = it; Store.save() }
            Text("Таймер сна")
            Row { listOf(0, 15, 30, 60).forEach { m -> TextButton({ Ctl.sleep(m); status = if (m == 0) "Таймер выключен" else "Пауза через $m мин" }) { Text(if (m == 0) "Выкл" else "$m мин") } } }
            OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(), label = { Text("Прокси: host:port или socks5://host:port") }, singleLine = true)
            Button({
                Store.setProxy(proxy); Store.save(); status = "Проверяю…"
                scope.launch {
                    status = withContext(Dispatchers.IO) {
                        val start = System.currentTimeMillis()
                        runCatching { http("https://soundcloud.com/robots.txt"); "SoundCloud доступен, ${System.currentTimeMillis() - start} мс" }
                            .getOrElse { "Нет связи с SoundCloud: ${it.message}" }
                    }
                }
            }) { Text("Сохранить и проверить соединение") }
            Text(status)
            TextButton({ Store.history = emptyList(); Store.save(); status = "История очищена" }) { Text("Очистить историю") }
        }
    }
}

@Composable
fun PlayerActions(p: MediaController, tick: Int) {
    Ctl.tick
    val item = p.currentMediaItem ?: return
    var queue by remember { mutableStateOf(false) }
    val dim = LocalContentColor.current.copy(.45f)
    val on = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        Heart(item.track())
        TextButton({ p.shuffleModeEnabled = !p.shuffleModeEnabled }) { Text("Микс", color = if (p.shuffleModeEnabled) on else dim) }
        TextButton({ p.repeatMode = if (p.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE }) {
            Text("Повтор", color = if (p.repeatMode == Player.REPEAT_MODE_ONE) on else dim) }
        TextButton({ queue = true }) { Text("Очередь") }
        TextButton({ Ctl.menu = item.track() }) { Text("⋮") }
    }
    TrackExtras(item.track())
    if (queue) AlertDialog(onDismissRequest = { queue = false }, confirmButton = { TextButton({ queue = false }) { Text("Закрыть") } },
        title = { Text("Далее") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (p.currentMediaItemIndex + 1 until p.mediaItemCount).take(30).forEach { n ->
                    val t = p.getMediaItemAt(n).track()
                    Line(t.title, t.artist, t.art) { p.seekTo(n, 0); p.play(); queue = false }
                }
            }
        })
}

@Composable
fun Themes(skin: Int, pick: (Int) -> Unit) = SKINS.indices.chunked(4).forEach { row ->
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { n ->
            val s = SKINS[n]
            Column(Modifier.weight(1f).clickable { pick(n) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(48.dp).background(Brush.linearGradient(listOf(Color(s.accent), Color(s.top))), Round)
                    .border(if (skin == n) 3.dp else 1.dp, if (skin == n) Color(s.accent) else Color.Gray, Round))
                Text(s.name, maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
