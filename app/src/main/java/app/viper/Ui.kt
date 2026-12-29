package app.viper

import android.annotation.SuppressLint
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.*

val Flow = Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))
val Round = RoundedCornerShape(20.dp)

// same icon paths as the desktop index.html
private val paths = mapOf(
    "home" to "M3 11l9-8 9 8M5 10v10h14V10", "search" to "M4 11a7 7 0 1 0 14 0a7 7 0 1 0 -14 0M20 20l-4-4",
    "library" to "M3 6h12M3 12h8M3 18h8M18 12v8M14 16h8",
    "user" to "M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0M4 21a8 7 0 0 1 16 0",
    "prev" to "M18 5L8 12l10 7zM6 5v14", "next" to "M6 5l10 7-10 7zM18 5v14",
    "play" to "M7 5l12 7-12 7z", "pause" to "M8 5v14M16 5v14")

@Composable
fun Ic(name: String, size: Int = 24) {
    val image = remember(name) {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            PathParser().parsePathString(paths.getValue(name)).toNodes(), stroke = SolidColor(Color.White),
            strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    }
    Icon(image, name, Modifier.size(size.dp))
}

@Composable
fun PlayButton(playing: Boolean, size: Int, click: () -> Unit) =
    Box(Modifier.size(size.dp).clip(CircleShape).background(Flow).clickable(onClick = click), Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides Color.White) { Ic(if (playing) "pause" else "play", size / 2) }
    }

@Composable
fun Aura() {
    val x by rememberInfiniteTransition(label = "aura").animateFloat(0f, 1f,
        infiniteRepeatable(tween(14000), RepeatMode.Reverse), label = "x")
    Canvas(Modifier.fillMaxSize()) {
        fun blob(color: Long, px: Float, py: Float) {
            val c = Offset(size.width * px, size.height * py)
            drawCircle(Brush.radialGradient(listOf(Color(color), Color.Transparent), c, size.width), size.width, c)
        }
        blob(0x808B5CF6, .1f + x * .3f, .15f)
        blob(0x66EC4899, .95f - x * .3f, .65f)
        blob(0x5C4F46E5, .8f, .2f + x * .2f)
    }
}

object Feed {
    var list by mutableStateOf(listOf<Track>())
    var vibe by mutableStateOf("underground")
    var page = 0
}

@Composable
fun Cover(t: Track, modifier: Modifier) =
    AsyncImage(t.art, t.title, modifier.aspectRatio(1f).clip(Round).background(Flow), contentScale = ContentScale.Crop)

@Composable
private fun TrackCard(t: Track, modifier: Modifier, click: () -> Unit) = Column(modifier.clickable(onClick = click)) {
    Cover(t, Modifier.fillMaxWidth())
    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
    Text(t.artist, maxLines = 1, fontSize = 13.sp, color = LocalContentColor.current.copy(.6f))
}

@Composable
private fun Head(text: String) = Text(text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))

@Composable
fun Home(play: (List<Track>, Int, Boolean) -> Unit) {
    val all = Feed.list
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("VipeR", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 12.dp))
            Text("Моя\nВолна", fontSize = 72.sp, lineHeight = 68.sp, letterSpacing = (-2).sp, fontWeight = FontWeight.Black)
            Button({ play(all, 0, true) }, Modifier.padding(vertical = 14.dp).height(52.dp), enabled = all.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(Color.White, Color.Black)) { Text("▶ Слушать", fontSize = 17.sp) }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Sc.vibes.keys.forEach { v ->
                    FilterChip(Feed.vibe == v, { if (Feed.vibe != v) { Feed.vibe = v; Feed.list = emptyList(); Feed.page = 0 } },
                        { Text(v.replaceFirstChar { it.uppercase() }) }, shape = CircleShape)
                }
            }
        }
        if (all.isNotEmpty()) item {
            Head("Топ треков для тебя")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(all.take(12)) { n, t -> TrackCard(t, Modifier.width(144.dp)) { play(all, n, true) } }
            }
        }
        if (all.size > 12) {
            item { Head("Сейчас слушают") }
            itemsIndexed(all.drop(12).take(6)) { n, t -> Line(t.title, t.artist, t.art) { play(all, n + 12, true) } }
        }
        if (all.size > 18) {
            item { Head("Бесконечная волна") }
            itemsIndexed(all.drop(18).chunked(2)) { row, pair ->
                Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
                    pair.forEachIndexed { col, t -> TrackCard(t, Modifier.weight(1f)) { play(all, 18 + row * 2 + col, true) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        item {
            LaunchedEffect(all.size, Feed.vibe, retry) {
                error = ""
                try {
                    val more = Sc.wave(Feed.list.map { "${it.id}" }.toSet(), Feed.vibe, Feed.page++)
                    if (more.isEmpty()) error = "Новых треков не нашлось"
                    Feed.list = Feed.list + more
                } catch (e: CancellationException) { throw e } catch (e: Exception) { error = "Не загрузилось: ${e.message}" }
            }
            Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                if (error.isEmpty()) CircularProgressIndicator()
                else TextButton({ retry++ }) { Text("$error. Повторить") }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Turnstile(onToken: (String) -> Unit, onFail: (String) -> Unit) = AndroidView({ context ->
    WebView(context).apply {
        setBackgroundColor(0)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        val view = this
        addJavascriptInterface(object {
            @JavascriptInterface fun token(t: String) { view.post { onToken(t) } }
            @JavascriptInterface fun fail(code: String) { view.post { onFail(code) } }
        }, "app")
        // the desktop app runs on 127.0.0.1, so the site key already allows this host
        loadDataWithBaseURL("http://127.0.0.1:47821/", """<meta name="viewport" content="width=device-width,initial-scale=1">
            <body style="margin:0"><script>function ok(t){app.token(t)}function old(){app.token('')}function bad(c){app.fail(String(c))}</script>
            <div class="cf-turnstile" data-sitekey="$SITE_KEY" data-theme="dark" data-size="flexible" data-callback="ok" data-expired-callback="old" data-error-callback="bad"></div>
            <script src="https://challenges.cloudflare.com/turnstile/v0/api.js" async defer></script>""", "text/html", "UTF-8", null)
    }
}, Modifier.fillMaxWidth().height(72.dp), onRelease = { it.destroy() })

@Composable
private fun Field(value: String, label: String, secret: Boolean = false, change: (String) -> Unit) =
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(12.dp),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)

@Composable
fun Profile(skin: Int, pick: (Int) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("viper", 0) }
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf(prefs.getString("id", "")!!) }
    var user by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var mode by remember { mutableIntStateOf(0) } // 0 login, 1 register, 2 email code
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var round by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(id) { user = if (id.isEmpty()) null else withContext(Dispatchers.IO) { runCatching { Cloud.profile(id) }.getOrNull() } }
    fun submit() {
        val token = captcha
        busy = true; message = ""
        scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                val device = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                if (mode == 2) Cloud.verify(email.trim(), code.trim())
                else Cloud.auth(email.trim(), password, if (mode == 1) name.trim() else null, token, device)
            } }.onSuccess {
                if (it == null) mode = 2 else { id = it; prefs.edit().putString("id", it).apply() }
            }.onFailure {
                val m = it.message.orEmpty()
                if (m == "Email not confirmed") mode = 2
                message = mapOf("Invalid login credentials" to "Неверный email или пароль", "Email not confirmed" to "Введите код из письма",
                    "User already registered" to "Этот email уже зарегистрирован", "Token has expired or is invalid" to "Неверный или просроченный код")[m] ?: m
            }
            busy = false; captcha = ""; round++
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp), Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().clip(Round).background(MaterialTheme.colorScheme.surface).padding(20.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            if (id.isNotEmpty()) {
                val u = user
                AsyncImage(u?.str("avatar_url"), null, Modifier.size(112.dp).clip(CircleShape).background(Flow), contentScale = ContentScale.Crop)
                Text(u?.str("username") ?: "…", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                val badge = if (u?.optBoolean("is_admin") == true) "♛ ADMIN" else u?.str("badge").orEmpty()
                if (badge.isNotEmpty()) Text(badge, Modifier.clip(CircleShape).background(Flow).padding(horizontal = 12.dp, vertical = 3.dp), Color.White, 12.sp)
                Text(u?.str("bio").orEmpty())
                OutlinedButton({ id = ""; prefs.edit().remove("id").apply() }) { Text("Выйти") }
            } else {
                Text(listOf("С возвращением", "Новый аккаунт", "Проверьте почту")[mode], fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                if (mode < 2) TabRow(mode, containerColor = Color.Transparent) {
                    Tab(mode == 0, { mode = 0; message = "" }, text = { Text("Вход") })
                    Tab(mode == 1, { mode = 1; message = "" }, text = { Text("Регистрация") })
                }
                if (mode == 1) Field(name, "Имя (латиница)") { name = it }
                if (mode < 2) {
                    Field(email, "Email") { email = it }
                    Field(password, "Пароль", true) { password = it }
                    key(round) { Turnstile({ captcha = it }, { message = "Капча не загрузилась, код $it" }) }
                } else Field(code, "Код из письма") { code = it }
                if (message.isNotEmpty()) Text(message, color = Color(0xFFFCA5A5))
                val ready = !busy && (mode == 2 || captcha.isNotEmpty())
                Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(12.dp)).background(Flow, alpha = if (ready) 1f else .4f)
                    .clickable(enabled = ready) { submit() }, Alignment.Center) {
                    Text(if (busy) "Подождите…" else listOf("Войти", "Создать аккаунт", "Подтвердить код")[mode], color = Color.White, fontWeight = FontWeight.Bold)
                }
                if (mode == 2) TextButton({ mode = 0 }) { Text("Назад ко входу") }
            }
        }
        Head("Тема оформления")
        SKINS.indices.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { n ->
                    val s = SKINS[n]
                    Column(Modifier.weight(1f).clickable { pick(n) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(Color(s.accent), Color(s.top))))
                            .border(if (skin == n) 3.dp else 1.dp, if (skin == n) Color(s.accent) else Color.Gray, RoundedCornerShape(14.dp)))
                        Text(s.name, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
