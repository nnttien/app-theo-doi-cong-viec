package vn.deadline.app.audio

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.RawRes
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import vn.deadline.app.R
import vn.deadline.app.core.UserSound
import vn.deadline.app.data.Prefs
import java.io.File
import kotlin.coroutines.resume

data class SoundInfo(val id: String, val name: String, val hint: String, @param:RawRes val res: Int)

/** Nơi khai báo duy nhất. Thêm tiếng: chép file vào res/raw và thêm một dòng. Không đổi id giữa các bản. */
object SoundCatalog {
    val all = listOf(
        SoundInfo("white_noise", "Ồn trắng", "Đều, che tiếng nói chuyện", R.raw.white_noise),
        SoundInfo("pink_noise", "Ồn hồng", "Dịu hơn ồn trắng", R.raw.pink_noise),
        SoundInfo("brown_noise", "Ồn nâu", "Trầm và ấm", R.raw.brown_noise),
        SoundInfo("rain", "Tiếng mưa", "Mưa rơi đều", R.raw.rain),
        SoundInfo("ocean", "Sóng biển", "Lên xuống chậm", R.raw.ocean),
        SoundInfo("wind", "Gió", "Gió thổi từng đợt", R.raw.wind),
        SoundInfo("fan", "Quạt", "Tiếng quạt chạy", R.raw.fan),
    )
    fun userId(s: UserSound) = "user:${s.fileName}"
    fun name(id: String?, user: List<UserSound>) = id?.let { all.find { s -> s.id == it }?.name ?: user.find { s -> userId(s) == it }?.name }
}

/** Foreground service loại mediaPlayback, chỉ chạy khi đang có tiếng. */
class SoundPlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        player.repeatMode = Player.REPEAT_MODE_ONE
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            // MediaController không gửi uri qua localConfiguration, phải dựng lại từ requestMetadata.
            override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> =
                Futures.immediateFuture(items.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() })
        }).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

class SoundPlayer(private val ctx: Context, private val prefs: Prefs, private val scope: CoroutineScope) {
    private var controller: MediaController? = null
    private var fade: Job? = null
    private var timer: Job? = null
    private val _playing = MutableStateFlow<String?>(null)
    val playing: StateFlow<String?> = _playing
    private val _timerEnds = MutableStateFlow(0L)
    val timerEnds: StateFlow<Long> = _timerEnds
    val soundDir get() = File(ctx.filesDir, "sounds").apply { mkdirs() }

    private suspend fun connect(): MediaController? = controller?.takeIf { it.isConnected } ?: run {
        val f = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, SoundPlaybackService::class.java))).buildAsync()
        val c = suspendCancellableCoroutine<MediaController?> { k -> f.addListener({ k.resume(runCatching { f.get() }.getOrNull()) }, androidx.core.content.ContextCompat.getMainExecutor(ctx)) }
        c?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { _playing.value = if (isPlaying) c.currentMediaItem?.mediaId else null }
            override fun onPlayerError(error: PlaybackException) { _playing.value = null }
        })
        controller = c
        c
    }

    private fun uri(id: String): Uri? = SoundCatalog.all.find { it.id == id }?.let { "android.resource://${ctx.packageName}/${it.res}".toUri() }
        ?: id.removePrefix("user:").takeIf { id.startsWith("user:") }?.let { File(soundDir, it) }?.takeIf { it.exists() }?.toUri()

    fun exists(id: String) = uri(id) != null

    suspend fun play(id: String) = withContext(Dispatchers.Main) {
        val u = uri(id) ?: return@withContext
        val c = connect() ?: return@withContext
        val name = SoundCatalog.all.find { it.id == id }?.name ?: "Tiếng nền"
        fade?.cancel()
        if (c.currentMediaItem?.mediaId != id) {
            c.setMediaItem(MediaItem.Builder().setMediaId(id).setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(u).build())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(name).setArtist("Deadline!").build()).build())
        }
        c.repeatMode = Player.REPEAT_MODE_ONE
        c.volume = 0f
        c.prepare()
        c.play()
        ramp(c, prefs.flow.first().volume, 1000)
    }

    private fun ramp(c: MediaController, to: Float, ms: Long, after: () -> Unit = {}) {
        fade?.cancel()
        fade = scope.launch(Dispatchers.Main) {
            val from = c.volume
            for (i in 1..20) { delay(ms / 20); c.volume = from + (to - from) * i / 20 }
            after()
        }
    }

    suspend fun setVolume(v: Float) = withContext(Dispatchers.Main) { fade?.cancel(); controller?.volume = v; Unit }

    suspend fun pause() = withContext(Dispatchers.Main) { controller?.let { c -> ramp(c, 0f, 400) { c.pause() } }; Unit }

    suspend fun fadeOut() = withContext(Dispatchers.Main) {
        setTimer(0)
        controller?.let { c -> ramp(c, 0f, 2000) { c.stop(); c.clearMediaItems() } }
        Unit
    }

    /** Hẹn tắt khi chỉ nghe tiếng nền; 0 là bỏ hẹn. */
    fun setTimer(minutes: Int) {
        timer?.cancel()
        _timerEnds.value = if (minutes == 0) 0 else System.currentTimeMillis() + minutes * 60_000L
        if (minutes > 0) timer = scope.launch { delay(minutes * 60_000L); fadeOut() }
    }

    sealed interface Import {
        data class Ok(val sound: UserSound) : Import
        data class Fail(val reason: String) : Import
    }

    /** Chép vào bộ nhớ riêng rồi kiểm tra có phát được không; hỏng thì xóa bản chép và nói rõ lý do. */
    suspend fun import(src: Uri): Import = withContext(Dispatchers.IO) {
        var name = "Tiếng của bạn"
        var size = 0L
        runCatching {
            ctx.contentResolver.query(src, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) { name = it.getString(0) ?: name; size = it.getLong(1) }
            }
        }
        val max = 50L * 1024 * 1024
        if (size > max) return@withContext Import.Fail("File lớn hơn 50 MB")
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in setOf("mp3", "m4a", "ogg", "wav")) return@withContext Import.Fail("Chỉ nhận MP3, M4A, OGG, WAV")
        val file = File(soundDir, "${System.currentTimeMillis()}.$ext")
        try {
            ctx.contentResolver.openInputStream(src)!!.use { i ->
                file.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) throw IllegalStateException("size")
                        o.write(buf, 0, n)
                    }
                }
            }
            val r = MediaMetadataRetriever()
            val ms = try {
                r.setDataSource(file.path)
                if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") 0L
                else r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally { r.release() }
            if (ms <= 0) throw IllegalArgumentException("audio")
            Import.Ok(UserSound(name = name.substringBeforeLast('.').take(40), fileName = file.name, durationMs = ms, addedAt = System.currentTimeMillis()))
        } catch (e: Exception) {
            file.delete()
            Import.Fail(if (e.message == "size") "File lớn hơn 50 MB" else "File hỏng hoặc không phát được")
        }
    }

    fun deleteFile(s: UserSound) { File(soundDir, s.fileName).delete() }
}
