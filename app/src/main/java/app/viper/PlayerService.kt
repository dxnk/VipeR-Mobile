package app.viper

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import kotlinx.coroutines.*

class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = MainScope()
    private var loading = false

    override fun onCreate() {
        super.onCreate()
        val data = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
            if (spec.uri.scheme != "viper") spec
            else spec.withUri(Uri.parse(Sc.stream(spec.uri.lastPathSegment!!.toLong())))
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(data))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (item?.mediaMetadata?.extras?.getBoolean("wave") != true || loading ||
                    player.mediaItemCount - player.currentMediaItemIndex > 4) return
                loading = true
                val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                scope.launch {
                    val more = withContext(Dispatchers.IO) { runCatching { Sc.wave(have) }.getOrDefault(emptyList()) }
                    player.addMediaItems(more.map { it.item(true).withType() })
                    loading = false
                }
            }
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                // controllers strip the local URI, so restore it here
                override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>) =
                    Futures.immediateFuture(items.map { it.withType() }.toMutableList())
            }).build()
    }

    private fun MediaItem.withType(): MediaItem {
        val uri = requestMetadata.mediaUri
        return buildUpon().setUri(uri)
            .setMimeType(if (uri?.host == "hls") MimeTypes.APPLICATION_M3U8 else null).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
