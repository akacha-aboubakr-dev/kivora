package com.kivora.tv.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.player.RecordingService
import com.kivora.tv.ui.Routes
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import com.kivora.tv.work.Reminders
import com.kivora.tv.work.UpdateWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class Section(val label: Int, val icon: ImageVector) {
    Sources(R.string.set_sources, Icons.Outlined.Dns), Playback(R.string.set_playback, Icons.Outlined.PlayCircle),
    Guide(R.string.set_guide, Icons.Outlined.CalendarMonth), Library(R.string.set_library, Icons.Outlined.VideoLibrary),
    Parental(R.string.set_parental, Icons.Outlined.Lock), Profiles(R.string.set_profiles, Icons.Outlined.People),
    Recordings(R.string.set_recordings, Icons.Outlined.FiberManualRecord), Backup(R.string.set_backup, Icons.Outlined.Backup),
    Interface(R.string.set_interface, Icons.Outlined.Palette), System(R.string.set_system, Icons.Outlined.Tune), About(R.string.set_about, Icons.Outlined.Info),
}

@Composable
fun SettingsScreen(nav: NavController) {
    var section by remember { mutableStateOf(Section.Sources) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(250.dp).fillMaxHeight().background(Zc.Surface).padding(vertical = 24.dp, horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { Txt(stringResource(R.string.nav_settings), ZType.Title, Modifier.padding(start = 12.dp, bottom = 12.dp)) }
            items(Section.entries) { s ->
                ListRow(section == s, { section = s }, onFocus = { section = s }) {
                    androidx.tv.material3.Icon(s.icon, null, Modifier.size(18.dp), tint = if (section == s) Zc.Coral else Zc.Dim)
                    Txt(stringResource(s.label), ZType.Body, Modifier.padding(start = 10.dp), color = if (section == s) Color0 else Zc.Dim)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 32.dp, vertical = 24.dp)) {
            when (section) {
                Section.Sources -> SourcesPanel(nav)
                Section.Playback -> PlaybackPanel()
                Section.Guide -> GuidePanel()
                Section.Library -> LibraryPanel()
                Section.Parental -> ParentalPanel()
                Section.Profiles -> ProfilesPanel()
                Section.Recordings -> RecordingsPanel()
                Section.Backup -> BackupPanel()
                Section.Interface -> InterfacePanel()
                Section.System -> SystemPanel()
                Section.About -> AboutPanel()
            }
        }
    }
}

private val Color0 = androidx.compose.ui.graphics.Color.White

// ---------------------------------------------------------------------------------- building blocks

@Composable
private fun Panel(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { Txt(title, ZType.Title, Modifier.padding(bottom = 10.dp)) }
        content()
    }
}

@Composable
private fun Row2(label: String, value: String, desc: String? = null, onClick: () -> Unit) {
    ListRow(false, onClick) {
        Column(Modifier.weight(1f)) { Txt(label, ZType.Body); if (desc != null) Txt(desc, ZType.Small) }
        Txt(value, ZType.BodyDim, color = Zc.Coral)
    }
}

@Composable
private fun Toggle(label: String, state: com.kivora.tv.util.Prefs.Bool, desc: String? = null, onChange: (Boolean) -> Unit = {}) {
    val on by state.flow.collectAsStateWithLifecycle(state.value)
    Row2(label, stringResource(if (on) R.string.on else R.string.off), desc) { state.value = !on; onChange(!on) }
}

@Composable
private fun <T> Choice(label: String, current: T, options: List<Pair<T, String>>, desc: String? = null, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row2(label, options.firstOrNull { it.first == current }?.second ?: current.toString(), desc) { open = true }
    if (open) ActionMenu(label, options.map { (v, l) -> l to { onSelect(v) } }) { open = false }
}

// ------------------------------------------------------------------------------------------ panels

@Composable
private fun SourcesPanel(nav: NavController) {
    val repo = ServiceLocator.repo
    val scope = rememberCoroutineScope()
    val list by repo.playlists.collectAsStateWithLifecycle(emptyList())
    val prog by repo.importState.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<PlaylistEntity?>(null) }
    var editing by remember { mutableStateOf<PlaylistEntity?>(null) }
    var confirmDelete by remember { mutableStateOf<PlaylistEntity?>(null) }
    Panel(stringResource(R.string.set_sources)) {
        items(list, key = { it.id }) { p ->
            ListRow(false, { menu = p }) {
                Column(Modifier.weight(1f)) {
                    Txt(p.name + if (!p.enabled) "  (off)" else "", ZType.Label, maxLines = 1)
                    Txt(listOfNotNull(p.type.name, if (p.lastUpdated > 0) Fmt.dateTime(p.lastUpdated) else null, p.expiry.takeIf { it > 0 }?.let { stringResource(R.string.expires, Fmt.day(it)) }, p.maxConnections.takeIf { it > 0 }?.let { "$it conn." }).joinToString("  ·  "), ZType.Small)
                    if (p.status.startsWith("ERROR")) Txt(p.status, ZType.Small, color = Zc.Coral, maxLines = 2)
                }
                if (prog?.playlistId == p.id && prog?.done == false) Txt(prog?.stage ?: "", ZType.Small, color = Zc.Coral)
            }
        }
        item { Spacer(Modifier.height(6.dp)); ZButton(stringResource(R.string.add_source), { nav.navigate(Routes.Setup) }, primary = true, icon = Icons.Outlined.Add) }
    }
    menu?.let { p ->
        ActionMenu(p.name, listOf(
            stringResource(R.string.refresh) to { repo.refresh(p.id) },
            stringResource(R.string.edit) to { editing = p },
            stringResource(if (p.enabled) R.string.disable else R.string.enable) to { scope.launch { repo.updatePlaylist(p.copy(enabled = !p.enabled)) } },
            stringResource(R.string.delete) to { confirmDelete = p },
        )) { menu = null }
    }
    editing?.let { p -> PlaylistEditor(p) { editing = null } }
    confirmDelete?.let { p ->
        ZDialog(stringResource(R.string.delete) + " " + p.name + "?", { confirmDelete = null }, 400.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton(stringResource(R.string.delete), { scope.launch { repo.deletePlaylist(p.id) }; confirmDelete = null }, primary = true)
                ZButton(stringResource(R.string.cancel), { confirmDelete = null })
            }
        }
    }
}

@Composable
private fun PlaylistEditor(p: PlaylistEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(p.name) }; var url by remember { mutableStateOf(p.url) }
    var user by remember { mutableStateOf(p.username) }; var pass by remember { mutableStateOf(p.password) }
    var epg by remember { mutableStateOf(p.epgUrl) }; var ua by remember { mutableStateOf(p.userAgent) }
    ZDialog(stringResource(R.string.edit), onDismiss, 560.dp) {
        ZField(stringResource(R.string.field_name), name, { name = it })
        ZField("URL", url, { url = it }, keyboard = KeyboardType.Uri)
        if (p.type == SourceType.XTREAM) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZField(stringResource(R.string.field_user), user, { user = it }, Modifier.weight(1f)); ZField(stringResource(R.string.field_pass), pass, { pass = it }, Modifier.weight(1f), password = true)
        }
        ZField(stringResource(R.string.field_epg), epg, { epg = it }, keyboard = KeyboardType.Uri)
        ZField("User-Agent", ua, { ua = it })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZButton("OK", { scope.launch { ServiceLocator.repo.updatePlaylist(p.copy(name = name, url = url.trim(), username = user.trim(), password = pass.trim(), epgUrl = epg.trim(), userAgent = ua.trim())) }; onDismiss() }, primary = true)
            ZButton(stringResource(R.string.cancel), onDismiss)
        }
    }
}

@Composable
private fun PlaybackPanel() {
    val ctx = LocalContext.current
    val p = ServiceLocator.prefs
    val installed = remember { Launcher.installedPlayers(ctx) }
    val player by p.player.flow.collectAsStateWithLifecycle(p.player.value)
    val buffer by p.bufferSec.flow.collectAsStateWithLifecycle(p.bufferSec.value)
    val aspect by p.aspect.flow.collectAsStateWithLifecycle(p.aspect.value)
    val fmt by p.liveFormat.flow.collectAsStateWithLifecycle(p.liveFormat.value)
    val tsMin by p.timeshiftMin.flow.collectAsStateWithLifecycle(p.timeshiftMin.value)
    val skip by p.skipIntroSec.flow.collectAsStateWithLifecycle(p.skipIntroSec.value)
    Panel(stringResource(R.string.set_playback)) {
        item { Choice(stringResource(R.string.player), player, listOf("internal" to stringResource(R.string.internal_player)) + installed, null) { p.player.value = it } }
        item { Choice(stringResource(R.string.buffer), buffer, listOf(5, 10, 20, 40, 60).map { it to "$it s" }, stringResource(R.string.buffer_desc)) { p.bufferSec.value = it } }
        item { Choice(stringResource(R.string.aspect), aspect, listOf(0 to stringResource(R.string.aspect_fit), 1 to stringResource(R.string.aspect_fill), 2 to stringResource(R.string.aspect_zoom), 3 to "16:9", 4 to "4:3")) { p.aspect.value = it } }
        item { Choice(stringResource(R.string.live_format), fmt, listOf("m3u8" to "HLS (m3u8)", "ts" to "MPEG-TS"), stringResource(R.string.live_format_desc)) { p.liveFormat.value = it } }
        item { Toggle(stringResource(R.string.hw_decoder), p.hwDecoder) }
        item { Toggle(stringResource(R.string.timeshift), p.timeshift, stringResource(R.string.timeshift_desc)) }
        item { Choice(stringResource(R.string.timeshift_len), tsMin, listOf(5, 10, 20, 30, 60).map { it to "$it min" }, stringResource(R.string.timeshift_len_desc)) { p.timeshiftMin.value = it } }
        item { Toggle(stringResource(R.string.autoplay_next), p.autoplayNext) }
        item { Choice(stringResource(R.string.skip_intro), skip, listOf(0 to stringResource(R.string.off), 30 to "30 s", 60 to "60 s", 90 to "90 s")) { p.skipIntroSec.value = it } }
        item { Toggle(stringResource(R.string.start_last), p.startOnLast, stringResource(R.string.start_last_desc)) }
    }
}

@Composable
private fun GuidePanel() {
    val p = ServiceLocator.prefs
    val repo = ServiceLocator.repo
    val off by p.epgOffsetMin.flow.collectAsStateWithLifecycle(p.epgOffsetMin.value)
    val days by p.epgDays.flow.collectAsStateWithLifecycle(p.epgDays.value)
    val cu by p.catchupOffsetH.flow.collectAsStateWithLifecycle(p.catchupOffsetH.value)
    val busy by repo.epgBusy.collectAsStateWithLifecycle()
    Panel(stringResource(R.string.set_guide)) {
        item { Choice(stringResource(R.string.epg_offset), off, (-12..12).map { it * 60 }.map { it to (if (it > 0) "+" else "") + "${it / 60} h" }, stringResource(R.string.epg_offset_desc)) { p.epgOffsetMin.value = it } }
        item { Choice(stringResource(R.string.epg_days), days, listOf(1, 2, 3, 5, 7).map { it to "$it" }) { p.epgDays.value = it } }
        item { Choice(stringResource(R.string.catchup_offset), cu, (-12..12).map { it to (if (it > 0) "+" else "") + "$it h" }, stringResource(R.string.catchup_offset_desc)) { p.catchupOffsetH.value = it } }
        item { Toggle(stringResource(R.string.epg_automatch), p.epgAutoMatch) }
        item { Row2(stringResource(R.string.refresh_epg), if (busy) stringResource(R.string.updating) else "") { if (!busy) repo.refreshEpg() } }
    }
}

@Composable
private fun LibraryPanel() {
    val p = ServiceLocator.prefs
    var manage by remember { mutableStateOf(false) }
    Panel(stringResource(R.string.set_library)) {
        item { Toggle(stringResource(R.string.dedupe), p.dedupe, stringResource(R.string.dedupe_desc)) }
        item { Toggle(stringResource(R.string.hide_adult), p.hideAdult, stringResource(R.string.hide_adult_desc)) }
        item { Toggle(stringResource(R.string.use_tmdb), p.tmdb, stringResource(R.string.use_tmdb_desc)) }
        item { Row2(stringResource(R.string.manage_categories), "›") { manage = true } }
    }
    if (manage) CategoryManager { manage = false }
}

@Composable
private fun CategoryManager(onDismiss: () -> Unit) {
    val repo = ServiceLocator.repo
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(Kind.LIVE) }
    val cats by repo.allCategories(kind).collectAsStateWithLifecycle(emptyList())
    var menuFor by remember { mutableStateOf<Int?>(null) }
    ZDialog(stringResource(R.string.manage_categories), onDismiss, 620.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Kind.entries.forEach { k -> Chip(stringResource(when (k) { Kind.LIVE -> R.string.nav_live; Kind.MOVIE -> R.string.nav_movies; Kind.SERIES -> R.string.nav_series }), kind == k, { kind = k }) }
        }
        LazyColumn(Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(cats.size, key = { cats[it].id }) { i ->
                val c = cats[i]
                ListRow(false, { menuFor = i }) {
                    Txt(c.name, ZType.Body, Modifier.weight(1f), maxLines = 1, color = if (c.hidden) Zc.Faint else Color0)
                    if (c.locked) Txt("🔒", ZType.Small); if (c.hidden) Txt("⊘", ZType.Small, Modifier.padding(start = 6.dp)); Txt("${c.count}", ZType.Small, Modifier.padding(start = 8.dp))
                }
            }
        }
        ZButton(stringResource(R.string.close), onDismiss)
    }
    menuFor?.let { i ->
        val c = cats.getOrNull(i) ?: return@let
        ActionMenu(c.name, listOf(
            stringResource(if (c.hidden) R.string.show else R.string.hide) to { scope.launch { repo.setCategoryHidden(c.id, !c.hidden) } },
            stringResource(if (c.locked) R.string.unlock else R.string.lock) to { scope.launch { repo.setCategoryLocked(c.id, !c.locked) } },
            stringResource(R.string.move_up) to { scope.launch { repo.moveCategory(cats, i, i - 1) } },
            stringResource(R.string.move_down) to { scope.launch { repo.moveCategory(cats, i, i + 1) } },
        )) { menuFor = null }
    }
}

@Composable
private fun ParentalPanel() {
    val p = ServiceLocator.prefs
    val pin by p.pin.flow.collectAsStateWithLifecycle(p.pin.value)
    var edit by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf(false) }
    Panel(stringResource(R.string.set_parental)) {
        item { Row2(stringResource(R.string.pin_code), if (pin.isBlank()) stringResource(R.string.not_set) else "••••", stringResource(R.string.pin_desc)) { if (pin.isBlank()) edit = true else verify = true } }
        item { Toggle(stringResource(R.string.hide_adult), p.hideAdult, stringResource(R.string.hide_adult_desc)) }
        if (pin.isNotBlank()) item { Row2(stringResource(R.string.remove_pin), "") { p.pin.value = "" } }
    }
    if (verify) PinDialog(stringResource(R.string.enter_pin), { verify = false }) { if (it == pin) { edit = true; true } else false }
    if (edit) TextPrompt(stringResource(R.string.new_pin), "", { edit = false }, KeyboardType.NumberPassword) { v -> if (v.length >= 4) p.pin.value = v.filter(Char::isDigit) }
}

@Composable
private fun ProfilesPanel() {
    val repo = ServiceLocator.repo
    val scope = rememberCoroutineScope()
    val list by repo.profiles.collectAsStateWithLifecycle(emptyList())
    val active by repo.profileIdFlow.collectAsStateWithLifecycle(repo.profileId)
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<ProfileEntity?>(null) }
    var pinFor by remember { mutableStateOf<ProfileEntity?>(null) }
    Panel(stringResource(R.string.set_profiles)) {
        items(list, key = { it.id }) { pr ->
            ListRow(pr.id == active, { if (pr.pin.isNotBlank() && pr.id != active) pinFor = pr else repo.prefs.activeProfile.value = pr.id }, onLongClick = { menu = pr }) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(17.dp)).background(androidx.compose.ui.graphics.Color(pr.color)), Alignment.Center) { Txt(pr.name.take(1).uppercase(), ZType.Label) }
                Txt(pr.name + if (pr.kids) "  (kids)" else "", ZType.Body, Modifier.padding(start = 12.dp).weight(1f))
                if (pr.pin.isNotBlank()) Txt("🔒", ZType.Small)
                if (pr.id == active) Txt("✓", ZType.Label, Modifier.padding(start = 8.dp), color = Zc.Coral)
            }
        }
        item { ZButton(stringResource(R.string.add_profile), { adding = true }, icon = Icons.Outlined.Add) }
        item { Txt(stringResource(R.string.profiles_hint), ZType.Small, Modifier.padding(top = 6.dp)) }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }; var pin by remember { mutableStateOf("") }; var kids by remember { mutableStateOf(false) }
        ZDialog(stringResource(R.string.add_profile), { adding = false }, 420.dp) {
            ZField(stringResource(R.string.field_name), name, { name = it }); ZField("PIN (" + stringResource(R.string.optional) + ")", pin, { pin = it.filter(Char::isDigit).take(6) }, password = true, keyboard = KeyboardType.NumberPassword)
            Chip(stringResource(R.string.kids_profile), kids, { kids = !kids })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("OK", { if (name.isNotBlank()) scope.launch { val colors = listOf(0xFFF43F5E, 0xFF14B8A6, 0xFF6D4AFF, 0xFFF59E0B, 0xFF22C55E); repo.addProfile(name.trim(), colors[list.size % colors.size], pin, kids) }; adding = false }, primary = true)
                ZButton(stringResource(R.string.cancel), { adding = false })
            }
        }
    }
    menu?.let { pr -> ActionMenu(pr.name, listOfNotNull(if (list.size > 1) stringResource(R.string.delete) to { scope.launch { repo.deleteProfile(pr.id) }; Unit } else null)) { menu = null } }
    pinFor?.let { pr -> PinDialog(pr.name, { pinFor = null }) { if (it == pr.pin) { repo.prefs.activeProfile.value = pr.id; true } else false } }
}

@Composable
private fun RecordingsPanel() {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val recs by ServiceLocator.db.user().recordings().collectAsStateWithLifecycle(emptyList())
    val reminders by ServiceLocator.db.user().reminders(System.currentTimeMillis()).collectAsStateWithLifecycle(emptyList())
    var menu by remember { mutableStateOf<RecordingEntity?>(null) }
    Panel(stringResource(R.string.set_recordings)) {
        if (recs.isEmpty()) item { Txt(stringResource(R.string.no_recordings), ZType.BodyDim) }
        items(recs, key = { "r${it.id}" }) { r ->
            ListRow(false, { menu = r }) {
                Column(Modifier.weight(1f)) {
                    Txt(r.title, ZType.Label, maxLines = 1)
                    Txt(r.channelName + "  ·  " + Fmt.dateTime(r.startMs) + if (r.bytes > 0) "  ·  " + Fmt.size(r.bytes) else "", ZType.Small, maxLines = 1)
                }
                Txt(r.status, ZType.Small, color = if (r.status == "RECORDING") Zc.Coral else Zc.Dim)
            }
        }
        if (reminders.isNotEmpty()) {
            item { Txt(stringResource(R.string.reminders), ZType.Section, Modifier.padding(top = 18.dp, bottom = 6.dp)) }
            items(reminders, key = { "m${it.id}" }) { r ->
                ListRow(false, { scope.launch { ServiceLocator.db.user().deleteReminder(r.id); Reminders.cancel(ctx, r.id) } }) {
                    Column(Modifier.weight(1f)) { Txt(r.title, ZType.Label, maxLines = 1); Txt(r.channelName + "  ·  " + Fmt.dateTime(r.startMs), ZType.Small) }
                    Txt("✕", ZType.BodyDim)
                }
            }
        }
    }
    menu?.let { r ->
        ActionMenu(r.title, buildList {
            if (r.status == "DONE" && r.filePath.isNotBlank()) add(stringResource(R.string.play) to { Launcher.play(ctx, PlayRequest("file", url = r.filePath, title = r.title), r.filePath) })
            if (r.status == "RECORDING") add(stringResource(R.string.stop) to { RecordingService.stop(ctx, r.id); Unit })
            add(stringResource(R.string.delete) to { scope.launch(Dispatchers.IO) { if (r.status == "RECORDING") RecordingService.stop(ctx, r.id); Reminders.cancelRecording(ctx, r.id); runCatching { File(r.filePath).delete() }; ServiceLocator.db.user().deleteRecording(r.id) }; Unit })
        }) { menu = null }
    }
}

@Composable
private fun BackupPanel() {
    val ctx = LocalContext.current
    val repo = ServiceLocator.repo
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val text = repo.exportBackup(); ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            withContext(Dispatchers.Main) { Toast.makeText(ctx, ctx.getString(R.string.backup_done), Toast.LENGTH_SHORT).show() }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val ok = runCatching { repo.importBackup(ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) }) }.isSuccess
            withContext(Dispatchers.Main) { Toast.makeText(ctx, ctx.getString(if (ok) R.string.restore_done else R.string.restore_failed), Toast.LENGTH_LONG).show() }
        }
    }
    Panel(stringResource(R.string.set_backup)) {
        item { Row2(stringResource(R.string.backup_export), "›", stringResource(R.string.backup_desc)) { export.launch("kivora-backup.json") } }
        item { Row2(stringResource(R.string.backup_import), "›") { import.launch(arrayOf("application/json", "*/*")) } }
    }
}

@Composable
private fun InterfacePanel() {
    val p = ServiceLocator.prefs
    Panel(stringResource(R.string.set_interface)) {
        item { Toggle(stringResource(R.string.clock24), p.clock24) }
        item { Toggle(stringResource(R.string.quality_badges), p.showBadges) }
    }
}

@Composable
private fun SystemPanel() {
    val ctx = LocalContext.current
    val p = ServiceLocator.prefs
    val repo = ServiceLocator.repo
    val hours by p.autoUpdateHours.flow.collectAsStateWithLifecycle(p.autoUpdateHours.value)
    var ua by remember { mutableStateOf(false) }
    var diag by remember { mutableStateOf(false) }
    var tm by remember { mutableStateOf(false) }
    val tmdbVal by p.tmdbKey.flow.collectAsStateWithLifecycle(p.tmdbKey.value)
    val uaVal by p.userAgent.flow.collectAsStateWithLifecycle(p.userAgent.value)
    Panel(stringResource(R.string.set_system)) {
        item { Choice(stringResource(R.string.auto_update), hours, listOf(0 to stringResource(R.string.off), 6 to "6 h", 12 to "12 h", 24 to "24 h", 48 to "48 h")) { p.autoUpdateHours.value = it; UpdateWorker.schedule(ctx, it) } }
        item { Toggle(stringResource(R.string.boot_start), p.bootStart) }
        item { Row2("User-Agent", uaVal.ifBlank { "default" }) { ua = true } }
        item { Row2(stringResource(R.string.refresh_all), "›") { repo.refreshAll() } }
        item { Row2(stringResource(R.string.tmdb_key), if (tmdbVal.isBlank()) stringResource(R.string.tmdb_key_none) else "••••" + tmdbVal.takeLast(4)) { tm = true } }
        item { Row2(stringResource(R.string.diagnostic), "›") { diag = true } }
    }
    if (diag) DiagDialog { diag = false }
    if (tm) TextPrompt(stringResource(R.string.tmdb_key_hint), tmdbVal, { tm = false }) { p.tmdbKey.value = it.trim() }
    if (ua) TextPrompt("User-Agent", uaVal, { ua = false }) { p.userAgent.value = it }
}

@Composable
private fun AboutPanel() {
    Panel(stringResource(R.string.set_about)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { KivoraLogo(56.dp); Column(Modifier.padding(start = 16.dp)) { Txt("Kivora " + com.kivora.tv.BuildConfig.VERSION_NAME, ZType.Title); Txt(stringResource(R.string.setup_tagline), ZType.BodyDim) } } }
        item { Txt(stringResource(R.string.setup_legal), ZType.Small, Modifier.padding(top = 16.dp)) }
        item { Txt(stringResource(R.string.tmdb_credit), ZType.Small, Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun DiagDialog(onDismiss: () -> Unit) {
    val db = ServiceLocator.db
    var info by remember { mutableStateOf("…") }
    val log = remember { com.kivora.tv.util.Diag.tail(40) }
    LaunchedEffect(Unit) {
        val pl = db.playlists().all()
        val lines = ArrayList<String>()
        for (p in pl) lines += "${p.name} (${p.type}) · ${db.channels().countFor(p.id)} / ${db.vods().countFor(p.id)} / ${db.series().countFor(p.id)} · " +
            (if (p.lastUpdated > 0) Fmt.dateTime(p.lastUpdated) else "—") + " · " + p.status.ifBlank { "—" }
        info = lines.joinToString("\n").ifBlank { "0" }
    }
    ZDialog(stringResource(R.string.diagnostic), onDismiss, width = 760.dp) {
        Txt(stringResource(R.string.diag_sources), ZType.Label)
        Txt(info, ZType.Small)
        Txt(stringResource(R.string.diag_events), ZType.Label, Modifier.padding(top = 8.dp))
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { log.forEach { Txt(it, ZType.Small) } }
        ZButton(stringResource(R.string.close), onDismiss)
    }
}
