package com.hidplayer.pro.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.hidplayer.pro.model.PlayerSettings
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class TvPlayerEngine(
    private val context: Context,
    private var currentSettings: PlayerSettings,
    private val onStatusMessage: (String) -> Unit
) {
    var exoPlayer: ExoPlayer = createPlayer(currentSettings)
        private set

    private var currentUrl: String = ""
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 6
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun resolveUserAgent(mode: String): String = when (mode) {
        "VLC" -> "VLC/3.0.20 LibVLC/3.0.20"
        "SMARTERS" -> "IPTVSmartersPro"
        "CHROME" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36"
        else -> "HIDPLAYER-PRO/3.0 (AndroidTV)"
    }

    private fun createPlayer(settings: PlayerSettings): ExoPlayer {
        val okHttpBuilder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)

        if (settings.vpnShieldEnabled) {
            try {
                val bootstrap = OkHttpClient.Builder().build()
                val doh = DnsOverHttps.Builder()
                    .client(bootstrap)
                    .url("https://1.1.1.1/dns-query".toHttpUrl())
                    .bootstrapDnsHosts(
                        InetAddress.getByName("1.1.1.1"),
                        InetAddress.getByName("1.0.0.1")
                    )
                    .build()
                okHttpBuilder.dns(doh)
            } catch (_: Exception) {
            }
        }

        val dataSourceFactory = OkHttpDataSource.Factory(okHttpBuilder.build())
            .setUserAgent(resolveUserAgent(settings.userAgentMode))

        val (minBuf, maxBuf, startBuf, rebuf) = when (settings.bufferMode) {
            "FAST" -> listOf(1000, 12000, 600, 1200)
            "ANTI_FREEZE" -> listOf(8000, 45000, 3000, 5000)
            else -> listOf(2500, 22000, 1200, 2200)
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBuf, maxBuf, startBuf, rebuf)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val extMode = if (settings.decoderMode == "SOFTWARE") {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build().apply {
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        when (state) {
                            Player.STATE_BUFFERING -> onStatusMessage("جاري التحميل...")
                            Player.STATE_READY -> {
                                reconnectAttempts = 0
                                onStatusMessage("")
                            }
                            Player.STATE_ENDED -> onStatusMessage("انتهى العرض")
                            else -> {}
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (currentSettings.autoReconnect && currentUrl.isNotBlank() && reconnectAttempts < maxReconnectAttempts) {
                            reconnectAttempts++
                            val delayMs = (reconnectAttempts * 1500L).coerceAtMost(6000L)
                            onStatusMessage("انقطاع الإشارة — إعادة الاتصال ($reconnectAttempts/$maxReconnectAttempts)...")
                            mainHandler.postDelayed({
                                if (currentUrl.isNotBlank()) {
                                    exoPlayer.prepare()
                                    exoPlayer.playWhenReady = true
                                }
                            }, delayMs)
                        } else {
                            onStatusMessage("تعذر تشغيل الرابط • جرّب تفعيل درع VPN أو تغيير User-Agent")
                        }
                    }
                })
            }
    }

    fun applySettings(settings: PlayerSettings) {
        currentSettings = settings
        val wasPlaying = exoPlayer.isPlaying || exoPlayer.playbackState == Player.STATE_BUFFERING
        val pos = exoPlayer.currentPosition
        val url = currentUrl
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer.release()
        exoPlayer = createPlayer(settings)
        if (wasPlaying && url.isNotBlank()) {
            playStream(url, pos)
        }
    }

    fun playStream(url: String, startPositionMs: Long = 0L) {
        mainHandler.removeCallbacksAndMessages(null)
        reconnectAttempts = 0
        currentUrl = url
        onStatusMessage("جاري الاتصال...")
        val mediaItem = MediaItem.fromUri(url)
        exoPlayer.setMediaItem(mediaItem)
        if (startPositionMs > 0L) {
            exoPlayer.seekTo(startPositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun cycleAudioTrack(): String {
        val groups = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) return "مسار صوت واحد"
        val currentIdx = groups.indexOfFirst { it.isSelected }.coerceAtLeast(0)
        val nextIdx = (currentIdx + 1) % groups.size
        val nextGroup = groups[nextIdx]
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(nextGroup.mediaTrackGroup, 0))
            .build()
        val lang = nextGroup.getTrackFormat(0).language ?: "Audio ${nextIdx + 1}"
        return "الصوت: ${lang.uppercase()}"
    }

    fun getCurrentPosition(): Long = exoPlayer.currentPosition

    fun stop() {
        mainHandler.removeCallbacksAndMessages(null)
        currentUrl = ""
        exoPlayer.stop()
        onStatusMessage("")
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer.release()
    }
}
