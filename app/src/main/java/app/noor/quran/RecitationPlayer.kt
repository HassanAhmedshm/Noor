package app.noor.quran

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File

data class PlaybackState(
    val reciter: Reciter,
    val surah: Int,
    val ayah: Int,
    val totalAyahs: Int,
    val isPlaying: Boolean,
    val continuous: Boolean,
    val repeat: Boolean,
    val positionMs: Int,
    val ayahStartMs: Int,
    val ayahEndMs: Int,
)

class RecitationPlayer(
    context: Context,
    private val onStateChanged: (PlaybackState?) -> Unit,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var currentFilePath: String? = null
    private var timings: List<AyahTiming> = emptyList()
    private var state: PlaybackState? = null
    private var focusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            val player = mediaPlayer ?: return
            val current = state ?: return
            if (!current.isPlaying) return
            val pos = runCatching { player.currentPosition }.getOrDefault(current.positionMs)
            val currentTiming = timings.find { it.ayah == current.ayah }
            if (currentTiming != null) {
                if (!current.continuous) {
                    if (pos >= currentTiming.toMs) {
                        if (current.repeat) {
                            seekExact(player, currentTiming.fromMs)
                            updateState(current.copy(positionMs = currentTiming.fromMs))
                        } else {
                            runCatching { player.pause() }
                            seekExact(player, currentTiming.fromMs)
                            updateState(current.copy(isPlaying = false, positionMs = currentTiming.fromMs))
                            return
                        }
                    } else {
                        updateState(current.copy(positionMs = pos))
                    }
                } else {
                    val active = timings.firstOrNull { pos in it.fromMs until it.toMs }
                        ?: if (pos >= currentTiming.toMs) timings.firstOrNull { it.ayah > current.ayah } else null
                    if (active != null && active.ayah != current.ayah) {
                        updateState(
                            current.copy(
                                ayah = active.ayah,
                                positionMs = pos,
                                ayahStartMs = active.fromMs,
                                ayahEndMs = active.toMs,
                            ),
                        )
                    } else {
                        updateState(current.copy(positionMs = pos))
                    }
                }
            }
            handler.postDelayed(this, 150L)
        }
    }

    val currentState: PlaybackState? get() = state

    fun play(
        reciter: Reciter,
        surah: Int,
        startAyah: Int,
        file: File,
        surahTimings: List<AyahTiming>,
        continuous: Boolean,
        repeat: Boolean,
    ) {
        if (!file.isFile || surahTimings.isEmpty()) return
        val timing = surahTimings.find { it.ayah == startAyah } ?: surahTimings.first()
        timings = surahTimings
        if (!requestAudioFocus()) return

        val player = ensurePlayer(file)
        if (player == null) {
            stop()
            return
        }
        seekExact(player, timing.fromMs)
        player.start()
        val total = surahTimings.maxOf { it.ayah }
        updateState(
            PlaybackState(
                reciter = reciter,
                surah = surah,
                ayah = timing.ayah,
                totalAyahs = total,
                isPlaying = true,
                continuous = continuous,
                repeat = repeat,
                positionMs = timing.fromMs,
                ayahStartMs = timing.fromMs,
                ayahEndMs = timing.toMs,
            ),
        )
        scheduleTicker()
    }

    fun togglePlayPause() {
        val current = state ?: return
        val player = mediaPlayer ?: return
        if (current.isPlaying) {
            pause()
        } else {
            if (!requestAudioFocus()) return
            val timing = timings.find { it.ayah == current.ayah }
            if (timing != null && (player.currentPosition < timing.fromMs || player.currentPosition >= timing.toMs)) {
                seekExact(player, timing.fromMs)
                updateState(current.copy(isPlaying = true, positionMs = timing.fromMs))
            } else {
                updateState(current.copy(isPlaying = true, positionMs = runCatching { player.currentPosition }.getOrDefault(current.positionMs)))
            }
            player.start()
            scheduleTicker()
        }
    }

    fun previousAyah() {
        val current = state ?: return
        jumpToAyah((current.ayah - 1).coerceAtLeast(1))
    }

    fun nextAyah() {
        val current = state ?: return
        jumpToAyah((current.ayah + 1).coerceAtMost(current.totalAyahs))
    }

    private fun jumpToAyah(targetAyah: Int) {
        val current = state ?: return
        val player = mediaPlayer ?: return
        val timing = timings.find { it.ayah == targetAyah } ?: return
        seekExact(player, timing.fromMs)
        updateState(
            current.copy(
                ayah = timing.ayah,
                positionMs = timing.fromMs,
                ayahStartMs = timing.fromMs,
                ayahEndMs = timing.toMs,
            ),
        )
    }

    fun seekWithinAyah(offsetMs: Int) {
        val current = state ?: return
        val player = mediaPlayer ?: return
        val target = (current.ayahStartMs + offsetMs).coerceIn(current.ayahStartMs, current.ayahEndMs)
        seekExact(player, target)
        updateState(current.copy(positionMs = target))
    }

    fun pause() {
        val current = state ?: return
        handler.removeCallbacks(ticker)
        val pos = mediaPlayer?.let {
            if (runCatching { it.isPlaying }.getOrDefault(false)) runCatching { it.pause() }
            runCatching { it.currentPosition }.getOrDefault(current.positionMs)
        } ?: current.positionMs
        updateState(current.copy(isPlaying = false, positionMs = pos))
    }

    fun setContinuous(continuous: Boolean) {
        state = state?.copy(continuous = continuous)
        state?.let(onStateChanged)
    }

    fun setRepeat(repeat: Boolean) {
        state = state?.copy(repeat = repeat)
        state?.let(onStateChanged)
    }

    fun stopIfMatching(reciterId: Int, surah: Int) {
        val current = state ?: return
        if (current.reciter.id == reciterId && current.surah == surah) {
            stop()
        }
    }

    fun stop() {
        handler.removeCallbacks(ticker)
        releaseFocus()
        mediaPlayer?.let {
            runCatching {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        }
        mediaPlayer = null
        currentFilePath = null
        timings = emptyList()
        updateState(null)
    }

    fun release() = stop()

    private fun ensurePlayer(file: File): MediaPlayer? {
        if (mediaPlayer != null && currentFilePath == file.absolutePath) {
            return mediaPlayer
        }
        mediaPlayer?.let {
            runCatching {
                it.reset()
                it.release()
            }
        }
        currentFilePath = null
        return runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener {
                    val current = state ?: return@setOnCompletionListener
                    if (current.repeat) {
                        val target = if (current.continuous) {
                            timings.firstOrNull()
                        } else {
                            timings.find { it.ayah == current.ayah }
                        }
                        if (target != null) {
                            seekExact(this, target.fromMs)
                            start()
                            updateState(
                                current.copy(
                                    ayah = target.ayah,
                                    isPlaying = true,
                                    positionMs = target.fromMs,
                                    ayahStartMs = target.fromMs,
                                    ayahEndMs = target.toMs,
                                ),
                            )
                            scheduleTicker()
                            return@setOnCompletionListener
                        }
                    }
                    handler.removeCallbacks(ticker)
                    updateState(current.copy(isPlaying = false, positionMs = current.ayahEndMs))
                }
            }.also {
                mediaPlayer = it
                currentFilePath = file.absolutePath
            }
        }.getOrNull()
    }

    private fun seekExact(player: MediaPlayer, ms: Int) {
        runCatching {
            player.seekTo(ms.toLong().coerceAtLeast(0L), MediaPlayer.SEEK_CLOSEST)
        }
    }

    private fun scheduleTicker() {
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 150L)
    }

    private fun requestAudioFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun releaseFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun updateState(newState: PlaybackState?) {
        state = newState
        onStateChanged(newState)
    }
}
