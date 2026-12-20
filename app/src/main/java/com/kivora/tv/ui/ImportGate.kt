package com.kivora.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.repo.ImportProgress
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.KivoraLogo
import com.kivora.tv.ui.theme.ZType
import com.kivora.tv.ui.theme.Zc
import java.util.Locale

/** True while a blocking import is running, or has failed and the error panel has not been dismissed. */
fun ImportProgress?.locksApp(): Boolean = this != null && blocking && (!done || error != null)

/**
 * Full-screen import progress. While it is up the app cannot be used (keys are swallowed);
 * it goes away when the source is fully loaded, or shows the error with Retry / Continue.
 */
@Composable
fun ImportGate(p: ImportProgress) {
    val repo = ServiceLocator.repo
    val focus = remember { FocusRequester() }
    val failed = p.error != null
    LaunchedEffect(failed) { runCatching { focus.requestFocus() } }
    val frac by animateFloatAsState(p.fraction, tween(350), label = "imp")

    Box(
        Modifier.fillMaxSize().background(Zc.Bg)
            .onPreviewKeyEvent { !failed }      // nothing underneath can be reached while importing
            .then(if (failed) Modifier else Modifier.focusRequester(focus).focusable()),
        Alignment.Center,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(0.8f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            KivoraLogo(64.dp)
            if (failed) {
                Txt(stringResource(R.string.imp_failed), ZType.Title, color = Zc.Coral)
                Txt(p.error ?: "", ZType.BodyDim, Modifier.padding(horizontal = 8.dp), maxLines = 4)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                    ZButton(stringResource(R.string.retry), { repo.dismissImport(); repo.refresh(p.playlistId) }, Modifier.focusRequester(focus), primary = true, icon = Icons.Outlined.Refresh)
                    ZButton(stringResource(R.string.imp_continue), { repo.dismissImport() })
                }
            } else {
                Txt(stringResource(R.string.imp_title, p.name.ifBlank { "Kivora" }), ZType.Title, textAlign = TextAlign.Center)
                Txt(stageLabel(p), ZType.BodyDim, textAlign = TextAlign.Center)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Zc.SurfaceHi)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0.02f, 1f)).background(Zc.Coral))
                    }
                    Txt("${(frac * 100).toInt()} %", ZType.Label, Modifier.width(48.dp), textAlign = TextAlign.End)
                }
                val counters = buildList {
                    if (p.live > 0) add(stringResource(R.string.imp_n_channels, p.live))
                    if (p.movies > 0) add(stringResource(R.string.imp_n_movies, p.movies))
                    if (p.series > 0) add(stringResource(R.string.imp_n_series, p.series))
                    if (isEmpty() && p.count > 0) add(stringResource(R.string.imp_n_entries, p.count))
                    if (p.bytes > 0) add(String.format(Locale.getDefault(), "%.1f MB", p.bytes / 1_048_576.0))
                }
                Txt(if (counters.isEmpty()) " " else counters.joinToString("   ·   "), ZType.Small, textAlign = TextAlign.Center)
                Txt(stringResource(R.string.imp_wait), ZType.Small, Modifier.padding(top = 10.dp), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun stageLabel(p: ImportProgress): String = when (p.stage) {
    "connect" -> stringResource(R.string.stage_connect)
    "download" -> stringResource(when (p.part) { 1 -> R.string.imp_dl_movies; 2 -> R.string.imp_dl_series; else -> R.string.imp_dl_live })
    "parse" -> stringResource(when (p.part) { 1 -> R.string.imp_rd_movies; 2 -> R.string.imp_rd_series; else -> R.string.imp_rd_live })
    "finalize" -> stringResource(R.string.stage_finalize)
    else -> stringResource(R.string.stage_connect)
}
