package dev.orbit.launcher.ui

import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import dev.orbit.launcher.R
import dev.orbit.launcher.data.AnimSpeed
import dev.orbit.launcher.data.AppEntry
import dev.orbit.launcher.data.AppVisual
import dev.orbit.launcher.data.IconCache
import dev.orbit.launcher.data.LabelMode
import dev.orbit.launcher.data.Prefs
import dev.orbit.launcher.data.WallpaperKind
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

val TileShape = RoundedCornerShape(12.dp)
val PlaceholderColor = Color(0xFF2A2D35)

// ------------------------------------------------------------------ input

fun KeyEvent.isSelectKey(): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter || key == Key.ButtonA

private class PressState {
    var down = false
    var longFired = false
}

/**
 * D-pad aware click handling. Unlike Modifier.clickable it:
 *  - fires click on key *up*, and only if the matching key *down* landed here
 *    (so a long-press that opens a menu never "clicks" the menu's first item);
 *  - supports long-press (hold OK) and the Menu key for secondary actions;
 *  - still works with a mouse/touch for emulators.
 */
fun Modifier.tvClickable(
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val state = remember { PressState() }
    this
        .onPreviewKeyEvent { ev ->
            if (!enabled) return@onPreviewKeyEvent false
            if (!ev.isSelectKey()) {
                if (ev.key == Key.Menu && longClick != null) {
                    if (ev.type == KeyEventType.KeyUp) longClick?.invoke()
                    return@onPreviewKeyEvent true
                }
                return@onPreviewKeyEvent false
            }
            val native = ev.nativeKeyEvent
            when (ev.type) {
                KeyEventType.KeyDown -> {
                    if (native.repeatCount == 0) {
                        state.down = true
                        state.longFired = false
                    } else if (state.down && !state.longFired && longClick != null &&
                        (native.isLongPress || native.repeatCount >= 4)
                    ) {
                        state.longFired = true
                        longClick?.invoke()
                    }
                }
                KeyEventType.KeyUp -> {
                    if (state.down && !state.longFired) click()
                    state.down = false
                    state.longFired = false
                }
            }
            true
        }
        .pointerInput(enabled) {
            if (enabled) {
                detectTapGestures(
                    onLongPress = { longClick?.invoke() },
                    onTap = { click() },
                )
            }
        }
        .focusable(enabled)
}

/** Requests focus for this element as soon as it is laid out. Put it before the focusable. */
fun Modifier.initialFocus(): Modifier = composed {
    val requester = remember { FocusRequester() }
    LaunchedEffect(requester) {
        repeat(10) {
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(16)
        }
    }
    this.focusRequester(requester)
}

/** While [active], arrow keys reorder instead of moving focus. */
fun Modifier.moveKeys(active: Boolean, columns: Int, onMove: (Int) -> Unit, onDone: () -> Unit): Modifier =
    if (!active) this else this.onPreviewKeyEvent { ev ->
        val delta = when (ev.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            Key.DirectionUp -> -columns
            Key.DirectionDown -> columns
            else -> 0
        }
        when {
            delta != 0 -> {
                if (ev.type == KeyEventType.KeyDown) onMove(delta)
                true
            }
            ev.isSelectKey() || ev.key == Key.Back || ev.key == Key.Escape -> {
                if (ev.type == KeyEventType.KeyDown) onDone()
                true
            }
            else -> false
        }
    }

// ------------------------------------------------------------------ images

@Composable
fun rememberAppVisual(app: AppEntry, cache: IconCache): AppVisual? {
    val version by cache.version.collectAsState()
    var visual by remember(app.key, version) { mutableStateOf(cache.peek(app.key)) }
    if (visual == null) {
        LaunchedEffect(app.key, version) { visual = cache.load(app) }
    }
    return visual
}

/** Non-interactive picture of an app (banner, or icon on a tinted card). */
@Composable
fun AppThumb(app: AppEntry, modifier: Modifier = Modifier, keepAspect: Boolean = true) {
    val v = rememberAppVisual(app, LocalIconCache.current)
    Box(
        modifier
            .then(if (keepAspect) Modifier.aspectRatio(16f / 9f) else Modifier)
            .clip(RoundedCornerShape(8.dp))
            .background(v?.background ?: PlaceholderColor),
        contentAlignment = Alignment.Center,
    ) {
        when {
            v == null -> Unit
            v.isBanner -> Image(v.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Image(v.image, null, Modifier.fillMaxHeight(0.7f).aspectRatio(1f))
        }
    }
}

// ------------------------------------------------------------------ tiles

/**
 * The focusable 16:9 card used for apps and folders. Scale/shadow animate on the
 * render thread via graphicsLayer, so focus changes never relayout the grid.
 */
@Composable
fun TileFrame(
    label: String,
    labels: LabelMode,
    background: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    focusModifier: Modifier = Modifier,
    moving: Boolean = false,
    forceLabel: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val style = LocalTvStyle.current
    var focused by remember { mutableStateOf(false) }
    val target = when {
        moving -> 1.12f
        focused -> 1.08f
        else -> 1f
    }
    val scale by animateFloatAsState(target, focusSpec(style.anim), label = "tileScale")
    val labelAlpha by animateFloatAsState(
        if (labels == LabelMode.Always || forceLabel || focused) 1f else 0f,
        focusSpec(style.anim),
        label = "labelAlpha",
    )
    Column(modifier.zIndex(if (focused || moving) 1f else 0f)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shadowElevation = if (scale > 1.01f) 20.dp.toPx() else 0f
                    shape = TileShape
                    clip = true
                }
                .background(background)
                .then(
                    if (focused || moving) Modifier.border(if (moving) 4.dp else 3.dp, if (moving) style.accent else Color.White, TileShape)
                    else Modifier,
                )
                .then(focusModifier)
                .onFocusChanged { focused = it.isFocused }
                .tvClickable(onLongClick = onLongClick, onClick = onClick),
        ) {
            content(focused)
            if (moving) {
                Text(
                    "◀ ▲ ▼ ▶",
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .background(style.accent, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    color = TextDark,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (labels != LabelMode.Never || forceLabel) {
            Text(
                label,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, start = 2.dp, end = 2.dp)
                    .graphicsLayer { alpha = labelAlpha },
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White,
            )
        }
    }
}

@Composable
fun AppTile(
    app: AppEntry,
    labels: LabelMode,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusModifier: Modifier = Modifier,
    moving: Boolean = false,
    locked: Boolean = false,
) {
    val visual = rememberAppVisual(app, LocalIconCache.current)
    TileFrame(
        label = app.label,
        labels = labels,
        background = visual?.background ?: PlaceholderColor,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        focusModifier = focusModifier,
        moving = moving,
    ) {
        when {
            visual == null -> Text(
                app.label.take(1).uppercase(),
                modifier = Modifier.align(Alignment.Center),
                fontSize = 30.sp,
                color = Color.White.copy(alpha = 0.6f),
            )
            visual.isBanner -> Image(visual.image, app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Column(
                Modifier.fillMaxSize().padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(visual.image, app.label, Modifier.fillMaxHeight(if (labels == LabelMode.Never) 0.55f else 0.7f).aspectRatio(1f))
                if (labels == LabelMode.Never) {
                    Text(app.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (locked) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = "Locked",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .padding(4.dp),
            )
        }
    }
}

@Composable
fun FolderTile(
    item: FolderItem,
    labels: LabelMode,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusModifier: Modifier = Modifier,
    moving: Boolean = false,
) {
    TileFrame(
        label = "${item.folder.name}  ·  ${item.apps.size}",
        labels = labels,
        background = Color.White.copy(alpha = 0.12f),
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        focusModifier = focusModifier,
        moving = moving,
        forceLabel = true,
    ) {
        Column(Modifier.fillMaxSize().padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (row in 0 until 2) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (col in 0 until 2) {
                        val app = item.apps.getOrNull(row * 2 + col)
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.06f)),
                        ) {
                            if (app != null) AppThumb(app, Modifier.fillMaxSize(), keepAspect = false)
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ buttons & rows

@Composable
fun TvButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    expandOnFocus: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val style = LocalTvStyle.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, focusSpec(style.anim), label = "btnScale")
    val bg by animateColorAsState(
        when {
            focused -> Color.White
            selected -> style.accent.copy(alpha = 0.35f)
            else -> Color.White.copy(alpha = 0.10f)
        },
        focusSpec(style.anim),
        label = "btnBg",
    )
    val fg = if (focused) TextDark else Color.White
    val showText = text.isNotEmpty() && (!expandOnFocus || focused)
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(bg)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .then(if (style.anim != AnimSpeed.Off) Modifier.animateContentSize(tween(120)) else Modifier)
            .padding(horizontal = if (showText) 18.dp else 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = text.ifEmpty { null }, tint = fg, modifier = Modifier.size(22.dp))
        if (showText) {
            if (icon != null) Spacer(Modifier.width(8.dp))
            Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
fun MenuRow(
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    subtitle: String? = null,
    leading: String? = null,
    checked: Boolean? = null,
    danger: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val style = LocalTvStyle.current
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(if (focused) Color.White else Color.Transparent, focusSpec(style.anim), label = "rowBg")
    val fg = if (focused) TextDark else Color.White
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .tvClickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = if (subtitle == null) 13.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Text(leading, fontSize = 19.sp, color = fg, modifier = Modifier.width(38.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (danger && !focused) DangerRed else fg,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, color = fg.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null) {
            Text(
                value,
                color = if (focused) fg.copy(alpha = 0.75f) else style.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (checked != null) {
            Box(
                Modifier
                    .padding(start = 12.dp)
                    .size(width = 44.dp, height = 24.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (checked) style.accent else Color.Gray.copy(alpha = 0.5f)),
            ) {
                Box(
                    Modifier
                        .padding(3.dp)
                        .size(18.dp)
                        .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 14.dp, bottom = 2.dp),
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White.copy(alpha = 0.85f),
    )
}

// ------------------------------------------------------------------ dialogs

@Composable
fun Panel(modifier: Modifier = Modifier, width: Dp = 560.dp, content: @Composable ColumnScope.() -> Unit) {
    val style = LocalTvStyle.current
    Column(
        modifier
            .width(width)
            .clip(RoundedCornerShape(24.dp))
            .background(style.panel)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .padding(28.dp),
        content = content,
    )
}

/**
 * A dialog window (so D-pad focus is trapped inside it) with no system window
 * animation; the content does its own short fade/scale instead.
 */
@Composable
fun TvDialog(onDismiss: () -> Unit, fullScreen: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val style = LocalTvStyle.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        val window = ((view as? DialogWindowProvider) ?: (view.parent as? DialogWindowProvider))?.window
        SideEffect {
            window?.setWindowAnimations(R.style.NoAnimation)
            if (fullScreen) window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) else window?.setDimAmount(0.6f)
        }
        val appear = remember { Animatable(if (style.anim == AnimSpeed.Off) 1f else 0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, tween(if (style.anim == AnimSpeed.Fast) 80 else 140)) }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = appear.value
                    val s = 0.97f + 0.03f * appear.value
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

// ------------------------------------------------------------------ widgets

@Composable
fun ClockText(is24h: Boolean, showSeconds: Boolean, big: Boolean = false) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(showSeconds) {
        while (true) {
            now = System.currentTimeMillis()
            val period = if (showSeconds) 1_000L else 60_000L
            delay(period - (now % period) + 20)
        }
    }
    val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val timeFmt = remember(is24h, showSeconds) {
        DateTimeFormatter.ofPattern((if (is24h) "HH:mm" else "h:mm") + if (showSeconds) ":ss" else "")
    }
    val amPmFmt = remember { DateTimeFormatter.ofPattern("a", Locale.getDefault()) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()) }
    Column {
        Text(
            buildAnnotatedString {
                append(time.format(timeFmt))
                if (!is24h) {
                    withStyle(SpanStyle(fontSize = if (big) 34.sp else 18.sp, fontWeight = FontWeight.Normal)) {
                        append(" " + time.format(amPmFmt))
                    }
                }
            },
            fontSize = if (big) 120.sp else 46.sp,
            fontWeight = FontWeight.Light,
            color = Color.White,
            lineHeight = if (big) 124.sp else 50.sp,
        )
        Text(time.format(dateFmt), fontSize = if (big) 28.sp else 17.sp, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
fun WallpaperLayer(prefs: Prefs, image: ImageBitmap?, extraDim: Float = 0f) {
    val dim = (prefs.dim / 100f + extraDim).coerceIn(0f, 0.95f)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val photo = prefs.wallpaper == WallpaperKind.Daily || prefs.wallpaper == WallpaperKind.Url ||
            prefs.wallpaper == WallpaperKind.Picked
        when {
            prefs.wallpaper == WallpaperKind.Black -> Unit
            photo && image != null -> Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> {
                val (from, to, glow) = GradientPresets[prefs.gradient.coerceIn(0, GradientPresets.lastIndex)]
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        drawRect(Brush.linearGradient(listOf(from, to), start = Offset.Zero, end = Offset(size.width, size.height)))
                        val center = Offset(size.width * 0.85f, size.height * 0.05f)
                        val radius = size.width * 0.6f
                        drawCircle(
                            Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent), center = center, radius = radius),
                            radius = radius,
                            center = center,
                        )
                    },
                )
            }
        }
        if (prefs.wallpaper != WallpaperKind.Black) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = dim * 0.8f), Color.Black.copy(alpha = min(1f, dim + 0.25f))),
                    ),
                ),
            )
        }
    }
}
