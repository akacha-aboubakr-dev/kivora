package com.kivora.tv.player

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.domain.CatchupUrl
import com.kivora.tv.domain.Classifier
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.screens.Actions
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import kotlinx.coroutines.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    enum class Overlay { None, Info, Controls, Channels, Settings, NextUp }

    private val repo get() = ServiceLocator.repo
    private val prefs get() = ServiceLocator.prefs
    private lateinit var player: ExoPlayer

    // ---- UI state
    private var overlay by mutableStateOf(Overlay.None)
    private var type by mutableStateOf("live")
    private var title by mutableStateOf("")
    private var channel by mutableStateOf<ChannelEntity?>(null)
    private var nowProg by mutableStateOf<EpgEntity?>(null)
    private var nextProg by mutableStateOf<EpgEntity?>(null)
    private var buffering by mutableStateOf(true)
    private var error by mutableStateOf<String?>(null)
    private var aspect by mutableIntStateOf(0)
    private var isPlaying by mutableStateOf(true)
    private var position by mutableLongStateOf(0)
    private var duration by mutableLongStateOf(0)
    private var numberEntry by mutableStateOf("")
    private var pinFor by mutableStateOf<ChannelEntity?>(null)
    private var inPip by mutableStateOf(false)
    private var skipIntroVisible by mutableStateOf(false)
    private var nextEpisode by mutableStateOf<EpisodeEntity?>(null)
    private var sleepAt = 0L
    private var settingsPage by mutableStateOf("root")
    private var isFav by mutableStateOf(false)
    private var catchupRange: Pair<Long, Long>? = null

    // ---- playback bookkeeping
    private var scopeCat = 0L
    private var currentUrl = ""
    private var epgTryAt = 0L
    private var retries = 0
    private var triedAlt = false
    private var progressKey = ""; private var progressParent = ""; private var progressKind = Kind.MOVIE
    private var episodes: List<EpisodeEntity> = emptyList()
    private var episodeIndex = -1
    private var series: SeriesEntity? = null
    private val unlocked = HashSet<Long>()
    private var hideJob: Job? = null
    private var numberJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player = PlayerFactory.create(this)
        aspect = prefs.aspect.value
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { error = null; retries = 0 }
                if (state == Player.STATE_ENDED) onEnded()
            }
            override fun onIsPlayingChanged(p: Boolean) { isPlaying = p }
            override fun onPlayerError(e: PlaybackException) = handleError(e)
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (overlay != Overlay.None && overlay != Overlay.Info) overlay = Overlay.None else if (overlay == Overlay.Info && type == "live") overlay = Overlay.None else finish() }
        })
        setContent {
            KivoraTheme { PlayerRoot() }
        }
        lifecycleScope.launch { start(intent) }
        lifecycleScope.launch { while (true) { delay(500); tick() } }
        lifecycleScope.launch { while (true) { delay(10_000); saveProgress() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent); setIntent(intent)
        lifecycleScope.launch { saveProgress(); start(intent) }
    }

    // ================================================================================ start
    private suspend fun start(i: android.content.Intent) {
        type = i.getStringExtra("type") ?: "live"
        val id = i.getLongExtra("id", 0); val startMs = i.getLongExtra("startMs", 0)
        title = i.getStringExtra("title") ?: ""
        scopeCat = i.getLongExtra("scope", 0)
        catchupRange = null; series = null; episodes = emptyList(); episodeIndex = -1; nextEpisode = null
        when (type) {
            "live" -> repo.channel(id)?.let { zapTo(it, first = true) } ?: finish()
            "catchup" -> {
                val ch = repo.channel(id) ?: return finish()
                val cs = i.getLongExtra("cs", 0); val ce = i.getLongExtra("ce", 0)
                channel = ch; catchupRange = cs to ce
                load(CatchupUrl.build(ch.catchupSource, ch.url, cs, ce, prefs.catchupOffsetH.value), 0)
                overlay = Overlay.Controls; scheduleHide()
            }
            "movie" -> {
                val m = repo.vod(id) ?: return finish()
                title = m.name; progressKey = m.key; progressKind = Kind.MOVIE; progressParent = ""
                load(m.url, startMs); overlay = Overlay.Controls; scheduleHide()
            }
            "episode" -> {
                val e = repo.episode(id) ?: return finish()
                val s = ServiceLocator.db.series().get(e.seriesId); series = s
                episodes = ServiceLocator.db.series().episodesList(e.seriesId); episodeIndex = episodes.indexOfFirst { it.id == e.id }
                playEpisode(e, startMs)
            }
            "file" -> { title = i.getStringExtra("title") ?: ""; progressKey = ""; load(i.getStringExtra("url") ?: return finish(), 0); overlay = Overlay.Controls; scheduleHide() }
        }
    }

    private fun playEpisode(e: EpisodeEntity, startMs: Long) {
        title = "${series?.name ?: ""} · S${e.season}E${e.episode}"
        progressKey = e.key; progressKind = Kind.SERIES; progressParent = series?.key ?: ""
        nextEpisode = null
        lifecycleScope.launch {
            val p = repo.progress(e.key)
            load(e.url, if (startMs > 0) startMs else (p?.takeIf { !it.watched }?.positionMs ?: 0))
            overlay = Overlay.Controls; scheduleHide()
            val skip = prefs.skipIntroSec.value
            if (skip > 0 && startMs == 0L) { skipIntroVisible = true; delay(10_000); skipIntroVisible = false }
        }
    }

    private fun load(rawUrl: String, startMs: Long) {
        val url = if (type == "live") PlayerFactory.preferred(rawUrl) else rawUrl
        currentUrl = url; error = null; retries = 0; triedAlt = false
        player.setMediaItem(PlayerFactory.mediaItem(url), if (startMs > 0) startMs else C.TIME_UNSET)
        player.prepare(); player.playWhenReady = true
    }

    private fun zapTo(ch: ChannelEntity, first: Boolean = false) {
        if (ch.locked && prefs.pin.value.isNotBlank() && ch.id !in unlocked) { pinFor = ch; return }
        channel = ch; type = "live"; title = ch.displayName; scopeCat = scopeCat.takeIf { it > 0 } ?: ch.categoryId
        progressKey = ""; nowProg = null; nextProg = null
        prefs.lastChannel.value = ch.id; prefs.lastChannelKey.value = ch.key
        lifecycleScope.launch { repo.saveProgress(Kind.LIVE, ch.key, "", 0, 0); isFav = ch.key in (ServiceLocator.db.user().favoritesOf(repo.profileId).map { it.itemKey }) }
        load(ch.url, 0)
        showInfo()
        lifecycleScope.launch {
            val (n, x) = repo.nowNext(ch); nowProg = n; nextProg = x
        }
    }

    private fun zap(next: Boolean) = lifecycleScope.launch {
        val cur = channel ?: return@launch
        repo.neighbour(cur, next, scopeCat.takeIf { it > 0 } ?: cur.categoryId)?.let { zapTo(it) }
    }

    // ================================================================================ errors
    private fun handleError(e: PlaybackException) {
        if (type == "live" || type == "catchup") {
            if (retries < 2) { retries++; lifecycleScope.launch { delay(1500L * retries); player.prepare(); player.playWhenReady = true }; return }
            if (!triedAlt) { PlayerFactory.alternate(currentUrl)?.let { triedAlt = true; retries = 0; currentUrl = it; player.setMediaItem(PlayerFactory.mediaItem(it)); player.prepare(); player.playWhenReady = true; return } }
        }
        error = e.errorCodeName
    }

    private fun onEnded() {
        saveNow(true)
        if (type == "episode" && prefs.autoplayNext.value && episodeIndex in episodes.indices && episodeIndex + 1 < episodes.size) {
            nextEpisode = episodes[episodeIndex + 1]; overlay = Overlay.NextUp
        } else if (type != "live") finish()
    }

    // ================================================================================= misc
    private fun tick() {
        if (isFinishing) return
        position = player.currentPosition; duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) finish()
        if (type == "live") {
            val n = nowProg
            val t = System.currentTimeMillis()
            // Re-query the guide only when the programme ended, and at most every 20 s when there is none (was every 500 ms).
            if ((n != null && t >= n.end || n == null && nextProg == null) && t - epgTryAt > 20_000) {
                epgTryAt = t
                channel?.let { ch -> lifecycleScope.launch { val (a, b) = repo.nowNext(ch); nowProg = a; nextProg = b } }
            }
        }
    }

    private fun showInfo() { overlay = if (type == "live") Overlay.Info else Overlay.Controls; scheduleHide() }
    private fun scheduleHide() {
        hideJob?.cancel()
        hideJob = lifecycleScope.launch { delay(if (overlay == Overlay.Controls && !isPlaying) 60_000 else 5000); if (overlay == Overlay.Info || overlay == Overlay.Controls) overlay = Overlay.None }
    }

    private fun saveProgress() = saveNow(false)
    private fun saveNow(finished: Boolean) {
        if (progressKey.isBlank() || type == "live") return
        val pos = if (finished) duration else player.currentPosition; val dur = duration
        if (dur <= 0 && !finished) return
        val k = progressKind; val key = progressKey; val parent = progressParent
        ServiceLocator.appScope.launch { repo.saveProgress(k, key, parent, pos, dur) }
    }

    private fun seekBy(deltaMs: Long) {
        if (player.isCurrentMediaItemLive && player.isCurrentMediaItemDynamic && !player.isCurrentMediaItemSeekable) return
        val t = (player.currentPosition + deltaMs).coerceAtLeast(0).let { if (duration > 0) it.coerceAtMost(duration - 1000) else it }
        player.seekTo(t); showInfoOrControls()
    }
    private fun showInfoOrControls() { overlay = Overlay.Controls; scheduleHide() }

    // ==================================================================================== keys
    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        val handledOverlay = overlay == Overlay.Channels || overlay == Overlay.Settings || overlay == Overlay.NextUp || pinFor != null
        if (handledOverlay) return super.dispatchKeyEvent(ev)
        if (ev.action != KeyEvent.ACTION_DOWN) return if (ev.keyCode == KeyEvent.KEYCODE_BACK) super.dispatchKeyEvent(ev) else true
        val live = type == "live"
        val k = ev.keyCode
        when (k) {
            KeyEvent.KEYCODE_BACK -> return super.dispatchKeyEvent(ev)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> if (live) zap(true) else { overlay = Overlay.Controls; scheduleHide() }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (live) zap(false) else openSettings()
            KeyEvent.KEYCODE_DPAD_LEFT -> if (live) { overlay = Overlay.Channels } else { seekBy(-10_000L * (1 + ev.repeatCount.coerceAtMost(6))) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (live) openSettings() else seekBy(10_000L * (1 + ev.repeatCount.coerceAtMost(6)))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (live) { if (overlay == Overlay.Info) overlay = Overlay.Channels else showInfo() } else { togglePlay(); showInfoOrControls() }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_SETTINGS -> openSettings()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePlay(); showInfoOrControls() }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seekBy(30_000)
            KeyEvent.KEYCODE_MEDIA_REWIND -> seekBy(-30_000)
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (live) zap(true) else nextEpisodeNow()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (live) zap(false) else seekBy(-player.currentPosition)
            KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_MEDIA_RECORD -> recordNow()
            KeyEvent.KEYCODE_PROG_GREEN -> toggleFavorite()
            KeyEvent.KEYCODE_PROG_YELLOW -> { settingsPage = "audio"; overlay = Overlay.Settings }
            KeyEvent.KEYCODE_PROG_BLUE -> cycleAspect()
            KeyEvent.KEYCODE_GUIDE -> overlay = Overlay.Channels
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (live) numberKey(k - KeyEvent.KEYCODE_0)
            else -> return super.dispatchKeyEvent(ev)
        }
        return true
    }

    private fun numberKey(d: Int) {
        numberEntry = (numberEntry + d).takeLast(4)
        numberJob?.cancel()
        numberJob = lifecycleScope.launch {
            delay(1800)
            numberEntry.toIntOrNull()?.let { n -> repo.channelByNumber(n)?.let { zapTo(it) } }
            numberEntry = ""
        }
    }

    private fun togglePlay() { if (player.isPlaying) player.pause() else player.play() }
    private fun nextEpisodeNow() { if (episodeIndex + 1 < episodes.size) { saveNow(false); episodeIndex++; playEpisode(episodes[episodeIndex], 0) } }
    private fun openSettings() { settingsPage = "root"; overlay = Overlay.Settings }
    private fun cycleAspect() { aspect = (aspect + 1) % 5; prefs.aspect.value = aspect }
    private fun toggleFavorite() { val ch = channel ?: return; lifecycleScope.launch { isFav = !isFav; repo.toggleFavorite(Kind.LIVE, ch.key, isFav) } }
    private fun recordNow() {
        val ch = channel ?: return
        lifecycleScope.launch {
            val p = nowProg ?: EpgEntity(epgId = ch.epgId, start = System.currentTimeMillis(), end = System.currentTimeMillis() + 3_600_000, title = ch.displayName)
            Actions.record(this@PlayerActivity, ch, p)
            android.widget.Toast.makeText(this@PlayerActivity, getString(R.string.recording_scheduled), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // ===================================================================================== PiP
    override fun onUserLeaveHint() { enterPip() }
    private fun enterPip() {
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        if (!player.isPlaying) return
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode; if (isInPictureInPictureMode) overlay = Overlay.None
    }

    override fun onStop() { saveNow(false); if (!isInPictureInPictureMode) player.pause(); super.onStop() }
    override fun onStart() { super.onStart(); if (!player.isPlaying && !isInPictureInPictureMode) player.play() }
    override fun onDestroy() { saveNow(false); player.release(); super.onDestroy() }

    // ================================================================================== tracks
    data class TrackOpt(val label: String, val selected: Boolean, val apply: () -> Unit)

    private fun trackOptions(trackType: Int): List<TrackOpt> {
        val out = ArrayList<TrackOpt>()
        val groups = player.currentTracks.groups.filter { it.type == trackType }
        val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(trackType)
        if (trackType == C.TRACK_TYPE_TEXT) out += TrackOpt(getString(R.string.off), disabled || groups.none { it.isSelected }) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
        groups.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val label = when (trackType) {
                    C.TRACK_TYPE_VIDEO -> "${f.height}p" + (if (f.frameRate > 0) " ${f.frameRate.toInt()}fps" else "") + " · ${f.bitrate / 1000} kbps"
                    else -> listOfNotNull(f.label, f.language?.let { java.util.Locale(it).displayLanguage }, f.channelCount.takeIf { it > 0 && trackType == C.TRACK_TYPE_AUDIO }?.let { "${it}ch" }, f.codecs?.substringBefore('.')?.takeIf { trackType == C.TRACK_TYPE_AUDIO }).distinct().joinToString(" · ").ifBlank { "Track ${i + 1}" }
                }
                out += TrackOpt(label, g.isTrackSelected(i) && !disabled) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(trackType, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                }
            }
        }
        if (trackType == C.TRACK_TYPE_VIDEO) out.add(0, TrackOpt(getString(R.string.auto), player.trackSelectionParameters.overrides.keys.none { it.type == C.TRACK_TYPE_VIDEO }) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
        })
        return out
    }

    // ===================================================================================== UI
    @Composable
    private fun PlayerRoot() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val ratio = when (aspect) { 3 -> 16f / 9f; 4 -> 4f / 3f; else -> 0f }
            val modifier = if (ratio > 0) Modifier.align(Alignment.Center).aspectRatio(ratio) else Modifier.fillMaxSize()
            AndroidView(factory = { ctx -> PlayerView(ctx).apply { useController = false; this.player = this@PlayerActivity.player; setKeepContentOnPlayerReset(true); setShutterBackgroundColor(android.graphics.Color.BLACK) } },
                update = { v -> v.resizeMode = when (aspect) { 1, 3, 4 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; 2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT } }, modifier = modifier)

            if (buffering && error == null) Spinner(Modifier.align(Alignment.Center).size(44.dp))
            if (inPip) return@Box

            AnimatedVisibility(overlay == Overlay.Info, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) { InfoBanner() }
            AnimatedVisibility(overlay == Overlay.Controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) { VodControls() }
            AnimatedVisibility(overlay == Overlay.Channels, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart)) { ChannelPanel() }
            AnimatedVisibility(overlay == Overlay.Settings, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterEnd)) { SettingsPanel() }

            if (numberEntry.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(32.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xCC000000)).padding(horizontal = 20.dp, vertical = 10.dp)) { Txt(numberEntry, ZType.Hero) }
            if (skipIntroVisible) Box(Modifier.align(Alignment.BottomEnd).padding(48.dp)) { ZButton(stringResource(R.string.skip_intro_btn), { player.seekTo(prefs.skipIntroSec.value * 1000L); skipIntroVisible = false }, icon = Icons.Outlined.SkipNext) }
            error?.let { ErrorCard(it) }
            if (overlay == Overlay.NextUp) nextEpisode?.let { NextUpCard(it) }
            pinFor?.let { c -> PinDialog(stringResource(R.string.enter_pin), { pinFor = null }) { pin -> if (repo.checkPin(pin)) { unlocked += c.id; pinFor = null; zapTo(c); true } else false } }
        }
    }

    @Composable
    private fun BoxScope.ErrorCard(msg: String) {
        Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color(0xEE15141D)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(R.string.playback_error), ZType.Title); Txt(msg, ZType.Small)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val fr = remember { FocusRequester() }
                ZButton(stringResource(R.string.retry), { error = null; retries = 0; player.prepare(); player.playWhenReady = true }, Modifier.focusRequester(fr), primary = true)
                if (type == "live") ZButton(stringResource(R.string.next_channel), { error = null; zap(true) })
                ZButton(stringResource(R.string.close), { finish() })
                LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
            }
        }
    }

    @Composable
    private fun InfoBanner() {
        val ch = channel
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE0C0B11)))).padding(start = 48.dp, end = 48.dp, top = 56.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(ch?.logo, ch?.displayName ?: "", 72.dp)
            Column(Modifier.padding(start = 18.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if ((ch?.number ?: 0) > 0) Txt(ch!!.number.toString(), ZType.Title, color = Zc.Coral)
                    Txt(ch?.displayName ?: title, ZType.Title, maxLines = 1)
                    ch?.let { if (it.quality > 0) Badge(Classifier.qualityLabel(it.quality), Zc.Faint) }
                    if (isFav) androidx.tv.material3.Icon(Icons.Outlined.Favorite, null, Modifier.size(18.dp), tint = Zc.Coral)
                }
                val n = nowProg
                if (n != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(Fmt.time(n.start), ZType.Small); Box(Modifier.width(260.dp)) { Progress((System.currentTimeMillis() - n.start).toFloat() / (n.end - n.start).coerceAtLeast(1)) }; Txt(Fmt.time(n.end), ZType.Small)
                    }
                    Txt(n.title, ZType.Body, maxLines = 1)
                    nextProg?.let { Txt(stringResource(R.string.next_prog, Fmt.time(it.start), it.title), ZType.Small, maxLines = 1) }
                } else Txt(stringResource(R.string.no_epg), ZType.Small)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt(Fmt.time(System.currentTimeMillis()), ZType.Title)
                Txt("●  ${stringResource(R.string.key_red)}   ●  ${stringResource(R.string.key_green)}   ●  ${stringResource(R.string.key_yellow)}   ●  ${stringResource(R.string.key_blue)}", ZType.Small)
            }
        }
    }

    @Composable
    private fun VodControls() {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF00C0B11)))).padding(horizontal = 56.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(title, ZType.Title, maxLines = 1)
            if (type == "catchup") catchupRange?.let { Txt(Fmt.day(it.first) + "  " + Fmt.time(it.first) + " – " + Fmt.time(it.second), ZType.Small) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.tv.material3.Icon(if (isPlaying) Icons.Outlined.PauseCircle else Icons.Outlined.PlayCircle, null, Modifier.size(34.dp), tint = Zc.Coral)
                Txt(Fmt.duration(position), ZType.Label)
                Box(Modifier.weight(1f)) { Progress(if (duration > 0) position.toFloat() / duration else 0f, height = 5.dp) }
                Txt(Fmt.duration(duration), ZType.Label)
            }
            Txt(stringResource(R.string.vod_hint), ZType.Small)
        }
    }

    @Composable
    private fun ChannelPanel() {
        val cat = scopeCat.takeIf { it > 0 } ?: channel?.categoryId ?: 0
        val flow = remember(cat) { repo.channels(cat).cachedIn(lifecycleScope) }
        val items = flow.collectAsLazyPagingItems()
        val state = rememberLazyListState()
        val fr = remember { FocusRequester() }
        var cats by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
        var catMenu by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { cats = ServiceLocator.db.categories().get(cat)?.let { listOf(it) } ?: emptyList() }
        val allCats by repo.categories(Kind.LIVE).collectAsState(emptyList())
        Column(Modifier.fillMaxHeight().width(380.dp).background(Brush.horizontalGradient(listOf(Color(0xF015141D), Color(0xE015141D), Color.Transparent))).padding(start = 24.dp, top = 24.dp, end = 40.dp, bottom = 24.dp)) {
            ListRow(false, { catMenu = true }) { Txt(allCats.firstOrNull { it.id == cat }?.name ?: stringResource(R.string.nav_live), ZType.Section, Modifier.weight(1f), maxLines = 1); Txt("▾", ZType.Body) }
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 6.dp)) {
                items(items.itemCount, key = { items.peek(it)?.id ?: -it.toLong() }) { i ->
                    val c = items[i]
                    if (c != null) ListRow(c.id == channel?.id, { overlay = Overlay.None; zapTo(c) }, if (c.id == channel?.id) Modifier.focusRequester(fr) else Modifier) {
                        ChannelLogo(c.logo, c.displayName, 34.dp); Txt(c.displayName, ZType.Body, Modifier.padding(start = 10.dp).weight(1f), maxLines = 1)
                        if (c.locked) Txt("🔒", ZType.Small)
                    }
                }
            }
        }
        LaunchedEffect(items.itemCount) { if (items.itemCount > 0) { val idx = (0 until items.itemCount).firstOrNull { items.peek(it)?.id == channel?.id }; if (idx != null) state.scrollToItem(idx); runCatching { fr.requestFocus() } } }
        if (catMenu) ActionMenu(stringResource(R.string.categories), allCats.map { c -> c.name to { scopeCat = c.id } }) { catMenu = false }
    }

    @Composable
    private fun SettingsPanel() {
        val fr = remember { FocusRequester() }
        Column(Modifier.fillMaxHeight().width(380.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xE015141D), Color(0xF015141D)))).padding(start = 40.dp, top = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(stringResource(R.string.settings_title), ZType.Title, Modifier.padding(bottom = 8.dp))
            val rows: List<Triple<String, Boolean, () -> Unit>> = when (settingsPage) {
                "audio" -> trackOptions(C.TRACK_TYPE_AUDIO).map { Triple(it.label, it.selected) { it.apply(); overlay = Overlay.None } }
                "text" -> trackOptions(C.TRACK_TYPE_TEXT).map { Triple(it.label, it.selected) { it.apply(); overlay = Overlay.None } }
                "video" -> trackOptions(C.TRACK_TYPE_VIDEO).map { Triple(it.label, it.selected) { it.apply(); overlay = Overlay.None } }
                "aspect" -> listOf(R.string.aspect_fit, R.string.aspect_fill, R.string.aspect_zoom, -16, -4).mapIndexed { i, r -> Triple(if (r > 0) getString(r) else if (r == -16) "16:9" else "4:3", aspect == i) { aspect = i; prefs.aspect.value = i; overlay = Overlay.None } }
                "speed" -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { s -> Triple("${s}x", player.playbackParameters.speed == s) { player.setPlaybackSpeed(s); overlay = Overlay.None } }
                "sleep" -> listOf(0, 15, 30, 60, 90, 120).map { m -> Triple(if (m == 0) getString(R.string.off) else "$m min", false) { sleepAt = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L; overlay = Overlay.None } }
                else -> buildList {
                    add(Triple(stringResource(R.string.audio), false) { settingsPage = "audio" })
                    add(Triple(stringResource(R.string.subtitles), false) { settingsPage = "text" })
                    add(Triple(stringResource(R.string.quality), false) { settingsPage = "video" })
                    add(Triple(stringResource(R.string.aspect), false) { settingsPage = "aspect" })
                    if (type != "live") add(Triple(stringResource(R.string.speed), false) { settingsPage = "speed" })
                    add(Triple(stringResource(R.string.sleep_timer), false) { settingsPage = "sleep" })
                    add(Triple(stringResource(R.string.pip), false) { overlay = Overlay.None; enterPip() })
                    if (type == "live") {
                        add(Triple(stringResource(if (isFav) R.string.remove_favorite else R.string.add_favorite), false) { toggleFavorite(); overlay = Overlay.None })
                        add(Triple(stringResource(R.string.record), false) { recordNow(); overlay = Overlay.None })
                        add(Triple(stringResource(R.string.add_to_multiview), false) { channel?.let { c -> if (c.id !in com.kivora.tv.ui.screens.MultiViewState.ids && com.kivora.tv.ui.screens.MultiViewState.ids.size < 4) com.kivora.tv.ui.screens.MultiViewState.ids.add(c.id) }; overlay = Overlay.None })
                    }
                    add(Triple(stringResource(R.string.open_external), false) { openExternal() })
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(rows.size) { i ->
                    val (label, sel, act) = rows[i]
                    ListRow(sel, act, if (i == 0) Modifier.focusRequester(fr) else Modifier) { Txt(label, ZType.Body, Modifier.weight(1f), maxLines = 1); if (sel) Txt("✓", ZType.Label, color = Zc.Coral) }
                }
            }
        }
        LaunchedEffect(settingsPage) { runCatching { fr.requestFocus() } }
    }

    @Composable
    private fun BoxScope.NextUpCard(e: EpisodeEntity) {
        var left by remember { mutableIntStateOf(8) }
        val fr = remember { FocusRequester() }
        LaunchedEffect(e.id) { while (left > 0) { delay(1000); left-- }; nextEpisodeNow(); overlay = Overlay.None }
        Column(Modifier.align(Alignment.BottomEnd).padding(48.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xEE15141D)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt(stringResource(R.string.next_episode_in, left), ZType.Section); Txt("S${e.season}E${e.episode} · ${e.title}", ZType.BodyDim, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton(stringResource(R.string.play), { nextEpisodeNow(); overlay = Overlay.None }, Modifier.focusRequester(fr), primary = true)
                ZButton(stringResource(R.string.cancel), { overlay = Overlay.None; finish() })
            }
        }
        LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    }

    private fun openExternal() {
        val pkg = Launcher0.firstInstalled(this) ?: return
        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(currentUrl), "video/*").setPackage(pkg))
        finish()
    }
}

private object Launcher0 { fun firstInstalled(ctx: android.content.Context) = com.kivora.tv.util.Launcher.installedPlayers(ctx).firstOrNull()?.first }
