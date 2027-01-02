package cn.wangstares.starveil.ui

import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlin.math.abs

/**
 * 剪辑台原声试听：只播放当前活动片段素材的原声，跟随播放头、变速与原声音量。
 * 转场期间按主片段播放；真正对齐的原声混音仍由导出时的 AudioMixPipeline 完成。
 */
class OriginalAudioPlayer {
    private var player: MediaPlayer? = null
    private var currentPath: String? = null
    private var prepared = false
    private var wantPlaying = false
    private var pendingSeekMs = 0
    private var volume = 1f
    private var speed = 1.0

    fun bind(path: String?, sourceT: Double, playing: Boolean, speed: Double, volume: Float) {
        if (path == null) {
            pauseAndRelease()
            return
        }
        wantPlaying = playing
        this.speed = speed.coerceIn(0.25, 4.0)
        this.volume = volume.coerceIn(0f, 1f)
        pendingSeekMs = (sourceT.coerceAtLeast(0.0) * 1000.0).toInt()
        if (currentPath != path) {
            releasePlayer()
            currentPath = path
            val mp = MediaPlayer()
            runCatching {
                mp.setDataSource(path)
                mp.setVolume(this.volume, this.volume)
                mp.setOnPreparedListener { ready ->
                    if (player !== ready) return@setOnPreparedListener
                    prepared = true
                    applyPlaybackParams()
                    runCatching { ready.seekTo(pendingSeekMs) }
                    if (wantPlaying) runCatching { ready.start() }
                }
                mp.setOnErrorListener { _, _, _ ->
                    prepared = false
                    true
                }
                mp.prepareAsync()
            }.onFailure {
                runCatching { mp.release() }
                currentPath = null
                prepared = false
                player = null
                return
            }
            player = mp
            return
        }
        val mp = player ?: return
        runCatching { mp.setVolume(this.volume, this.volume) }
        applyPlaybackParams()
        if (!prepared) return
        if (wantPlaying) {
            val isPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
            if (!isPlaying) {
                runCatching { mp.seekTo(pendingSeekMs) }
                runCatching { mp.start() }
            }
        } else {
            val isPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
            if (isPlaying) runCatching { mp.pause() }
        }
    }

    /** 播放中定期校正音画偏差；偏差超过 550ms 才 seek，避免频繁抖动。 */
    fun syncDrift(sourceT: Double, volume: Float, speed: Double) {
        val mp = player ?: return
        if (!prepared || !wantPlaying) return
        val v = volume.coerceIn(0f, 1f)
        if (abs(v - this.volume) > 0.005f) {
            this.volume = v
            runCatching { mp.setVolume(v, v) }
        }
        if (abs(speed - this.speed) > 0.005) {
            this.speed = speed.coerceIn(0.25, 4.0)
            applyPlaybackParams()
        }
        val want = (sourceT.coerceAtLeast(0.0) * 1000.0).toInt()
        val cur = runCatching { mp.currentPosition }.getOrDefault(want)
        if (abs(cur - want) > 550) runCatching { mp.seekTo(want) }
        if (runCatching { !mp.isPlaying }.getOrDefault(true)) runCatching { mp.start() }
    }

    private fun applyPlaybackParams() {
        val mp = player ?: return
        runCatching {
            val params = PlaybackParams().setSpeed(speed.toFloat()).setPitch(1f)
            mp.playbackParams = params
        }
    }

    private fun pauseAndRelease() {
        val mp = player
        if (mp != null) runCatching { mp.pause() }
        wantPlaying = false
        // 保留已准备的播放器，若切回同一片段可立即继续；静音/无音轨时释放资源交由下一次绑定
        releasePlayer()
    }

    private fun releasePlayer() {
        val mp = player
        player = null
        prepared = false
        currentPath = null
        if (mp != null) {
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
    }

    fun release() {
        wantPlaying = false
        releasePlayer()
    }
}
