package dev.orbit.launcher.ui

import android.content.ActivityNotFoundException
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.launcher.BuildConfig
import dev.orbit.launcher.data.AnimSpeed
import dev.orbit.launcher.data.LabelMode
import dev.orbit.launcher.data.LayoutState
import dev.orbit.launcher.data.Prefs
import dev.orbit.launcher.data.SortMode
import dev.orbit.launcher.data.WallpaperKind

private enum class Category(val title: String, val icon: String) {
    Appearance("Appearance", "🎨"),
    HomeScreen("Home screen", "🏠"),
    Widgets("Clock & widgets", "⏰"),
    Wallpaper("Wallpaper", "🖼️"),
    Screensaver("Screensaver", "🌙"),
    Security("Parental lock", "🔒"),
    Hidden("Hidden apps", "🙈"),
    Backup("Backup & restore", "💾"),
    About("About", "ℹ️"),
}

private val ColumnChoices = listOf(7, 6, 5, 4)
private val DimChoices = listOf(0, 15, 30, 45, 60)
private val ScreensaverChoices = listOf(0, 1, 2, 5, 10, 15, 30)

@Composable
fun SettingsScreen(vm: LauncherViewModel) {
    val prefs by vm.prefs.collectAsState()
    val layout by vm.layout.collectAsState()
    val home by vm.home.collectAsState()
    val style = LocalTvStyle.current
    var category by remember { mutableStateOf(Category.Appearance) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }
    val wallpaperLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importWallpaper(uri)
    }

    val actions = SettingsActions(
        exportBackup = {
            try {
                exportLauncher.launch(LauncherViewModel.BACKUP_NAME)
            } catch (e: ActivityNotFoundException) {
                vm.exportToDownloads()
            }
        },
        importBackup = {
            try {
                importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            } catch (e: ActivityNotFoundException) {
                vm.importFromDownloads()
            }
        },
        pickWallpaper = {
            try {
                wallpaperLauncher.launch(arrayOf("image/*"))
            } catch (e: ActivityNotFoundException) {
                vm.toast("This TV has no file picker. Use “Image from a web address” instead.")
            }
        },
    )

    TvDialog(onDismiss = { vm.closeScreen() }, fullScreen = true) {
        val focusManager = LocalFocusManager.current
        Row(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(style.panel, Color(0xFF0B0C0F))))
                .padding(horizontal = 48.dp, vertical = 32.dp),
        ) {
            Column(
                Modifier
                    .width(300.dp)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusGroup()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("Settings", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 18.dp, bottom = 16.dp))
                Category.entries.forEachIndexed { i, c ->
                    MenuRow(
                        c.title,
                        leading = c.icon,
                        value = if (c == category) "›" else null,
                        modifier = if (i == 0) Modifier.initialFocus() else Modifier,
                        onFocused = { category = c },
                    ) { focusManager.moveFocus(FocusDirection.Right) }
                }
            }
            Spacer(Modifier.width(36.dp))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                key(category) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
                    ) {
                        item(key = "title") {
                            Text(category.title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 18.dp, bottom = 10.dp))
                        }
                        when (category) {
                            Category.Appearance -> appearance(vm, prefs)
                            Category.HomeScreen -> homeScreen(vm, prefs)
                            Category.Widgets -> widgets(vm, prefs)
                            Category.Wallpaper -> wallpaper(vm, prefs, actions)
                            Category.Screensaver -> screensaver(vm, prefs)
                            Category.Security -> security(vm, prefs, layout, home)
                            Category.Hidden -> hidden(vm, layout, home)
                            Category.Backup -> backup(actions)
                            Category.About -> about(vm, home)
                        }
                    }
                }
            }
        }
    }
}

private class SettingsActions(val exportBackup: () -> Unit, val importBackup: () -> Unit, val pickWallpaper: () -> Unit)

@Composable
private fun ChoiceRow(title: String, options: List<String>, index: Int, subtitle: String? = null, onChange: (Int) -> Unit) {
    val safe = index.coerceIn(0, options.lastIndex)
    MenuRow(title, subtitle = subtitle, value = "‹  ${options[safe]}  ›") { onChange((safe + 1) % options.size) }
}

@Composable
private fun SwatchRow(title: String, colors: List<Brush>, selected: Int?, wide: Boolean = false, onSelect: (Int) -> Unit) {
    Column(Modifier.padding(start = 18.dp, top = 8.dp, bottom = 12.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            colors.forEachIndexed { i, brush -> Swatch(brush, i == selected, wide) { onSelect(i) } }
        }
    }
}

@Composable
private fun Swatch(brush: Brush, selected: Boolean, wide: Boolean, onClick: () -> Unit) {
    val style = LocalTvStyle.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.18f else 1f, focusSpec(style.anim), label = "swatch")
    val shape = if (wide) RoundedCornerShape(10.dp) else CircleShape
    Box(
        Modifier
            .size(width = if (wide) 76.dp else 42.dp, height = 42.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .drawBehind { drawRect(brush) }
            .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

private fun on(b: Boolean) = if (b) "✓" else null

// ------------------------------------------------------------------ sections

private fun LazyListScope.appearance(vm: LauncherViewModel, p: Prefs) {
    item {
        SwatchRow("Accent color", AccentColors.map { Brush.linearGradient(listOf(it, it)) }, p.accent) { i ->
            vm.updatePrefs { it.copy(accent = i) }
        }
    }
    item {
        ChoiceRow("Tile size", listOf("Small", "Medium", "Large", "Extra large"), ColumnChoices.indexOf(p.columns).coerceAtLeast(0)) { i ->
            vm.updatePrefs { it.copy(columns = ColumnChoices[i]) }
        }
    }
    item {
        ChoiceRow("App names", listOf("Always", "When focused", "Never"), p.labels.ordinal) { i ->
            vm.updatePrefs { it.copy(labels = LabelMode.entries[i]) }
        }
    }
    item {
        ChoiceRow("Animations", listOf("Off", "Fast", "Smooth"), p.animations.ordinal, "Off is snappiest on slow devices") { i ->
            vm.updatePrefs { it.copy(animations = AnimSpeed.entries[i]) }
        }
    }
    item {
        MenuRow("Pure black panels", subtitle = "Best for OLED TVs", checked = p.amoled) {
            vm.updatePrefs { it.copy(amoled = !it.amoled) }
        }
    }
}

private fun LazyListScope.homeScreen(vm: LauncherViewModel, p: Prefs) {
    item {
        ChoiceRow("Sort apps", listOf("Custom order", "A–Z", "Most used"), p.sort.ordinal, "Long-press an app › Move to arrange") { i ->
            vm.updatePrefs { it.copy(sort = SortMode.entries[i]) }
        }
    }
    item {
        MenuRow("Recently used row", checked = p.showRecents) { vm.updatePrefs { it.copy(showRecents = !it.showRecents) } }
    }
    item {
        MenuRow("Include phone & tablet apps", subtitle = "Sideloaded apps without a TV banner", checked = p.showPhoneApps) {
            vm.updatePrefs { it.copy(showPhoneApps = !it.showPhoneApps) }
        }
    }
    item {
        MenuRow(
            "Home button override",
            leading = "🏠",
            subtitle = "Make the remote's Home button open Orbit (no computer needed)",
            value = if (vm.homeServiceEnabled) "On" else "Off",
        ) { vm.openHomeButtonSetup() }
    }
    item {
        MenuRow("Other ways to set Orbit as home", leading = "❓") { vm.openHomeSettings() }
    }
    item {
        MenuRow("Reset home layout", danger = true, subtitle = "Clears favorites, folders, order, hidden and locked apps") {
            vm.push(
                DialogState.Confirm(
                    "Reset home layout?",
                    "Favorites, folders, custom order, hidden and locked apps will all be cleared. Your settings stay as they are.",
                    "Reset",
                ) { vm.resetLayout() },
            )
        }
    }
}

private fun LazyListScope.widgets(vm: LauncherViewModel, p: Prefs) {
    item { MenuRow("24-hour clock", checked = p.clock24h) { vm.updatePrefs { it.copy(clock24h = !it.clock24h) } } }
    item { MenuRow("Show seconds", checked = p.showSeconds) { vm.updatePrefs { it.copy(showSeconds = !it.showSeconds) } } }
    item {
        MenuRow("Weather", subtitle = "From Open-Meteo, refreshed every 30 minutes", checked = p.weatherEnabled) {
            if (!p.weatherEnabled && p.weatherCity.isEmpty()) {
                vm.push(DialogState.TextPrompt("Your city", hint = "e.g. Boston") { vm.setWeatherCity(it) })
            } else {
                vm.updatePrefs { it.copy(weatherEnabled = !it.weatherEnabled) }
            }
        }
    }
    item {
        MenuRow("Weather location", value = p.weatherCity.ifEmpty { "Not set" }) {
            vm.push(DialogState.TextPrompt("Your city", p.weatherCity.substringBefore(','), "e.g. Boston") { vm.setWeatherCity(it) })
        }
    }
    item {
        ChoiceRow("Temperature", listOf("°F", "°C"), if (p.fahrenheit) 0 else 1) { i -> vm.updatePrefs { it.copy(fahrenheit = i == 0) } }
    }
    item { MenuRow("Refresh weather now") { vm.refreshWeather() } }
    item { MenuRow("Network status", checked = p.showNetwork) { vm.updatePrefs { it.copy(showNetwork = !it.showNetwork) } } }
}

private fun LazyListScope.wallpaper(vm: LauncherViewModel, p: Prefs, actions: SettingsActions) {
    item {
        val brushes = GradientPresets.map { (a, b, _) -> Brush.linearGradient(listOf(a, b), Offset.Zero, Offset(160f, 90f)) }
        SwatchRow("Gradient", brushes, if (p.wallpaper == WallpaperKind.Gradient) p.gradient else null, wide = true) { i ->
            vm.updatePrefs { it.copy(wallpaper = WallpaperKind.Gradient, gradient = i) }
        }
    }
    item {
        MenuRow("Pure black", value = on(p.wallpaper == WallpaperKind.Black)) {
            vm.updatePrefs { it.copy(wallpaper = WallpaperKind.Black) }
        }
    }
    item {
        MenuRow("Photo of the day", subtitle = "A new landscape photo every day", value = on(p.wallpaper == WallpaperKind.Daily)) {
            vm.updatePrefs { it.copy(wallpaper = WallpaperKind.Daily) }
        }
    }
    item {
        MenuRow(
            "Image from a web address…",
            subtitle = p.wallpaperUrl.ifEmpty { "Paste or type a direct link to a JPG or PNG" },
            value = on(p.wallpaper == WallpaperKind.Url),
        ) {
            vm.push(DialogState.TextPrompt("Image address", p.wallpaperUrl, "https://…") { url ->
                vm.updatePrefs { it.copy(wallpaper = WallpaperKind.Url, wallpaperUrl = url) }
            })
        }
    }
    item {
        MenuRow("Image from a file…", subtitle = "Pick a photo from the TV's storage", value = on(p.wallpaper == WallpaperKind.Picked)) {
            actions.pickWallpaper()
        }
    }
    item {
        ChoiceRow("Dim wallpaper", DimChoices.map { "$it%" }, DimChoices.indexOf(p.dim).coerceAtLeast(0)) { i ->
            vm.updatePrefs { it.copy(dim = DimChoices[i]) }
        }
    }
}

private fun LazyListScope.screensaver(vm: LauncherViewModel, p: Prefs) {
    item {
        ChoiceRow(
            "Start after",
            ScreensaverChoices.map { if (it == 0) "Off" else "$it min" },
            ScreensaverChoices.indexOf(p.screensaverMinutes).coerceAtLeast(0),
            "Orbit's clock screensaver, shown while the home screen is idle",
        ) { i -> vm.updatePrefs { it.copy(screensaverMinutes = ScreensaverChoices[i]) } }
    }
    item { MenuRow("Start now", leading = "▶️") { vm.startScreensaver() } }
    item { MenuRow("System screensaver & sleep settings", leading = "⚙️") { vm.openSystemSettings(Settings.ACTION_DREAM_SETTINGS) } }
}

private fun LazyListScope.security(vm: LauncherViewModel, p: Prefs, layout: LayoutState, home: HomeModel) {
    if (p.pinHash.isEmpty()) {
        item {
            MenuRow("Create a PIN", leading = "🔑", subtitle = "Lock apps and these settings behind a 4-digit PIN") { vm.createPin() }
        }
        return
    }
    item { MenuRow("Change PIN", leading = "🔑") { vm.changePin() } }
    item { MenuRow("Remove PIN", leading = "🗑️", danger = true) { vm.removePin() } }
    item {
        MenuRow("Require PIN for launcher settings", subtitle = "Stops anyone from simply unlocking apps here", checked = p.lockSettings) {
            if (p.lockSettings) vm.requirePin("Enter PIN") { vm.updatePrefs { it.copy(lockSettings = false) } }
            else vm.updatePrefs { it.copy(lockSettings = true) }
        }
    }
    item { SectionHeader("Locked apps", Modifier.padding(start = 18.dp)) }
    items(home.all, key = { "lock_" + it.key }) { app ->
        MenuRow(app.label, checked = app.key in layout.locked) { vm.toggleLock(app.key) }
    }
}

private fun LazyListScope.hidden(vm: LauncherViewModel, layout: LayoutState, home: HomeModel) {
    item {
        Text(
            "Switch an app off to hide it from the home screen. Hidden apps still appear here.",
            fontSize = 14.sp,
            color = Color.White.copy(alpha = 0.65f),
            modifier = Modifier.padding(start = 18.dp, bottom = 8.dp),
        )
    }
    items(home.all, key = { "hide_" + it.key }) { app ->
        val shown = app.key !in layout.hidden
        MenuRow(app.label, checked = shown) { vm.setHidden(app.key, shown) }
    }
}

private fun LazyListScope.backup(actions: SettingsActions) {
    item {
        MenuRow("Export layout & settings", leading = "📤", subtitle = "Saves a small .json file (to Downloads if there's no file picker)") {
            actions.exportBackup()
        }
    }
    item {
        MenuRow("Import layout & settings", leading = "📥", subtitle = "Restores favorites, folders, order and preferences") {
            actions.importBackup()
        }
    }
}

private fun LazyListScope.about(vm: LauncherViewModel, home: HomeModel) {
    item { MenuRow("Version", value = BuildConfig.VERSION_NAME) {} }
    item { MenuRow("Device", value = "${Build.MANUFACTURER} ${Build.MODEL}") {} }
    item { MenuRow("Android", value = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})") {} }
    item { MenuRow("Storage", value = vm.storageSummary()) {} }
    item { MenuRow("Apps installed", value = "${home.all.size}") {} }
    item {
        MenuRow("Home button help", leading = "❓") {
            vm.push(DialogState.Info("Make Orbit your home screen", LauncherViewModel.HOME_HELP))
        }
    }
}
