package app.viper

import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.*

const val SITE_KEY = "ВСТАВЬ_СЮДА_СВОЙ_ПОЛНЫЙ_SITE_KEY"

class Skin(val name: String, val top: Long, val bottom: Long, val accent: Long = 0xFF8B5CF6, val light: Boolean = false)
val SKINS = listOf(
    Skin("VipeR Violet", 0xFF2A1457, 0xFF0C0A14), Skin("OLED", 0xFF000000, 0xFF000000),
    Skin("Светлая", 0xFFFFFFFF, 0xFFECECF1, light = true), Skin("Обложка", 0xFF35255C, 0xFF0C0A14),
    Skin("Закат", 0xFF7C2D52, 0xFF1A0B14, 0xFFEC4899), Skin("Океан", 0xFF0C4A6E, 0xFF06121C, 0xFF38BDF8),
    Skin("Лес", 0xFF14532D, 0xFF07140C, 0xFF4ADE80), Skin("Угли", 0xFF7C2D12, 0xFF140905, 0xFFFB923C))

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 0)
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        future.addListener({ player = future.get() }, mainExecutor)
        setContent { App(player) }
    }
    override fun onDestroy() { player?.release(); super.onDestroy() }

    @Composable
    fun App(p: MediaController?) {
        val prefs = remember { getSharedPreferences("viper", MODE_PRIVATE) }
        var skin by remember { mutableIntStateOf(prefs.getInt("skin", 0)) }
        var tab by remember { mutableIntStateOf(0) }
        var full by remember { mutableStateOf(false) }
        var tick by remember { mutableIntStateOf(0) }
        var cover by remember { mutableStateOf(Color(0xFF35255C)) }
        LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
        tick // redraw with the player's current state
        val now = p?.currentMediaItem?.mediaMetadata
        LaunchedEffect(now?.artworkUri) {
            val uri = now?.artworkUri ?: return@LaunchedEffect
            val image = imageLoader.execute(ImageRequest.Builder(this@MainActivity).data(uri).allowHardware(false).build()).drawable
            (image as? BitmapDrawable)?.let { cover = Color(Palette.from(it.bitmap).generate().getDarkVibrantColor(0xFF35255C.toInt())) }
        }
        val s = SKINS[skin]
        LaunchedEffect(skin) {
            val bar = if (s.light) SystemBarStyle.light(0, 0) else SystemBarStyle.dark(0)
            enableEdgeToEdge(bar, bar)
        }
        val accent = Color(s.accent)
        val colors = if (s.light) lightColorScheme(primary = accent, background = Color(s.bottom))
            else darkColorScheme(primary = accent, background = Color(s.bottom))
        val back = Brush.verticalGradient(listOf(if (s.name == "Обложка") cover else Color(s.top), Color(s.bottom)))
        fun play(list: List<Track>, at: Int, wave: Boolean = false) {
            p?.run { setMediaItems(list.map { it.item(wave) }, at, 0); prepare(); play() }
        }

        MaterialTheme(colors) {
            Box(Modifier.fillMaxSize().background(back)) {
                Scaffold(
                    Modifier.statusBarsPadding(), containerColor = Color.Transparent,
                    contentColor = colors.onBackground, contentWindowInsets = WindowInsets(0),
                    bottomBar = {
                        Column(Modifier.background(colors.surface).navigationBarsPadding()) {
                            if (p != null && now != null) Mini(p, tick) { full = true }
                            NavigationBar(windowInsets = WindowInsets(0)) {
                                listOf("≈" to "Моя Волна", "⌕" to "Поиск", "♫" to "Медиатека", "☺" to "Профиль").forEachIndexed { n, (icon, label) ->
                                    NavigationBarItem(tab == n, { tab = n }, { Text(icon, fontSize = 22.sp) }, label = { Text(label, maxLines = 1) })
                                }
                            }
                        }
                    }) { pad ->
                    Box(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
                        when (tab) {
                            0 -> Wave { play(it, 0, true) }
                            1 -> Search(::play)
                            2 -> Library(::play)
                            else -> Profile(skin) { skin = it; prefs.edit().putInt("skin", it).apply() }
                        }
                    }
                }
                if (full && p != null) Full(p, tick, back, colors.onBackground) { full = false }
            }
        }
    }
}

@Composable
fun Title(text: String) = Text(text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 12.dp))

@Composable
fun Line(title: String, sub: String, art: Any?, click: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(art, null, Modifier.size(52.dp).background(Color.Gray.copy(.2f), RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, maxLines = 1, fontSize = 13.sp, color = LocalContentColor.current.copy(.6f))
        }
    }

@Composable
fun Tracks(list: List<Track>, play: (List<Track>, Int) -> Unit) = LazyColumn {
    itemsIndexed(list) { n, t -> Line(t.title, t.artist, t.art) { play(list, n) } }
}

@Composable
fun Wave(start: (List<Track>) -> Unit) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Бесконечный поток андеграунда") }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Моя\nВолна", fontSize = 72.sp, lineHeight = 70.sp, fontWeight = FontWeight.Black)
        Text(status, Modifier.padding(vertical = 24.dp))
        Button({
            status = "Загрузка…"
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { Sc.wave() } }
                    .onSuccess { if (it.isNotEmpty()) start(it); status = if (it.isEmpty()) "Ничего не нашлось, нажмите ещё раз" else "Играет волна" }
                    .onFailure { status = "Не загрузилось. Проверьте сеть" }
            }
        }, Modifier.fillMaxWidth().height(64.dp)) { Text("▶ Слушать", fontSize = 20.sp) }
    }
}

@Composable
fun Search(play: (List<Track>, Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(listOf<Track>()) }
    var entries by remember { mutableStateOf(listOf<Entry>()) }
    var opened by remember { mutableStateOf<Entry?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(query, kind, opened) {
        tracks = emptyList(); entries = emptyList(); error = ""
        delay(400)
        val open = opened
        if (query.isBlank()) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                when {
                    open != null -> tracks = if (kind == 1) Sc.artist(open.id) else Sc.playlist(open.id)
                    kind == 0 -> tracks = Sc.search(query)
                    else -> entries = Sc.entries(query, kind == 1)
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = "Не загрузилось: ${e.message}" }
    }
    BackHandler(opened != null) { opened = null }
    Column {
        OutlinedTextField(query, { query = it; opened = null }, Modifier.fillMaxWidth(), placeholder = { Text("Трек, артист, плейлист") }, singleLine = true)
        TabRow(kind, containerColor = Color.Transparent) {
            listOf("Треки", "Артисты", "Плейлисты").forEachIndexed { n, t -> Tab(kind == n, { kind = n; opened = null }, text = { Text(t) }) }
        }
        opened?.let { TextButton({ opened = null }) { Text("‹ ${it.title}") } }
        if (error.isNotEmpty()) Text(error)
        if (kind == 0 || opened != null) Tracks(tracks, play)
        else LazyColumn { itemsIndexed(entries) { _, e -> Line(e.title, "", e.art) { opened = e } } }
    }
}

@Composable
fun Library(play: (List<Track>, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(listOf<Playlist>()) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var status by remember { mutableStateOf("Загрузка…") }
    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { Cloud.playlists() } }
            .onSuccess { all = it; status = if (it.isEmpty()) "Плейлистов пока нет" else "" }
            .onFailure { status = "Облако недоступно" }
    }
    BackHandler(tracks != null) { tracks = null }
    Column {
        Title("Медиатека")
        if (status.isNotEmpty()) Text(status)
        val open = tracks
        if (open != null) { TextButton({ tracks = null }) { Text("‹ Назад") }; Tracks(open, play) }
        else LazyColumn {
            itemsIndexed(all) { _, x -> Line(x.title, x.owner, x.cover) {
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { x.list() } }
                        .onSuccess { tracks = it; status = "" }.onFailure { status = "Не загрузилось" }
                }
            } }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Turnstile(onToken: (String) -> Unit) = AndroidView({ context ->
    WebView(context).apply {
        setBackgroundColor(0)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        val view = this
        addJavascriptInterface(object { @JavascriptInterface fun token(t: String) { view.post { onToken(t) } } }, "app")
        loadDataWithBaseURL("https://localhost/", """<meta name="viewport" content="width=device-width">
            <script src="https://challenges.cloudflare.com/turnstile/v0/api.js" async defer></script>
            <div class="cf-turnstile" data-sitekey="$SITE_KEY" data-callback="ok" data-expired-callback="old"></div>
            <script>function ok(t){app.token(t)}function old(){app.token('')}</script>""", "text/html", "UTF-8", null)
    }
}, Modifier.fillMaxWidth().height(80.dp), onRelease = { it.destroy() })

@Composable
fun Profile(skin: Int, pick: (Int) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("viper", 0) }
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf(prefs.getString("id", "")!!) }
    var who by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var captcha by remember { mutableStateOf("") }
    var round by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        if (id.isNotEmpty()) who = withContext(Dispatchers.IO) { runCatching { Cloud.profile(id) }.getOrNull() }
            ?.let { it.str("username") + "  " + it.str("badge") + if (it.optBoolean("is_admin")) " ♛ ADMIN" else "" } ?: "Профиль не загрузился"
    }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Title("Профиль")
        if (id.isNotEmpty()) {
            Text(who, fontSize = 22.sp)
            OutlinedButton({ id = ""; captcha = ""; prefs.edit().remove("id").apply() }) { Text("Выйти") }
        } else {
            if (register) OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Имя (латиница)") })
            OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Email") })
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Пароль") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            key(round) { Turnstile { captcha = it } }
            Button({
                val token = captcha
                captcha = ""
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { Cloud.auth(email.trim(), password, if (register) name.trim() else null, token) } }
                        .onSuccess {
                            if (it == null) { message = "Подтвердите email по ссылке из письма и войдите"; register = false }
                            else { id = it; message = ""; prefs.edit().putString("id", it).apply() }
                        }.onFailure { message = it.message ?: "Ошибка" }
                    round++
                }
            }, Modifier.fillMaxWidth(), enabled = captcha.isNotEmpty()) { Text(if (register) "Создать аккаунт" else "Войти") }
            TextButton({ register = !register }) { Text(if (register) "У меня есть аккаунт" else "Регистрация") }
            Text(message)
        }
        Title("Тема")
        SKINS.forEachIndexed { n, s ->
            Row(Modifier.fillMaxWidth().clickable { pick(n) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(skin == n, { pick(n) })
                Box(Modifier.size(28.dp).background(Brush.linearGradient(listOf(Color(s.accent), Color(s.top))), RoundedCornerShape(8.dp)))
                Text(s.name, Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable
fun Mini(p: MediaController, tick: Int, open: () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val m = p.mediaMetadata
    Surface(Modifier.padding(8.dp).pointerInput(p) {
        detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
            if (drag < -100) p.seekToNext() else if (drag > 100) p.seekToPrevious()
        }) { _, x -> drag += x }
    }, shape = RoundedCornerShape(18.dp), tonalElevation = 8.dp) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Line("${m.title}", "${m.artist}", m.artworkUri, open) }
            TextButton({ if (p.isPlaying) p.pause() else p.play() }) { Text(if (p.isPlaying) "❚❚" else "▶", fontSize = 22.sp) }
        }
    }
}

@Composable
fun Full(p: MediaController, tick: Int, back: Brush, content: Color, close: () -> Unit) {
    val m = p.mediaMetadata
    var seek by remember { mutableStateOf<Float?>(null) }
    var lyrics by remember(p.currentMediaItem?.mediaId) { mutableStateOf<String?>(null) }
    var show by remember { mutableStateOf(false) }
    val length = p.duration.coerceAtLeast(1)
    fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    LaunchedEffect(show, p.currentMediaItem?.mediaId) {
        if (show) lyrics = withContext(Dispatchers.IO) { runCatching { Sc.lyrics("${m.title}", "${m.artist}") }.getOrDefault("Текст недоступен") }
    }
    BackHandler(onBack = close)
    Surface(color = Color.Transparent, contentColor = content) {
        Box(Modifier.fillMaxSize().background(back).clickable(enabled = false) {}) {
            AsyncImage(m.artworkUri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .18f)
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(close) { Text("⌄", fontSize = 28.sp) }
                Box(Modifier.weight(1f), Alignment.Center) {
                    if (show) Text(lyrics ?: "Загрузка…", Modifier.verticalScroll(rememberScrollState()), fontSize = 18.sp)
                    else AsyncImage(m.artworkUri, null, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Crop)
                }
                Text("${m.title}", fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${m.artist}")
                Slider(seek ?: (p.currentPosition.toFloat() / length).coerceIn(0f, 1f), { seek = it },
                    onValueChangeFinished = { seek?.let { p.seekTo((it * length).toLong()) }; seek = null })
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(time(p.currentPosition)); Text(time(length)) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    TextButton({ p.seekToPrevious() }) { Text("⏮", fontSize = 30.sp) }
                    Button({ if (p.isPlaying) p.pause() else p.play() }, Modifier.size(76.dp)) { Text(if (p.isPlaying) "❚❚" else "▶") }
                    TextButton({ p.seekToNext() }) { Text("⏭", fontSize = 30.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Slowed" to .85f, "1x" to 1f, "Nightcore" to 1.15f).forEach { (label, v) ->
                        FilterChip(p.playbackParameters.speed == v, { p.playbackParameters = PlaybackParameters(v, v) }, { Text(label) })
                    }
                }
                TextButton({ show = !show }) { Text(if (show) "Обложка" else "Текст песни") }
            }
        }
    }
}
