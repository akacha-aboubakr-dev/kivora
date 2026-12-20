package com.kivora.tv.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.remote.Http
import java.util.Locale

/** Builds ExoPlayer instances tuned for fast zapping and flaky IPTV streams. */
object PlayerFactory {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun create(ctx: Context, lowLatency: Boolean = false): ExoPlayer {
        val prefs = ServiceLocator.prefs
        val ua = prefs.userAgent.value.ifBlank { Http.DEFAULT_UA }
        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(ua)
        val bufMs = prefs.bufferSec.value * 1000
        val timeshift = prefs.timeshift.value && !lowLatency
        // Live TV needs *forward* buffer first. Priority goes to time (never stop loading while under the
        // minimum), the byte cap is generous, and the rewind window stays small so played data cannot
        // starve the forward buffer (this was the cause of stutter after a few seconds).
        val minMs = if (lowLatency) 5_000 else bufMs.coerceIn(8_000, 60_000)
        val maxMs = if (lowLatency) 12_000 else (minMs * 2).coerceAtMost(120_000)
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minMs, maxMs, 2_000, 4_000)
            .setTargetBufferBytes(if (lowLatency) 16 * 1024 * 1024 else 96 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(if (timeshift) 60_000 else 0, false)
            .build()
        val renderers = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .apply {
                if (!prefs.hwDecoder.value) setMediaCodecSelector(MediaCodecSelector { mime, secure, tunnel ->
                    MediaCodecUtil.getDecoderInfos(mime, secure, tunnel).sortedBy { it.hardwareAccelerated }
                })
            }
        val selector = DefaultTrackSelector(ctx).apply {
            parameters = buildUponParameters().setPreferredAudioLanguage(Locale.getDefault().language).setAllowVideoMixedMimeTypeAdaptiveness(true)
                .apply { if (lowLatency) setMaxVideoSize(1280, 720) }.build()
        }
        return ExoPlayer.Builder(ctx, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(http)).setLoadControl(load).setTrackSelector(selector)
            .setHandleAudioBecomingNoisy(true).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(30_000).build()
    }

    fun mediaItem(url: String): MediaItem {
        val b = MediaItem.Builder().setUri(url)
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".m3u8") || ("m3u8" in url.lowercase() && !path.endsWith(".ts"))) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        // No playback-speed catch-up: it caused micro-stutter. Playback stays at 1.0x.
        b.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMaxPlaybackSpeed(1f).setMinPlaybackSpeed(1f).build())
        return b.build()
    }

    /** Applies the user's preferred live format to Xtream-style URLs that were imported in the other one. */
    fun preferred(url: String): String {
        val fmt = ServiceLocator.prefs.liveFormat.value
        return when {
            "/live/" !in url -> url
            fmt == "ts" && url.endsWith(".m3u8") -> url.removeSuffix(".m3u8") + ".ts"
            fmt == "m3u8" && url.endsWith(".ts") -> url.removeSuffix(".ts") + ".m3u8"
            else -> url
        }
    }

    /** Alternate stream format for Xtream-style URLs (m3u8 ⇄ ts) used as automatic fallback. */
    fun alternate(url: String): String? = when {
        "/live/" in url && url.endsWith(".m3u8") -> url.removeSuffix(".m3u8") + ".ts"
        "/live/" in url && url.endsWith(".ts") -> url.removeSuffix(".ts") + ".m3u8"
        else -> null
    }
}
