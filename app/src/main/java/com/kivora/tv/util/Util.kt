package com.kivora.tv.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.kivora.tv.ServiceLocator
import com.kivora.tv.player.PlayerActivity
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.*

object Fmt {
    fun time(ms: Long): String = SimpleDateFormat(if (ServiceLocator.prefs.clock24.value) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(ms))
    fun day(ms: Long): String = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(ms))
    fun dateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%02d:%02d", m, sec)
    }
    fun minutes(min: Int): String = if (min >= 60) "${min / 60}h${String.format("%02d", min % 60)}" else "${min} min"
    fun size(b: Long): String = when { b > 1L shl 30 -> String.format("%.1f GB", b / 1073741824.0); b > 1L shl 20 -> String.format("%.0f MB", b / 1048576.0); else -> "${b / 1024} KB" }
}

/** What the player has to play. */
data class PlayRequest(
    val type: String,           // live | movie | episode | catchup | file
    val id: Long = 0,
    val startMs: Long = 0,
    val url: String = "",
    val title: String = "",
    val catchupStart: Long = 0,
    val catchupEnd: Long = 0,
    val scopeCategory: Long = 0,
)

object Launcher {
    fun play(ctx: Context, req: PlayRequest, resolvedUrl: String? = null) {
        val choice = ServiceLocator.prefs.player.value
        if (choice != "internal" && resolvedUrl != null) {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(resolvedUrl), "video/*").setPackage(choice).putExtra("title", req.title)
            if (req.startMs > 0) i.putExtra("position", req.startMs.toInt())
            if (i.resolveActivity(ctx.packageManager) != null) { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        }
        ctx.startActivity(
            Intent(ctx, PlayerActivity::class.java).putExtra("type", req.type).putExtra("id", req.id).putExtra("startMs", req.startMs)
                .putExtra("url", req.url).putExtra("title", req.title).putExtra("cs", req.catchupStart).putExtra("ce", req.catchupEnd).putExtra("scope", req.scopeCategory)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Installed external video players worth offering in settings. */
    val knownPlayers = listOf("org.videolan.vlc" to "VLC", "com.mxtech.videoplayer.ad" to "MX Player", "com.mxtech.videoplayer.pro" to "MX Player Pro", "is.xyz.mpv" to "mpv", "com.brouken.player" to "Just Player")
    fun installedPlayers(ctx: Context) = knownPlayers.filter { runCatching { ctx.packageManager.getPackageInfo(it.first, 0) }.isSuccess }
}

/** Opens detail pages as their own activity so the list underneath keeps its state and focus. */
object Open {
    private fun go(ctx: Context, type: String, id: Long) =
        ctx.startActivity(Intent(ctx, com.kivora.tv.ui.DetailActivity::class.java).putExtra("t", type).putExtra("id", id))
    fun movie(ctx: Context, id: Long) = go(ctx, "movie", id)
    fun show(ctx: Context, id: Long) = go(ctx, "show", id)
    fun multiView(ctx: Context) = go(ctx, "multi", 0)
}
