package dev.orbit.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.launcher.data.AnimSpeed
import dev.orbit.launcher.data.NetKind
import dev.orbit.launcher.data.Prefs
import dev.orbit.launcher.data.WeatherNow
import dev.orbit.launcher.data.weatherEmoji
import dev.orbit.launcher.data.weatherLabel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SidePadding = 56.dp

@Composable
fun HomeScreen(vm: LauncherViewModel) {
    val prefs by vm.prefs.collectAsState()
    val home by vm.home.collectAsState()
    val layout by vm.layout.collectAsState()
    val move by vm.move.collectAsState()
    val wallpaper by vm.wallpaper.collectAsState()
    val style = LocalTvStyle.current

    val cols = prefs.columns.coerceIn(4, 7)
    val gridState = rememberLazyGridState()
    val firstFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val animateItems = style.anim != AnimSpeed.Off

    val recents = if (prefs.showRecents) home.recents.take(cols) else emptyList()
    // Grid indices of each section's first tile (used to keep a moving tile on screen).
    val favStart = if (home.favorites.isNotEmpty()) 1 else 0
    val recentEnd = favStart + home.favorites.size + if (recents.isNotEmpty()) 1 + recents.size else 0
    val allStart = recentEnd + 1
    val firstId = when {
        home.favorites.isNotEmpty() -> "f:" + home.favorites.first().key
        home.grid.isNotEmpty() -> "a:" + home.grid.first().key
        else -> null
    }

    fun focusFirst() {
        scope.launch {
            gridState.scrollToItem(0)
            withFrameNanos { }
            runCatching { firstFocus.requestFocus() }
        }
    }

    LaunchedEffect(Unit) { vm.homeEvents.collect { focusFirst() } }
    LaunchedEffect(firstId != null) {
        if (firstId != null) {
            withFrameNanos { }
            runCatching { firstFocus.requestFocus() }
        }
    }
    LaunchedEffect(move) {
        val m = move ?: return@LaunchedEffect
        val pos = m.working.indexOf(m.key)
        if (pos < 0) return@LaunchedEffect
        val index = (if (m.section == Section.Favorites) favStart else allStart) + pos
        val info = gridState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset.y < info.viewportStartOffset ||
            item.offset.y + item.size.height > info.viewportEndOffset
        ) {
            gridState.animateScrollToItem(maxOf(0, index - cols))
        }
    }

    BackHandler {
        if (move != null) vm.endMove() else focusFirst()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                // Typing a letter on a keyboard/remote with letters jumps straight into search.
                val native = ev.nativeKeyEvent
                if (move == null && ev.type == KeyEventType.KeyDown && native.isPrintingKey &&
                    Character.isLetter(native.unicodeChar)
                ) {
                    vm.openSearch(native.unicodeChar.toChar().toString())
                    true
                } else {
                    false
                }
            },
    ) {
        WallpaperLayer(prefs, wallpaper)
        Column(Modifier.fillMaxSize()) {
            TopBar(vm, prefs)
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = SidePadding, end = SidePadding, top = 8.dp, bottom = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (home.favorites.isNotEmpty()) {
                    header("h_fav", "Favorites")
                    items(home.favorites, key = { "f:" + it.key }, contentType = { "app" }) { app ->
                        val moving = move?.section == Section.Favorites && move?.key == app.key
                        AppTile(
                            app = app,
                            labels = prefs.labels,
                            modifier = if (animateItems) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier,
                            focusModifier = Modifier
                                .then(if ("f:" + app.key == firstId) Modifier.focusRequester(firstFocus) else Modifier)
                                .moveKeys(moving, cols, vm::moveBy, vm::endMove),
                            moving = moving,
                            locked = app.key in layout.locked,
                            onClick = { vm.launch(app) },
                            onLongClick = { vm.push(DialogState.AppMenu(app, Section.Favorites)) },
                        )
                    }
                }
                if (recents.isNotEmpty()) {
                    header("h_rec", "Recently used")
                    items(recents, key = { "r:" + it.key }, contentType = { "app" }) { app ->
                        AppTile(
                            app = app,
                            labels = prefs.labels,
                            modifier = if (animateItems) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier,
                            locked = app.key in layout.locked,
                            onClick = { vm.launch(app) },
                            onLongClick = { vm.push(DialogState.AppMenu(app, Section.Recents)) },
                        )
                    }
                }
                header("h_all", if (home.grid.isEmpty()) "Loading apps…" else "Apps")
                items(home.grid, key = { "a:" + it.key }, contentType = { if (it is FolderItem) "folder" else "app" }) { entry ->
                    val moving = move?.section == Section.All && move?.key == entry.key
                    val itemModifier = if (animateItems) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier
                    val focusModifier = Modifier
                        .then(if ("a:" + entry.key == firstId) Modifier.focusRequester(firstFocus) else Modifier)
                        .moveKeys(moving, cols, vm::moveBy, vm::endMove)
                    when (entry) {
                        is AppItem -> AppTile(
                            app = entry.app,
                            labels = prefs.labels,
                            modifier = itemModifier,
                            focusModifier = focusModifier,
                            moving = moving,
                            locked = entry.app.key in layout.locked,
                            onClick = { vm.launch(entry.app) },
                            onLongClick = { vm.push(DialogState.AppMenu(entry.app, Section.All)) },
                        )
                        is FolderItem -> FolderTile(
                            item = entry,
                            labels = prefs.labels,
                            modifier = itemModifier,
                            focusModifier = focusModifier,
                            moving = moving,
                            onClick = { vm.push(DialogState.FolderView(entry.folder.id)) },
                            onLongClick = { vm.push(DialogState.FolderMenu(entry.folder.id)) },
                        )
                    }
                }
            }
        }
    }

    Overlays(vm)
}

private fun LazyGridScope.header(key: String, text: String) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
        SectionHeader(text)
    }
}

@Composable
private fun TopBar(vm: LauncherViewModel, prefs: Prefs) {
    val weather by vm.weather.collectAsState()
    val net by vm.network.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = SidePadding, end = SidePadding, top = 28.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClockText(prefs.clock24h, prefs.showSeconds)
        if (prefs.weatherEnabled && prefs.weatherCity.isNotEmpty()) {
            Spacer(Modifier.width(36.dp))
            WeatherWidget(weather, prefs.fahrenheit, prefs.weatherCity)
        }
        Spacer(Modifier.weight(1f))
        if (prefs.showNetwork) {
            NetworkChip(net)
            Spacer(Modifier.width(16.dp))
        }
        TvButton("Search", icon = Icons.Filled.Search, expandOnFocus = true) { vm.openSearch() }
        if (vm.tvInputs.isNotEmpty()) {
            Spacer(Modifier.width(10.dp))
            TvButton("Inputs") { vm.push(DialogState.Inputs) }
        }
        Spacer(Modifier.width(10.dp))
        TvButton("Quick settings", icon = Icons.Filled.Menu, expandOnFocus = true) { vm.push(DialogState.QuickSettings) }
        Spacer(Modifier.width(10.dp))
        TvButton("Launcher settings", icon = Icons.Filled.Settings, expandOnFocus = true) { vm.openSettings() }
    }
}

@Composable
fun WeatherWidget(w: WeatherNow?, fahrenheit: Boolean, city: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (w == null) {
            Text("…", fontSize = 28.sp)
            return@Row
        }
        val temp = if (fahrenheit) w.tempC * 9 / 5 + 32 else w.tempC
        Text(weatherEmoji(w.code, w.isDay), fontSize = 34.sp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text("${temp.roundToInt()}°", fontSize = 28.sp, fontWeight = FontWeight.Medium)
            Text(
                listOf(weatherLabel(w.code), city.substringBefore(',')).filter { it.isNotEmpty() }.joinToString(" · "),
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun NetworkChip(kind: NetKind) {
    val (label, color) = when (kind) {
        NetKind.Wifi -> "Wi‑Fi" to Color(0xFF5BD46A)
        NetKind.Ethernet -> "Ethernet" to Color(0xFF5BD46A)
        NetKind.Other -> "Online" to Color(0xFF5BD46A)
        NetKind.Offline -> "Offline" to Color(0xFFFF4D6D)
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 14.sp)
    }
}

/** Full-screen pages, stacked dialogs and the screensaver, drawn above the home grid. */
@Composable
private fun Overlays(vm: LauncherViewModel) {
    when (vm.screen) {
        Screen.Search -> SearchScreen(vm)
        Screen.Settings -> SettingsScreen(vm)
        Screen.Home -> Unit
    }
    vm.dialogs.forEachIndexed { index, dialog ->
        key(index, dialog) { DialogHost(vm, dialog) }
    }
    if (vm.screensaver) Screensaver(vm)
}
