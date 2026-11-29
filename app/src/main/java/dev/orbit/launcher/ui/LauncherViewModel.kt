package dev.orbit.launcher.ui

import android.app.Application
import android.app.SearchManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.orbit.launcher.HomeButtonService
import dev.orbit.launcher.LauncherApp
import dev.orbit.launcher.data.AppEntry
import dev.orbit.launcher.data.Backup
import dev.orbit.launcher.data.Folder
import dev.orbit.launcher.data.IconCache
import dev.orbit.launcher.data.LayoutState
import dev.orbit.launcher.data.NetKind
import dev.orbit.launcher.data.Prefs
import dev.orbit.launcher.data.SortMode
import dev.orbit.launcher.data.SystemInfo
import dev.orbit.launcher.data.TvInputItem
import dev.orbit.launcher.data.WallpaperKind
import dev.orbit.launcher.data.WeatherApi
import dev.orbit.launcher.data.WeatherNow
import dev.orbit.launcher.data.startSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

enum class Screen { Home, Search, Settings }
enum class Section { Favorites, Recents, All, Folder, Search }
enum class PinMode { Verify, Set }

data class MoveState(val key: String, val section: Section, val working: List<String>)

@Immutable
sealed interface GridEntry {
    val key: String
    val sortLabel: String
}

@Immutable
data class AppItem(val app: AppEntry) : GridEntry {
    override val key: String get() = app.key
    override val sortLabel: String get() = app.label
}

@Immutable
data class FolderItem(val folder: Folder, val apps: List<AppEntry>) : GridEntry {
    override val key: String get() = FOLDER_PREFIX + folder.id
    override val sortLabel: String get() = folder.name
}

const val FOLDER_PREFIX = "folder:"

@Immutable
data class HomeModel(
    val favorites: List<AppEntry> = emptyList(),
    val recents: List<AppEntry> = emptyList(),
    val grid: List<GridEntry> = emptyList(),
    /** Every non-hidden app, A–Z (search, settings lists). */
    val visible: List<AppEntry> = emptyList(),
    /** Every installed app, A–Z. */
    val all: List<AppEntry> = emptyList(),
    val prefetch: List<AppEntry> = emptyList(),
)

sealed interface DialogState {
    data class AppMenu(val app: AppEntry, val section: Section, val folderId: String? = null) : DialogState
    data class FolderView(val folderId: String) : DialogState
    data class FolderMenu(val folderId: String) : DialogState
    data class FolderPicker(val app: AppEntry) : DialogState
    data class TextPrompt(
        val title: String,
        val initial: String = "",
        val hint: String = "",
        val onDone: (String) -> Unit,
    ) : DialogState
    data class Pin(val title: String, val mode: PinMode, val onSuccess: (String) -> Unit) : DialogState
    data class Confirm(
        val title: String,
        val message: String,
        val confirmLabel: String = "OK",
        val onConfirm: () -> Unit,
    ) : DialogState
    data class Info(val title: String, val message: String) : DialogState
    data object Inputs : DialogState
    data object QuickSettings : DialogState
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val launcher = application as LauncherApp
    private val ctx: Context get() = getApplication()
    private val store = launcher.store
    private val repo = launcher.repo
    private val mainHandler = Handler(Looper.getMainLooper())
    val icons: IconCache = launcher.icons

    private val _prefs = MutableStateFlow(store.read(PREFS_FILE, Prefs()))
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private val _layout = MutableStateFlow(store.read(LAYOUT_FILE, LayoutState()))
    val layout: StateFlow<LayoutState> = _layout.asStateFlow()

    private val _weather = MutableStateFlow(store.read<WeatherNow?>(WEATHER_FILE, null))
    val weather: StateFlow<WeatherNow?> = _weather.asStateFlow()

    val network: StateFlow<NetKind> = launcher.network.state
    val wallpaper: StateFlow<ImageBitmap?> = launcher.wallpapers.image

    private val _move = MutableStateFlow<MoveState?>(null)
    val move: StateFlow<MoveState?> = _move.asStateFlow()

    val home: StateFlow<HomeModel> =
        combine(repo.apps, _layout, _prefs.map { it.sort }.distinctUntilChanged()) { apps, layout, sort ->
            buildHome(apps, layout, sort)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, buildHome(repo.apps.value, _layout.value, _prefs.value.sort))

    var screen by mutableStateOf(Screen.Home)
        private set
    var searchSeed by mutableStateOf("")
        private set
    val dialogs = mutableStateListOf<DialogState>()
    var screensaver by mutableStateOf(false)
        private set
    var homeServiceEnabled by mutableStateOf(false)
        private set

    /** Emits when the UI should jump back to the first tile (Home pressed while visible). */
    val homeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val tvInputs: List<TvInputItem> by lazy { SystemInfo.tvInputs(ctx) }

    @Volatile
    private var lastActivity = SystemClock.uptimeMillis()
    private var pendingLaunch: String? = null
    private var resumed = false

    init {
        viewModelScope.launch {
            _prefs.map { it.showPhoneApps }.distinctUntilChanged().collect { repo.setIncludePhoneApps(it) }
        }
        viewModelScope.launch {
            _prefs.drop(1).debounce(300).collect { p ->
                withContext(Dispatchers.IO) { store.write(PREFS_FILE, Prefs.serializer(), p) }
            }
        }
        viewModelScope.launch {
            _layout.drop(1).debounce(300).collect { l ->
                withContext(Dispatchers.IO) { store.write(LAYOUT_FILE, LayoutState.serializer(), l) }
            }
        }
        viewModelScope.launch {
            _prefs.map { Triple(it.weatherEnabled, it.weatherLat, it.weatherLon) }
                .distinctUntilChanged()
                .collectLatest { (enabled, lat, lon) ->
                    if (!enabled || (lat == 0.0 && lon == 0.0)) return@collectLatest
                    while (true) {
                        val w = WeatherApi.current(lat, lon)
                        if (w != null) {
                            _weather.value = w
                            withContext(Dispatchers.IO) { store.write(WEATHER_FILE, WeatherNow.serializer(), w) }
                        }
                        delay(if (w == null) 5 * 60_000L else 30 * 60_000L)
                    }
                }
        }
        viewModelScope.launch {
            _prefs.map { it.wallpaper to it.wallpaperUrl }.distinctUntilChanged().collectLatest { (kind, url) ->
                val ok = launcher.wallpapers.apply(kind, url)
                if (!ok) toast("Couldn't load the wallpaper. Showing the default instead.")
            }
        }
        viewModelScope.launch {
            home.map { it.prefetch }.distinctUntilChanged().collect { icons.prefetch(it) }
        }
        // Built-in screensaver: only while the launcher is in front and nothing is open.
        viewModelScope.launch {
            while (true) {
                delay(10_000)
                val minutes = _prefs.value.screensaverMinutes
                if (minutes > 0 && resumed && !screensaver && dialogs.isEmpty() && screen == Screen.Home &&
                    _move.value == null && SystemClock.uptimeMillis() - lastActivity > minutes * 60_000L
                ) {
                    screensaver = true
                }
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    fun onResumed() {
        resumed = true
        homeServiceEnabled = HomeButtonService.isEnabled(ctx)
        lastActivity = SystemClock.uptimeMillis()
        repo.refresh()
        if (_prefs.value.wallpaper == WallpaperKind.Daily) {
            viewModelScope.launch { launcher.wallpapers.apply(WallpaperKind.Daily, "") }
        }
    }

    fun onPaused() {
        resumed = false
    }

    fun onStopped() {
        pendingLaunch?.let { recordLaunch(it) }
        pendingLaunch = null
        flush()
    }

    fun onUserActivity() {
        lastActivity = SystemClock.uptimeMillis()
    }

    fun onHomePressed(jumpToTop: Boolean) {
        screensaver = false
        dialogs.clear()
        screen = Screen.Home
        _move.value = null
        if (jumpToTop) homeEvents.tryEmit(Unit)
    }

    private fun flush() {
        store.write(PREFS_FILE, Prefs.serializer(), _prefs.value)
        store.write(LAYOUT_FILE, LayoutState.serializer(), _layout.value)
    }

    // ---------------------------------------------------------------- navigation

    fun openSearch(seed: String = "") {
        searchSeed = seed
        screen = Screen.Search
    }

    fun openSettings() {
        if (_prefs.value.lockSettings) requirePin("Enter PIN to open settings") { screen = Screen.Settings }
        else screen = Screen.Settings
    }

    fun closeScreen() {
        screen = Screen.Home
        onUserActivity()
    }

    fun push(d: DialogState) {
        dialogs.add(d)
    }

    fun dismiss(d: DialogState) {
        val i = dialogs.lastIndexOf(d)
        if (i >= 0) dialogs.removeAt(i)
        onUserActivity()
    }

    fun closeAll() {
        dialogs.clear()
    }

    fun startScreensaver() {
        dialogs.clear()
        screen = Screen.Home
        screensaver = true
    }

    fun dismissScreensaver() {
        screensaver = false
        onUserActivity()
    }

    // ---------------------------------------------------------------- prefs & layout

    fun updatePrefs(f: (Prefs) -> Prefs) = _prefs.update(f)

    private fun editLayout(f: (LayoutState) -> LayoutState) = _layout.update(f)

    fun toggleFavorite(key: String) = editLayout { l ->
        if (key in l.favorites) l.copy(favorites = l.favorites - key) else l.copy(favorites = l.favorites + key)
    }

    fun setHidden(key: String, hidden: Boolean) = editLayout { l ->
        l.copy(hidden = if (hidden) l.hidden + key else l.hidden - key)
    }

    fun resetLayout() {
        _layout.value = LayoutState()
        updatePrefs { it.copy(sort = SortMode.Custom) }
        toast("Home layout reset")
    }

    private fun recordLaunch(key: String) = editLayout { l ->
        l.copy(
            recents = (listOf(key) + l.recents.filter { it != key }).take(20),
            launchCounts = l.launchCounts + (key to ((l.launchCounts[key] ?: 0) + 1)),
        )
    }

    // ---------------------------------------------------------------- move / reorder

    fun startMove(key: String, section: Section) {
        val h = home.value
        when (section) {
            Section.Favorites -> _move.value = MoveState(key, section, h.favorites.map { it.key })
            Section.All -> {
                val keys = h.grid.map { it.key }
                if (_prefs.value.sort != SortMode.Custom) {
                    editLayout { it.copy(order = keys) }
                    updatePrefs { it.copy(sort = SortMode.Custom) }
                }
                _move.value = MoveState(key, section, keys)
            }
            else -> return
        }
    }

    fun moveBy(delta: Int) {
        val m = _move.value ?: return
        val list = m.working.toMutableList()
        val i = list.indexOf(m.key)
        if (i < 0) {
            endMove()
            return
        }
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return
        list.add(j, list.removeAt(i))
        _move.value = m.copy(working = list)
        val inList = list.toHashSet()
        when (m.section) {
            Section.Favorites -> editLayout { l -> l.copy(favorites = list + l.favorites.filter { it !in inList }) }
            Section.All -> editLayout { l -> l.copy(order = list + l.order.filter { it !in inList }) }
            else -> Unit
        }
    }

    fun endMove() {
        _move.value = null
    }

    // ---------------------------------------------------------------- folders

    fun createFolder(name: String, firstApp: String) {
        val id = UUID.randomUUID().toString().take(8)
        val folderKey = FOLDER_PREFIX + id
        val current = home.value.grid.map { it.key }
        editLayout { l ->
            val folders = l.folders.map { f -> f.copy(apps = f.apps - firstApp) } + Folder(id, name, listOf(firstApp))
            val idx = current.indexOf(firstApp)
            val order = if (idx >= 0) current.toMutableList().also { it[idx] = folderKey } else current + folderKey
            val seen = order.toHashSet()
            l.copy(folders = folders, order = order + l.order.filter { it !in seen && it != firstApp })
        }
        toast("Created folder “$name”")
    }

    fun addToFolder(key: String, folderId: String) = editLayout { l ->
        l.copy(folders = l.folders.map { f ->
            when {
                f.id == folderId -> if (key in f.apps) f else f.copy(apps = f.apps + key)
                else -> f.copy(apps = f.apps - key)
            }
        })
    }

    fun removeFromFolder(key: String, folderId: String) = editLayout { l ->
        val folderKey = FOLDER_PREFIX + folderId
        val order = l.order.filter { it != key }.toMutableList()
        val at = order.indexOf(folderKey)
        if (at >= 0) order.add(at + 1, key)
        l.copy(
            folders = l.folders.map { f -> if (f.id == folderId) f.copy(apps = f.apps - key) else f },
            order = order,
        )
    }

    fun renameFolder(folderId: String, name: String) = editLayout { l ->
        l.copy(folders = l.folders.map { if (it.id == folderId) it.copy(name = name) else it })
    }

    fun deleteFolder(folderId: String) = editLayout { l ->
        val folder = l.folders.firstOrNull { it.id == folderId } ?: return@editLayout l
        val folderKey = FOLDER_PREFIX + folderId
        val order = l.order.toMutableList()
        val at = order.indexOf(folderKey)
        if (at >= 0) {
            order.removeAt(at)
            order.addAll(at, folder.apps.filter { it !in order })
        }
        l.copy(folders = l.folders.filter { it.id != folderId }, order = order)
    }

    fun promptRenameFolder(folder: Folder) {
        push(DialogState.TextPrompt("Rename folder", folder.name) { renameFolder(folder.id, it) })
    }

    // ---------------------------------------------------------------- PIN lock

    fun hasPin(): Boolean = _prefs.value.pinHash.isNotEmpty()

    fun checkPin(pin: String): Boolean = hasPin() && hashPin(pin, _prefs.value.pinSalt) == _prefs.value.pinHash

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        updatePrefs { it.copy(pinHash = hashPin(pin, salt), pinSalt = salt) }
    }

    fun requirePin(title: String, action: () -> Unit) {
        if (!hasPin()) action() else push(DialogState.Pin(title, PinMode.Verify) { action() })
    }

    fun createPin(onDone: () -> Unit = {}) {
        push(DialogState.Pin("Create a 4-digit PIN", PinMode.Set) {
            toast("PIN saved")
            onDone()
        })
    }

    fun changePin() = requirePin("Enter your current PIN") {
        push(DialogState.Pin("Choose a new PIN", PinMode.Set) { toast("PIN changed") })
    }

    fun removePin() = requirePin("Enter your current PIN") {
        updatePrefs { it.copy(pinHash = "", pinSalt = "", lockSettings = false) }
        toast("PIN removed")
    }

    fun toggleLock(key: String) {
        val locked = key in _layout.value.locked
        when {
            locked -> requirePin("Enter PIN to unlock") { editLayout { it.copy(locked = it.locked - key) } }
            !hasPin() -> createPin { editLayout { it.copy(locked = it.locked + key) } }
            else -> editLayout { it.copy(locked = it.locked + key) }
        }
    }

    private fun hashPin(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    // ---------------------------------------------------------------- launching

    fun launch(app: AppEntry, bypassLock: Boolean = false) {
        if (!bypassLock && app.key in _layout.value.locked && hasPin()) {
            push(DialogState.Pin("Enter PIN to open ${app.label}", PinMode.Verify) { launch(app, bypassLock = true) })
            return
        }
        val category = if (app.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(category)
            .setComponent(ComponentName(app.pkg, app.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val ok = ctx.startSafely(intent) || run {
            val pm = ctx.packageManager
            val fallback = pm.getLeanbackLaunchIntentForPackage(app.pkg) ?: pm.getLaunchIntentForPackage(app.pkg)
            fallback != null && ctx.startSafely(fallback)
        }
        // Recents are updated once we're actually in the background so the row doesn't
        // visibly reshuffle during the launch animation.
        if (ok) pendingLaunch = app.key else toast("Couldn't open ${app.label}")
    }

    fun openAppInfo(app: AppEntry) {
        ctx.startSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)))
    }

    fun uninstall(app: AppEntry) {
        if (!ctx.startSafely(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)))) {
            openAppInfo(app)
        }
    }

    fun openSystemSettings(action: String) {
        if (!ctx.startSafely(Intent(action))) ctx.startSafely(Intent(Settings.ACTION_SETTINGS))
    }

    fun openInput(input: TvInputItem) {
        if (!ctx.startSafely(SystemInfo.inputIntent(input.id))) toast("Couldn't switch to ${input.label}")
    }

    fun globalSearch(query: String) {
        val intents = listOf(
            Intent("android.search.action.GLOBAL_SEARCH").putExtra(SearchManager.QUERY, query),
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query),
            Intent(Intent.ACTION_ASSIST),
        )
        if (intents.none { ctx.startSafely(it) }) toast("No system search is available on this device")
    }

    fun openHomeSettings() {
        if (!ctx.startSafely(Intent(Settings.ACTION_HOME_SETTINGS))) {
            push(DialogState.Info("Make Orbit your home screen", HOME_HELP))
        }
    }

    fun openHomeButtonSetup() {
        push(
            DialogState.Confirm(
                "Home button override",
                "Accessibility settings will open next. Choose \"Orbit Home button\" and turn it on. " +
                    "Android will warn you about what accessibility services can do; this one only watches for the Home key " +
                    "and for the built-in home screen opening. Turn it off there any time to undo.",
                "Open settings",
            ) {
                if (!ctx.startSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) openSystemSettings(Settings.ACTION_SETTINGS)
            },
        )
    }

    // ---------------------------------------------------------------- widgets & wallpaper

    fun setWeatherCity(name: String) {
        viewModelScope.launch {
            val geo = WeatherApi.geocode(name)
            if (geo == null) {
                toast("Couldn't find “$name”. Check the spelling or your connection.")
            } else {
                updatePrefs { it.copy(weatherEnabled = true, weatherCity = geo.name, weatherLat = geo.lat, weatherLon = geo.lon) }
                toast("Weather location: ${geo.name}")
            }
        }
    }

    fun refreshWeather() {
        val p = _prefs.value
        if (!p.weatherEnabled || (p.weatherLat == 0.0 && p.weatherLon == 0.0)) return
        viewModelScope.launch {
            val w = WeatherApi.current(p.weatherLat, p.weatherLon)
            if (w != null) _weather.value = w else toast("Weather unavailable right now")
        }
    }

    fun importWallpaper(uri: Uri) {
        viewModelScope.launch {
            if (launcher.wallpapers.importPicked(uri)) {
                updatePrefs { it.copy(wallpaper = WallpaperKind.Picked) }
                launcher.wallpapers.apply(WallpaperKind.Picked, "")
            } else {
                toast("Couldn't open that image")
            }
        }
    }

    fun storageSummary(): String = SystemInfo.storageSummary(ctx)

    // ---------------------------------------------------------------- backup

    private fun backupJson(): String =
        store.json.encodeToString(Backup.serializer(), Backup(prefs = _prefs.value, layout = _layout.value))

    private fun applyBackup(text: String) {
        val b = store.json.decodeFromString(Backup.serializer(), text)
        _prefs.value = b.prefs
        _layout.value = b.layout
    }

    fun exportTo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("no stream")
                out.use { it.write(backupJson().toByteArray()) }
                toast("Layout exported")
            } catch (e: Exception) {
                toast("Export failed")
            }
        }
    }

    /** Fallback for TVs with no file picker: writes into Downloads. */
    fun exportToDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, BACKUP_NAME)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val cr = ctx.contentResolver
                val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("insert failed")
                (cr.openOutputStream(uri) ?: error("no stream")).use { it.write(backupJson().toByteArray()) }
                toast("Saved to Downloads/$BACKUP_NAME")
            } catch (e: Exception) {
                toast("Export failed")
            }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = (ctx.contentResolver.openInputStream(uri) ?: error("no stream")).use { it.reader().readText() }
                withContext(Dispatchers.Main) { applyBackup(text) }
                toast("Layout restored")
            } catch (e: Exception) {
                toast("That file isn't an Orbit backup")
            }
        }
    }

    fun importFromDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cr = ctx.contentResolver
                val uri = cr.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("orbit-launcher-backup%"),
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
                )?.use { c ->
                    if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)) else null
                } ?: error("not found")
                val text = (cr.openInputStream(uri) ?: error("no stream")).use { it.reader().readText() }
                withContext(Dispatchers.Main) { applyBackup(text) }
                toast("Layout restored from Downloads")
            } catch (e: Exception) {
                toast("No backup found in Downloads")
            }
        }
    }

    fun toast(message: String) {
        mainHandler.post { Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        const val BACKUP_NAME = "orbit-launcher-backup.json"
        private const val PREFS_FILE = "prefs.json"
        private const val LAYOUT_FILE = "layout.json"
        private const val WEATHER_FILE = "weather.json"

        val HOME_HELP = """
            Google TV keeps its own home screen wired to the Home button. Two ways to make Orbit open instead:

            Option 1: no computer needed
            Orbit Settings › Home screen › Home button override, then turn on "Orbit Home button" in Accessibility settings. Turn it off there to undo.

            Option 2: ADB (most reliable)
            1. On the TV: Settings › System › About › click "Android TV OS build" 7 times, then turn on USB or Wireless debugging in Developer options.
            2. On a computer with ADB, connect to the TV and run:
               adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
               adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
            3. Press Home and choose Orbit Launcher if asked.
            To undo, run "adb shell pm enable" with the same two package names. On a Chromecast this also disables the remote's YouTube button.
        """.trimIndent()
    }
}

/** Pure function: turns installed apps + saved layout into what the home screen shows. */
fun buildHome(apps: List<AppEntry>, l: LayoutState, sort: SortMode): HomeModel {
    val byKey = HashMap<String, AppEntry>(apps.size * 2)
    val byPkg = HashMap<String, AppEntry>(apps.size * 2)
    for (a in apps) {
        byKey[a.key] = a
        byPkg.putIfAbsent(a.pkg, a)
    }
    // Falls back to the package if an app renamed its launch activity in an update.
    fun resolve(k: String): AppEntry? = byKey[k] ?: byPkg[k.substringBefore('/')]
    fun visible(a: AppEntry) = a.key !in l.hidden

    val favorites = l.favorites.mapNotNull(::resolve).filter(::visible).distinctBy { it.key }
    val recents = l.recents.mapNotNull(::resolve).filter(::visible).distinctBy { it.key }

    val inFolder = HashSet<String>()
    val folders = l.folders.mapNotNull { f ->
        val members = f.apps.mapNotNull(::resolve).filter { visible(it) && it.key !in inFolder }.distinctBy { it.key }
        members.forEach { inFolder += it.key }
        if (members.isEmpty()) null else FolderItem(f, members)
    }
    val loose = apps.filter { visible(it) && it.key !in inFolder }.map(::AppItem)

    val grid: List<GridEntry> = when (sort) {
        SortMode.Custom -> {
            val pos = HashMap<String, Int>()
            l.order.forEachIndexed { i, k -> pos.putIfAbsent(k, i) }
            // Apps not yet placed go to the end, alphabetically (apps list is already A–Z).
            (folders + loose).withIndex()
                .sortedWith(compareBy<IndexedValue<GridEntry>> { pos[it.value.key] ?: Int.MAX_VALUE }.thenBy { it.index })
                .map { it.value }
        }
        SortMode.Alphabetical -> folders.sortedBy { it.folder.name.lowercase() } + loose
        SortMode.MostUsed -> folders + loose.sortedByDescending { l.launchCounts[it.app.key] ?: 0 }
    }

    val visibleApps = apps.filter(::visible)
    val prefetch = buildList<AppEntry> {
        addAll(favorites)
        addAll(recents)
        for (e in grid) when (e) {
            is AppItem -> add(e.app)
            is FolderItem -> addAll(e.apps.take(4))
        }
    }.distinctBy { it.key }.take(60)

    return HomeModel(favorites, recents, grid, visibleApps, apps, prefetch)
}
