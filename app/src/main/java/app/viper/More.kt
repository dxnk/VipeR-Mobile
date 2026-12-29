package app.viper

import android.content.ContentValues
import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL

object Fx {
    private var eq: Equalizer? = null
    private var boost: BassBoost? = null
    fun attach(session: Int) { runCatching { eq = Equalizer(0, session); boost = BassBoost(0, session); apply() } }
    fun apply() {
        val e = eq ?: return
        runCatching {
            val range = e.bandLevelRange
            for (i in 0 until e.numberOfBands) {
                val hz = e.getCenterFreq(i.toShort()) / 1000
                val db = Store.eq[if (hz < 400) 0 else if (hz < 3000) 1 else 2]
                e.setBandLevel(i.toShort(), (db * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            }
            e.setEnabled(true)
            boost?.setStrength(if (Store.boost) 800 else 0)
            boost?.setEnabled(Store.boost)
        }
    }
    fun release() { eq?.release(); boost?.release(); eq = null; boost = null }
}

@Composable
fun EqPanel() {
    Text("Эквалайзер")
    listOf("Бас", "Середина", "Верх").forEachIndexed { n, label ->
        Text("$label: ${Store.eq[n].toInt()} дБ")
        Slider(Store.eq[n], { v -> Store.eq = Store.eq.toMutableList().also { it[n] = v }; Fx.apply() },
            valueRange = -12f..12f, onValueChangeFinished = { Store.save() })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Bass Boost  ")
        Switch(Store.boost, { Store.boost = it; Store.save(); Fx.apply() })
    }
}

@Composable
fun Heart(t: Track) = TextButton({ Store.like(t) }) {
    Text(if (Store.likes.any { it.id == t.id }) "♥" else "♡", fontSize = 22.sp, color = Color(0xFFEC4899))
}

@Composable
fun NameDialog(title: String, initial: String, done: (String?) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = { done(null) }, title = { Text(title) },
        text = { OutlinedTextField(value, { value = it.take(40) }, singleLine = true) },
        confirmButton = { TextButton({ done(value.trim()) }, enabled = value.isNotBlank()) { Text("Готово") } },
        dismissButton = { TextButton({ done(null) }) { Text("Отмена") } })
}

@Composable
fun Lyrics(text: String, p: MediaController) {
    Ctl.tick
    val lines = remember(text) {
        Regex("\\[(\\d+):([\\d.]+)](.*)").findAll(text).map {
            (it.groupValues[1].toLong() * 60000 + (it.groupValues[2].toFloat() * 1000).toLong()) to it.groupValues[3].trim()
        }.toList()
    }
    if (lines.isEmpty()) { Text(text, Modifier.verticalScroll(rememberScrollState()), fontSize = 18.sp); return }
    val now = lines.indexOfLast { it.first <= p.currentPosition }
    val state = rememberLazyListState()
    LaunchedEffect(now) { if (now >= 0) state.animateScrollToItem((now - 2).coerceAtLeast(0)) }
    LazyColumn(state = state) {
        itemsIndexed(lines) { n, line ->
            Text(line.second.ifEmpty { "♪" }, Modifier.fillMaxWidth().clickable { p.seekTo(line.first) }.padding(vertical = 8.dp)
                .alpha(if (n == now) 1f else .4f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun download(context: Context, t: Track): String {
    val url = Sc.stream(t.id)
    var data = URL(url).readBytes()
    if (".m3u8" in url) {
        val list = String(data)
        require("#EXT-X-STREAM-INF" !in list && !Regex("#EXT-X-KEY:(?!METHOD=NONE)").containsMatchIn(list)) { "Этот трек скачать нельзя" }
        val parts = listOfNotNull(Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(list)?.groupValues?.get(1)) +
            list.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(URL(URL(url), it).readBytes()) }
        data = out.toByteArray()
    }
    val m4a = data.size > 8 && String(data, 4, 4) == "ftyp"
    val name = "${t.artist} - ${t.title}".replace(Regex("[\\\\/:*?\"<>|]"), "_").take(100) + if (m4a) ".m4a" else ".mp3"
    if (Build.VERSION.SDK_INT < 29) {
        File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), name).writeBytes(data)
        return "Сохранено в папку приложения"
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, if (m4a) "audio/mp4" else "audio/mpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/VipeR")
    }
    val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: error("Не удалось создать файл")
    context.contentResolver.openOutputStream(uri)!!.use { it.write(data) }
    return "Сохранено в Music/VipeR"
}

@Composable
fun TrackExtras(t: Track) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember(t.id) { mutableStateOf<List<String>?>(null) }
    Row {
        TextButton({ scope.launch { comments = withContext(Dispatchers.IO) { runCatching { Sc.comments(t.id) }.getOrDefault(listOf("Не загрузилось")) } } }) { Text("Комментарии") }
        TextButton({
            Toast.makeText(context, "Скачиваю…", Toast.LENGTH_SHORT).show()
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { download(context, t) }.getOrElse { "Не удалось скачать: ${it.message}" } }
                Toast.makeText(context, result, Toast.LENGTH_LONG).show()
            }
        }) { Text("Скачать") }
    }
    comments?.let { list ->
        AlertDialog(onDismissRequest = { comments = null }, confirmButton = { TextButton({ comments = null }) { Text("Закрыть") } },
            title = { Text("Комментарии") },
            text = { LazyColumn { items(list.ifEmpty { listOf("Комментариев нет") }) { Text(it, Modifier.padding(vertical = 6.dp)) } } })
    }
}

@Composable
fun Bio(id: String, initial: String) {
    val scope = rememberCoroutineScope()
    var bio by remember(initial) { mutableStateOf(initial) }
    var status by remember { mutableStateOf("") }
    OutlinedTextField(bio, { bio = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("О себе") })
    TextButton({
        scope.launch { status = withContext(Dispatchers.IO) { runCatching { Cloud.bio(bio); "Сохранено" }.getOrElse { it.message ?: "Ошибка" } } }
    }) { Text("Сохранить") }
    if (status.isNotEmpty()) Text(status)
}
