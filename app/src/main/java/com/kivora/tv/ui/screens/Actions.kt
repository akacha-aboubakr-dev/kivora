package com.kivora.tv.ui.screens

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.player.RecordingService
import com.kivora.tv.ui.components.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import com.kivora.tv.work.Reminders
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier

object MultiViewState { val ids = mutableStateListOf<Long>() }

object Actions {
    suspend fun remind(ctx: Context, ch: ChannelEntity, p: EpgEntity) {
        val id = ServiceLocator.db.user().addReminder(ReminderEntity(channelKey = ch.key, channelName = ch.displayName, title = p.title, startMs = p.start))
        Reminders.schedule(ctx, ReminderEntity(id, ch.key, ch.displayName, p.title, p.start))
    }

    suspend fun record(ctx: Context, ch: ChannelEntity, p: EpgEntity) {
        val dao = ServiceLocator.db.user()
        val rec = RecordingEntity(title = p.title, channelName = ch.displayName, url = ch.url, startMs = p.start, endMs = p.end + 120_000)
        val id = dao.addRecording(rec)
        if (p.start <= System.currentTimeMillis()) runCatching { ctx.startForegroundService(RecordingService.intent(ctx, id)) }
        else Reminders.scheduleRecording(ctx, rec.copy(id = id))
    }

    fun catchupAvailable(ch: ChannelEntity, p: EpgEntity): Boolean =
        ch.catchupDays > 0 && p.end < System.currentTimeMillis() && p.start > System.currentTimeMillis() - ch.catchupDays * 86_400_000L

    fun replay(ctx: Context, ch: ChannelEntity, p: EpgEntity) =
        Launcher.play(ctx, PlayRequest("catchup", ch.id, catchupStart = p.start, catchupEnd = p.end, title = p.title))
}

@Composable
fun ProgramActions(ch: ChannelEntity, p: EpgEntity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    val live = p.start <= now && p.end > now
    val actions = buildList {
        if (live) add(stringResource(R.string.watch_now) to { Launcher.play(ctx, PlayRequest("live", ch.id, scopeCategory = ch.categoryId), ch.url) })
        if (Actions.catchupAvailable(ch, p)) add(stringResource(R.string.replay) to { Actions.replay(ctx, ch, p) })
        if (p.start > now) add(stringResource(R.string.remind_me) to { scope.launch { Actions.remind(ctx, ch, p); Toast.makeText(ctx, ctx.getString(R.string.reminder_set), Toast.LENGTH_SHORT).show() } })
        if (p.end > now) add(stringResource(R.string.record) to { scope.launch { Actions.record(ctx, ch, p); Toast.makeText(ctx, ctx.getString(R.string.recording_scheduled), Toast.LENGTH_SHORT).show() } })
    }
    val desc = listOfNotNull("${Fmt.time(p.start)} – ${Fmt.time(p.end)}", p.category.takeIf { it.isNotBlank() }, p.description.takeIf { it.isNotBlank() }).joinToString("\n")
    ZDialog(p.title, onDismiss, 520.dp) {
        Txt(ch.displayName, com.kivora.tv.ui.theme.ZType.Small)
        Txt(desc, com.kivora.tv.ui.theme.ZType.BodyDim, maxLines = 6)
        val fr = remember { FocusRequester() }
        actions.forEachIndexed { i, (label, act) -> ListRow(false, { onDismiss(); act() }, if (i == 0) Modifier.focusRequester(fr) else Modifier) { Txt(label) } }
        ZButton(stringResource(R.string.close), onDismiss)
        LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    }
}


/** Long-press / menu actions for a live channel. */
@Composable
fun ChannelMenu(ch: ChannelEntity, onDismiss: () -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val favKeys by repo.favoriteKeys(Kind.LIVE).collectAsStateWithLifecycle(emptyList())
    val groups by repo.customGroups().collectAsStateWithLifecycle(emptyList())
    var sub by remember { mutableStateOf("") }
    val isFav = ch.key in favKeys

    when (sub) {
        "rename" -> TextPrompt(stringResource(R.string.rename), ch.displayName, onDismiss) { v -> scope.launch { repo.renameChannel(ch.key, if (v == ch.name) "" else v) } }
        "number" -> TextPrompt(stringResource(R.string.set_number), ch.number.takeIf { it > 0 }?.toString() ?: "", onDismiss, KeyboardType.Number) { v -> scope.launch { repo.setChannelNumber(ch.key, v.toIntOrNull() ?: 0) } }
        "group" -> GroupPicker(ch, groups, onDismiss)
        else -> ActionMenu(ch.displayName, buildList {
            add(stringResource(if (isFav) R.string.remove_favorite else R.string.add_favorite) to { onDismiss(); scope.launch { repo.toggleFavorite(Kind.LIVE, ch.key, !isFav) }; Unit })
            add(stringResource(R.string.add_to_group) to { sub = "group" })
            add(stringResource(R.string.add_to_multiview) to { onDismiss(); if (MultiViewState.ids.size < 4 && ch.id !in MultiViewState.ids) MultiViewState.ids.add(ch.id); Toast.makeText(ctx, ctx.getString(R.string.multiview_count, MultiViewState.ids.size), Toast.LENGTH_SHORT).show() })
            add(stringResource(R.string.rename) to { sub = "rename" })
            add(stringResource(R.string.set_number) to { sub = "number" })
            add(stringResource(if (ch.locked) R.string.unlock else R.string.lock) to { onDismiss(); scope.launch { repo.setChannelLocked(ch.key, !ch.locked) }; Unit })
            add(stringResource(R.string.hide) to { onDismiss(); scope.launch { repo.setChannelHidden(ch.key, true) }; Unit })
        }, autoClose = false, onDismiss = onDismiss)
    }
}

@Composable
fun TextPrompt(title: String, initial: String, onDismiss: () -> Unit, keyboard: KeyboardType = KeyboardType.Text, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val fr = remember { FocusRequester() }
    ZDialog(title, onDismiss, 420.dp) {
        ZField("", v, { v = it }, keyboard = keyboard, requester = fr)
        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            ZButton("OK", { onOk(v.trim()); onDismiss() }, primary = true); ZButton(stringResource(R.string.cancel), onDismiss)
        }
    }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}

@Composable
private fun GroupPicker(ch: ChannelEntity, groups: List<CustomGroupEntity>, onDismiss: () -> Unit) {
    val repo = ServiceLocator.repo
    val scope = rememberCoroutineScope()
    var member by remember { mutableStateOf<List<Long>>(emptyList()) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(ch.key) { member = repo.groupsOf(ch.key) }
    if (creating) { TextPrompt(stringResource(R.string.new_group), "", onDismiss) { n -> if (n.isNotBlank()) scope.launch { val id = repo.createGroup(n); repo.toggleInGroup(id, ch.key, true) } }; return }
    ZDialog(stringResource(R.string.add_to_group), onDismiss, 400.dp) {
        groups.forEach { g ->
            val on = g.id in member
            ListRow(on, { scope.launch { repo.toggleInGroup(g.id, ch.key, !on); member = repo.groupsOf(ch.key) } }) { Txt((if (on) "✓  " else "     ") + g.name) }
        }
        ZButton(stringResource(R.string.new_group), { creating = true })
        ZButton(stringResource(R.string.close), onDismiss)
    }
}
