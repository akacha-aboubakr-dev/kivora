package com.kivora.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import androidx.tv.material3.*
import com.kivora.tv.ui.theme.ZType
import com.kivora.tv.ui.theme.Zc

// ---------------------------------------------------------------------------------- images

@Composable
fun Img(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, w: Int = 400, h: Int = 400) {
    if (url.isNullOrBlank()) { Box(modifier.background(Zc.SurfaceHi)); return }
    val ctx = LocalContext.current
    val req = remember(url, w, h) {
        ImageRequest.Builder(ctx).data(url).size(Size(w, h)).memoryCachePolicy(CachePolicy.ENABLED).diskCachePolicy(CachePolicy.ENABLED).build()
    }
    AsyncImage(req, null, modifier, contentScale = scale)
}

// ----------------------------------------------------------------------------- focus surfaces

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FocusCard(
    onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp),
    focusedScale: Float = 1.06f, container: Color = Zc.Surface, focusedContainer: Color = Zc.SurfaceFocus,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick, onLongClick = onLongClick, modifier = modifier, shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = container, focusedContainerColor = focusedContainer, pressedContainerColor = focusedContainer),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.5.dp, Zc.Coral), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
    ) { Box(Modifier, content = content) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ZButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier.height(40.dp), shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(20.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) Zc.Coral else Zc.SurfaceHi, contentColor = Color.White,
            focusedContainerColor = if (primary) Color(0xFFFF5A76) else Zc.SurfaceFocus, focusedContentColor = Color.White,
            disabledContainerColor = Zc.SurfaceHi, disabledContentColor = Zc.Faint,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(20.dp))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(horizontal = 18.dp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
            Text(text, style = ZType.Label.copy(color = Color.Unspecified), maxLines = 1)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false, size: Dp = 40.dp) {
    Surface(
        onClick = onClick, modifier = modifier.size(size), shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) Zc.CoralTint else Zc.SurfaceHi, focusedContainerColor = Zc.Coral, contentColor = if (active) Zc.Coral else Color.White, focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = CircleShape)),
    ) { Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(icon, desc, Modifier.size(size * 0.5f)) } }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null) {
    Surface(
        onClick = onClick, modifier = modifier.height(34.dp).onFocusChanged { if (it.isFocused) onFocus?.invoke() }, shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(17.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Zc.Coral else Zc.SurfaceHi, contentColor = if (selected) Color.White else Zc.Dim,
            focusedContainerColor = if (selected) Zc.Coral else Zc.SurfaceFocus, focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(17.dp))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Box(Modifier.padding(horizontal = 16.dp).fillMaxHeight(), Alignment.Center) { Text(text, style = ZType.Label.copy(color = Color.Unspecified), maxLines = 1) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ListRow(
    selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit,
) {
    Surface(
        onClick = onClick, onLongClick = onLongClick, modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus?.invoke() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Zc.CoralTint else Color.Transparent, focusedContainerColor = Zc.SurfaceFocus,
            contentColor = Color.White, focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Zc.Coral), shape = RoundedCornerShape(10.dp))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) { Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content) }
}

// ----------------------------------------------------------------------------------- text

@Composable
fun Txt(text: String, style: TextStyle = ZType.Body, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE, color: Color = Color.Unspecified, textAlign: androidx.compose.ui.text.style.TextAlign? = null) {
    Text(text, modifier, style = (if (color != Color.Unspecified) style.copy(color = color) else style).let { if (textAlign != null) it.copy(textAlign = textAlign) else it }, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Badge(text: String, color: Color = Zc.Coral, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text(text, style = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
    }
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Zc.Coral))
    }
}

@Composable
fun ZField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text, onDone: (() -> Unit)? = null, requester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier) {
        Txt(label, ZType.Small, Modifier.padding(bottom = 4.dp))
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = ZType.Body, cursorBrush = SolidColor(Zc.Coral),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
            modifier = Modifier.fillMaxWidth().let { if (requester != null) it.focusRequester(requester) else it }.onFocusChanged { focused = it.isFocused },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(Zc.SurfaceHi)
                        .border(if (focused) 2.dp else 1.dp, if (focused) Zc.Coral else Zc.Line, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp),
                    Alignment.CenterStart,
                ) { inner() }
            },
        )
    }
}

// ------------------------------------------------------------------------------------ rows

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SectionRow(title: String, modifier: Modifier = Modifier, trailing: String? = null, content: LazyListScope.() -> Unit) {
    Column(modifier) {
        Row(Modifier.padding(start = 40.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(title, ZType.Section)
            if (trailing != null) Txt(trailing, ZType.Small, Modifier.padding(start = 10.dp))
        }
        val state = rememberLazyListState()
        val fr = remember { FocusRequester() }
        LazyRow(
            state = state, contentPadding = PaddingValues(horizontal = 40.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.focusRestorer(), content = content,
        )
    }
}

// ----------------------------------------------------------------------------------- cards

@Composable
fun PosterCard(
    title: String, image: String?, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null,
    subtitle: String? = null, progress: Float = 0f, badge: String? = null, rating: Double = 0.0, width: Dp = 126.dp,
) {
    Column(modifier.width(width)) {
        FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(2f / 3f), onLongClick) {
            Img(image, Modifier.fillMaxSize(), w = 300, h = 450)
            if (image.isNullOrBlank()) Box(Modifier.fillMaxSize().padding(8.dp), Alignment.Center) { Txt(title, ZType.Label, maxLines = 4) }
            if (badge != null) Badge(badge, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
            if (rating > 0.1) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                Txt("★ " + String.format("%.1f", rating), TextStyle(fontSize = 10.sp, color = Zc.Amber))
            }
            if (progress > 0f) Progress(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp))
        }
        Txt(title, ZType.Label, Modifier.padding(top = 8.dp, start = 2.dp), maxLines = 1)
        if (subtitle != null) Txt(subtitle, ZType.Small, Modifier.padding(start = 2.dp), maxLines = 1)
    }
}

@Composable
fun LandscapeCard(title: String, image: String?, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null, progress: Float = 0f, width: Dp = 210.dp, onLongClick: (() -> Unit)? = null) {
    Column(modifier.width(width)) {
        FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onLongClick) {
            Img(image, Modifier.fillMaxSize(), w = 420, h = 236)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))))
            if (progress > 0f) Progress(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp))
        }
        Txt(title, ZType.Label, Modifier.padding(top = 8.dp, start = 2.dp), maxLines = 1)
        if (subtitle != null) Txt(subtitle, ZType.Small, Modifier.padding(start = 2.dp), maxLines = 1)
    }
}

@Composable
fun ChannelLogo(url: String?, name: String, size: Dp = 44.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0F0E15)), Alignment.Center) {
        if (url.isNullOrBlank()) Txt(name.take(2).uppercase(), ZType.Label, color = Zc.Dim)
        else Img(url, Modifier.fillMaxSize().padding(4.dp), ContentScale.Fit, 120, 120)
    }
}

// ----------------------------------------------------------------------------------- dialogs

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ZDialog(title: String, onDismiss: () -> Unit, width: Dp = 460.dp, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(width).clip(RoundedCornerShape(16.dp)).background(Zc.Surface).border(1.dp, Zc.Line, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Txt(title, ZType.Title)
            content()
        }
    }
}

@Composable
fun ActionMenu(title: String, actions: List<Pair<String, () -> Unit>>, autoClose: Boolean = true, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    ZDialog(title, onDismiss, 380.dp) {
        actions.forEachIndexed { i, (label, act) ->
            ListRow(false, { if (autoClose) onDismiss(); act() }, if (i == 0) Modifier.focusRequester(fr) else Modifier) { Txt(label, ZType.Body) }
        }
    }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}

@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onSubmit: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    ZDialog(title, onDismiss, 360.dp) {
        ZField("PIN", pin, { pin = it.filter(Char::isDigit).take(6); error = false }, password = true, keyboard = KeyboardType.NumberPassword, requester = fr)
        if (error) Txt("✕", ZType.Body, color = Zc.Coral)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZButton("OK", { if (onSubmit(pin)) onDismiss() else { error = true; pin = "" } }, primary = true)
            ZButton("✕", onDismiss)
        }
    }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Outlined.Inbox) {
    Column(modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(56.dp), tint = Zc.Faint)
        Spacer(Modifier.height(12.dp))
        Txt(text, ZType.BodyDim)
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "a")
    androidx.compose.foundation.Canvas(modifier) {
        drawArc(Zc.Coral, angle, 270f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}
