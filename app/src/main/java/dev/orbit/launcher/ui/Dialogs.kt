package dev.orbit.launcher.ui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.random.Random

@Composable
fun DialogHost(vm: LauncherViewModel, d: DialogState) {
    when (d) {
        is DialogState.AppMenu -> AppMenuDialog(vm, d)
        is DialogState.FolderView -> FolderViewDialog(vm, d)
        is DialogState.FolderMenu -> FolderMenuDialog(vm, d)
        is DialogState.FolderPicker -> FolderPickerDialog(vm, d)
        is DialogState.TextPrompt -> TextPromptDialog(vm, d)
        is DialogState.Pin -> PinDialog(vm, d)
        is DialogState.Confirm -> ConfirmDialog(vm, d)
        is DialogState.Info -> InfoDialog(vm, d)
        DialogState.Inputs -> InputsDialog(vm)
        DialogState.QuickSettings -> QuickSettingsDialog(vm)
    }
}

@Composable
private fun DialogTitle(text: String, subtitle: String? = null) {
    Text(text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (subtitle != null) {
        Text(subtitle, fontSize = 14.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp))
    }
    Spacer(Modifier.height(18.dp))
}

// ------------------------------------------------------------------ app & folder menus

@Composable
private fun AppMenuDialog(vm: LauncherViewModel, d: DialogState.AppMenu) {
    val layout by vm.layout.collectAsState()
    val app = d.app
    val folderId = d.folderId
    val close = { vm.dismiss(d) }
    TvDialog(onDismiss = close) {
        Panel(width = 540.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppThumb(app, Modifier.width(128.dp))
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(app.pkg, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                MenuRow("Open", leading = "▶️", modifier = Modifier.initialFocus()) {
                    close()
                    vm.launch(app)
                }
                val fav = app.key in layout.favorites
                MenuRow(if (fav) "Remove from favorites" else "Add to favorites", leading = if (fav) "☆" else "⭐") {
                    vm.toggleFavorite(app.key)
                    close()
                }
                if (d.section == Section.Favorites || d.section == Section.All) {
                    MenuRow("Move", leading = "↔️", subtitle = "Use the arrows to reposition, then press OK") {
                        close()
                        vm.startMove(app.key, d.section)
                    }
                }
                if (folderId != null) {
                    MenuRow("Remove from folder", leading = "⤴️") {
                        vm.removeFromFolder(app.key, folderId)
                        close()
                    }
                } else if (d.section == Section.All || d.section == Section.Search || d.section == Section.Recents) {
                    MenuRow("Add to folder…", leading = "📁") {
                        close()
                        vm.push(DialogState.FolderPicker(app))
                    }
                }
                val locked = app.key in layout.locked
                MenuRow(if (locked) "Remove PIN lock" else "Lock with PIN", leading = "🔒") {
                    close()
                    vm.toggleLock(app.key)
                }
                MenuRow("Hide from home", leading = "🙈", subtitle = "Unhide any time in Settings › Hidden apps") {
                    vm.setHidden(app.key, true)
                    close()
                }
                MenuRow("App info", leading = "ℹ️") {
                    close()
                    vm.openAppInfo(app)
                }
                MenuRow("Uninstall", leading = "🗑️", danger = true) {
                    close()
                    vm.uninstall(app)
                }
            }
        }
    }
}

@Composable
private fun FolderViewDialog(vm: LauncherViewModel, d: DialogState.FolderView) {
    val home by vm.home.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val layout by vm.layout.collectAsState()
    val folderItem = home.grid.firstNotNullOfOrNull { e -> (e as? FolderItem)?.takeIf { it.folder.id == d.folderId } }
    if (folderItem == null) {
        // The folder emptied out or was deleted.
        LaunchedEffect(Unit) { vm.dismiss(d) }
        return
    }
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 900.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(folderItem.folder.name, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TvButton("Rename") { vm.promptRenameFolder(folderItem.folder) }
                Spacer(Modifier.width(10.dp))
                TvButton("Ungroup") {
                    vm.dismiss(d)
                    vm.deleteFolder(folderItem.folder.id)
                }
            }
            Spacer(Modifier.height(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.heightIn(max = 380.dp),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(folderItem.apps, key = { _, a -> a.key }) { index, app ->
                    AppTile(
                        app = app,
                        labels = prefs.labels,
                        focusModifier = if (index == 0) Modifier.initialFocus() else Modifier,
                        locked = app.key in layout.locked,
                        onClick = {
                            vm.closeAll()
                            vm.launch(app)
                        },
                        onLongClick = { vm.push(DialogState.AppMenu(app, Section.Folder, folderItem.folder.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderMenuDialog(vm: LauncherViewModel, d: DialogState.FolderMenu) {
    val layout by vm.layout.collectAsState()
    val folder = layout.folders.firstOrNull { it.id == d.folderId }
    if (folder == null) {
        LaunchedEffect(Unit) { vm.dismiss(d) }
        return
    }
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 480.dp) {
            DialogTitle(folder.name, "${folder.apps.size} apps")
            MenuRow("Open", leading = "📂", modifier = Modifier.initialFocus()) {
                vm.dismiss(d)
                vm.push(DialogState.FolderView(folder.id))
            }
            MenuRow("Rename", leading = "✏️") {
                vm.dismiss(d)
                vm.promptRenameFolder(folder)
            }
            MenuRow("Move", leading = "↔️") {
                vm.dismiss(d)
                vm.startMove(FOLDER_PREFIX + folder.id, Section.All)
            }
            MenuRow("Ungroup", leading = "📤", subtitle = "Apps go back to the grid") {
                vm.dismiss(d)
                vm.deleteFolder(folder.id)
            }
        }
    }
}

@Composable
private fun FolderPickerDialog(vm: LauncherViewModel, d: DialogState.FolderPicker) {
    val layout by vm.layout.collectAsState()
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 480.dp) {
            DialogTitle("Add to folder", d.app.label)
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                layout.folders.forEachIndexed { i, f ->
                    MenuRow(
                        f.name,
                        leading = "📁",
                        value = "${f.apps.size}",
                        modifier = if (i == 0) Modifier.initialFocus() else Modifier,
                    ) {
                        vm.addToFolder(d.app.key, f.id)
                        vm.dismiss(d)
                    }
                }
                MenuRow(
                    "New folder…",
                    leading = "➕",
                    modifier = if (layout.folders.isEmpty()) Modifier.initialFocus() else Modifier,
                ) {
                    vm.dismiss(d)
                    vm.push(DialogState.TextPrompt("Name the new folder", "New folder") { vm.createFolder(it, d.app.key) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ text, pin, confirm

@Composable
private fun TextPromptDialog(vm: LauncherViewModel, d: DialogState.TextPrompt) {
    val style = LocalTvStyle.current
    var value by remember { mutableStateOf(TextFieldValue(d.initial, TextRange(d.initial.length))) }
    val submit = {
        val text = value.text.trim()
        vm.dismiss(d)
        if (text.isNotEmpty()) d.onDone(text)
    }
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 560.dp) {
            DialogTitle(d.title)
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                placeholder = { if (d.hint.isNotEmpty()) Text(d.hint) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = style.accent, cursorColor = style.accent),
                modifier = Modifier.fillMaxWidth().initialFocus(),
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.align(Alignment.End)) {
                TvButton("Cancel") { vm.dismiss(d) }
                Spacer(Modifier.width(12.dp))
                TvButton("OK", selected = true) { submit() }
            }
        }
    }
}

@Composable
private fun PinDialog(vm: LauncherViewModel, d: DialogState.Pin) {
    val style = LocalTvStyle.current
    var entered by remember { mutableStateOf("") }
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun complete(pin: String) {
        when (d.mode) {
            PinMode.Verify -> if (vm.checkPin(pin)) {
                vm.dismiss(d)
                d.onSuccess(pin)
            } else {
                error = "Wrong PIN. Try again."
                entered = ""
            }
            PinMode.Set -> {
                val firstPin = first
                when {
                    firstPin == null -> {
                        first = pin
                        entered = ""
                        error = null
                    }
                    firstPin == pin -> {
                        vm.setPin(pin)
                        vm.dismiss(d)
                        d.onSuccess(pin)
                    }
                    else -> {
                        first = null
                        entered = ""
                        error = "The PINs didn't match. Start again."
                    }
                }
            }
        }
    }

    fun digit(c: Char) {
        if (entered.length >= 4) return
        entered += c
        error = null
        if (entered.length == 4) complete(entered)
    }

    fun backspace() {
        if (entered.isNotEmpty()) entered = entered.dropLast(1)
    }

    val title = if (d.mode == PinMode.Set && first != null) "Enter the same PIN again" else d.title

    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(
            width = 400.dp,
            modifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = ev.nativeKeyEvent.keyCode
                when (code) {
                    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> {
                        digit('0' + (code - android.view.KeyEvent.KEYCODE_0))
                        true
                    }
                    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> {
                        digit('0' + (code - android.view.KeyEvent.KEYCODE_NUMPAD_0))
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DEL -> {
                        backspace()
                        true
                    }
                    else -> false
                }
            },
        ) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(4) { i ->
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (i < entered.length) style.accent else Color.White.copy(alpha = 0.18f)),
                    )
                }
            }
            Text(
                error ?: " ",
                color = DangerRed,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
            )
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✕"))
            Column(Modifier.align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEachIndexed { c, label ->
                            KeyButton(label, if (r == 0 && c == 0) Modifier.initialFocus() else Modifier) {
                                when (label) {
                                    "⌫" -> backspace()
                                    "✕" -> vm.dismiss(d)
                                    else -> digit(label[0])
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(width = 88.dp, height = 58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 24.sp, fontWeight = FontWeight.Medium, color = if (focused) TextDark else Color.White)
    }
}

@Composable
private fun ConfirmDialog(vm: LauncherViewModel, d: DialogState.Confirm) {
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 520.dp) {
            DialogTitle(d.title)
            Text(d.message, fontSize = 16.sp, color = Color.White.copy(alpha = 0.8f))
            Spacer(Modifier.height(24.dp))
            Row(Modifier.align(Alignment.End)) {
                // Cancel gets focus so an accidental OK never confirms something destructive.
                TvButton("Cancel", modifier = Modifier.initialFocus()) { vm.dismiss(d) }
                Spacer(Modifier.width(12.dp))
                TvButton(d.confirmLabel, selected = true) {
                    vm.dismiss(d)
                    d.onConfirm()
                }
            }
        }
    }
}

@Composable
private fun InfoDialog(vm: LauncherViewModel, d: DialogState.Info) {
    TvDialog(onDismiss = { vm.dismiss(d) }) {
        Panel(width = 720.dp) {
            DialogTitle(d.title)
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text(d.message, fontSize = 16.sp, lineHeight = 23.sp, color = Color.White.copy(alpha = 0.85f))
            }
            Spacer(Modifier.height(20.dp))
            TvButton("Got it", modifier = Modifier.align(Alignment.End).initialFocus(), selected = true) { vm.dismiss(d) }
        }
    }
}

// ------------------------------------------------------------------ inputs & quick settings

@Composable
private fun InputsDialog(vm: LauncherViewModel) {
    val inputs = vm.tvInputs
    TvDialog(onDismiss = { vm.dismiss(DialogState.Inputs) }) {
        Panel(width = 480.dp) {
            DialogTitle("Inputs")
            if (inputs.isEmpty()) {
                Text("This device has no HDMI inputs.", fontSize = 16.sp, color = Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.height(20.dp))
                TvButton("OK", modifier = Modifier.align(Alignment.End).initialFocus()) { vm.dismiss(DialogState.Inputs) }
            } else {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    inputs.forEachIndexed { i, input ->
                        MenuRow(input.label, leading = "📺", modifier = if (i == 0) Modifier.initialFocus() else Modifier) {
                            vm.dismiss(DialogState.Inputs)
                            vm.openInput(input)
                        }
                    }
                }
            }
        }
    }
}

private data class QuickAction(val emoji: String, val label: String, val action: String?)

private val QuickActions = listOf(
    QuickAction("📶", "Network", Settings.ACTION_WIFI_SETTINGS),
    QuickAction("🎮", "Remotes & accessories", Settings.ACTION_BLUETOOTH_SETTINGS),
    QuickAction("🖥️", "Display & sound", Settings.ACTION_DISPLAY_SETTINGS),
    QuickAction("📦", "Apps", Settings.ACTION_APPLICATION_SETTINGS),
    QuickAction("💾", "Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
    QuickAction("🕒", "Date & time", Settings.ACTION_DATE_SETTINGS),
    QuickAction("♿", "Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS),
    QuickAction("🌙", "System screensaver", Settings.ACTION_DREAM_SETTINGS),
    QuickAction("⚙️", "All settings", Settings.ACTION_SETTINGS),
)

@Composable
private fun QuickSettingsDialog(vm: LauncherViewModel) {
    TvDialog(onDismiss = { vm.dismiss(DialogState.QuickSettings) }) {
        Panel(width = 760.dp) {
            DialogTitle("Quick settings", vm.storageSummary())
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                QuickActions.chunked(3).forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEachIndexed { c, qa ->
                            QuickTile(qa, Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.initialFocus() else Modifier)) {
                                vm.dismiss(DialogState.QuickSettings)
                                qa.action?.let { vm.openSystemSettings(it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(qa: QuickAction, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.07f))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(qa.emoji, fontSize = 24.sp)
        Text(qa.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (focused) TextDark else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ screensaver

@Composable
fun Screensaver(vm: LauncherViewModel) {
    val prefs by vm.prefs.collectAsState()
    val image by vm.wallpaper.collectAsState()
    val weather by vm.weather.collectAsState()
    TvDialog(onDismiss = { vm.dismissScreensaver() }, fullScreen = true) {
        var pos by remember { mutableStateOf(Offset(0.07f, 0.55f)) }
        LaunchedEffect(Unit) {
            // Drift slowly to avoid burn-in on OLED panels.
            while (true) {
                delay(45_000)
                pos = Offset(Random.nextFloat() * 0.5f + 0.05f, Random.nextFloat() * 0.55f + 0.08f)
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown) vm.dismissScreensaver()
                    true
                }
                .initialFocus()
                .focusable(),
        ) {
            WallpaperLayer(prefs, image, extraDim = 0.4f)
            val x by animateDpAsState(maxWidth * pos.x, tween(3000), label = "ssX")
            val y by animateDpAsState(maxHeight * pos.y, tween(3000), label = "ssY")
            Column(Modifier.offset(x = x, y = y)) {
                ClockText(prefs.clock24h, showSeconds = false, big = true)
                if (prefs.weatherEnabled && weather != null) {
                    Spacer(Modifier.height(16.dp))
                    WeatherWidget(weather, prefs.fahrenheit, prefs.weatherCity)
                }
            }
        }
    }
}
