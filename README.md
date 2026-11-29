# Orbit Launcher

A fast, clean app-grid launcher for Google TV / Android TV (Android 10+), built with Kotlin and Jetpack Compose.

## Features

**App management**
- Favorites row, "Recently used" row and a full app grid with folders
- Long-press OK (or the Menu key) on any app for: favorite, move, add to folder, lock, hide, app info, uninstall
- Move mode: arrows reposition the tile live, OK drops it
- Sort: custom order, A–Z or most used
- Shows phone/tablet apps without a TV banner (optional)

**Widgets**: clock (12/24h, optional seconds), weather (Open-Meteo, no API key), network status

**Personalization**: 9 accent colors, 4 tile sizes, label modes, animation speed (Off / Fast / Smooth), pure-black panels, gradient wallpapers, photo of the day, image from a URL or file, wallpaper dimming

**Power tools**: optional no-ADB Home button override, app search with ranking and voice input, "search everywhere" hand-off to the system, HDMI input switching (TVs only), quick settings shortcuts, burn-in-safe clock screensaver, parental PIN for apps and settings, export/import of layout and settings

## Why it's fast
- Banners/icons are decoded off the main thread at the exact size drawn, de-duplicated and kept in a memory-bounded LRU cache
- App list is cached on disk, so the grid appears instantly on boot and refreshes in the background
- Focus scale, shadow and fades run in `graphicsLayer`, so moving focus never re-lays-out the grid
- Only the clock recomposes every minute; everything else recomposes only when its data changes
- Dialogs skip the window animation; content does a 140 ms fade/scale (or none with Animations: Off)
- R8 minification + resource shrinking on release builds, plus ProfileInstaller for Compose's baseline profiles
- Gives memory back when the system asks (helps it survive on 1.5–2 GB sticks)

## Build

Requirements: Android Studio (Ladybug or newer) or JDK 17 + Android SDK 35.

1. Android Studio → **Open** → select this folder. Let Gradle sync finish.
2. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**, or from a terminal:
   ```
   gradlew assembleRelease        (Windows)
   ./gradlew assembleRelease      (macOS/Linux)
   ```
3. The APK is at `app/build/outputs/apk/release/app-release.apk` (signed with the debug key so it installs directly).

## Install on the TV

1. On the TV: **Settings › System › About**, click **Android TV OS build** 7 times to enable Developer options.
2. **Settings › System › Developer options**: turn on **USB debugging** (and **Wireless debugging** on Google TV).
3. From your computer (same Wi-Fi):
   ```
   adb connect <tv-ip-address>:5555
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
   On newer Google TV builds use `adb pair <ip>:<port>` first with the code shown under Wireless debugging.

## Make it your Home button

Google TV wires the Home button to its own launcher. Two options:

**Option 1: no computer needed**
Orbit **Settings › Home screen › Home button override**, then turn on **Orbit Home button** in the Accessibility list that opens.
It catches the Home key and, for remotes that don't send one, brings Orbit back whenever the stock home screen appears. Turn it off in Accessibility settings to undo.

**Option 2: ADB (most reliable)**
```
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
```
Press Home and pick Orbit Launcher. To undo:
```
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tungsten.setupwraith
```
On a Chromecast with Google TV this also disables the remote's YouTube button.

## CI

Every push builds a release APK on GitHub Actions (`.github/workflows/build.yml`). Download it from the run's **Artifacts** section.

## Remote controls cheat sheet

| Where | Key | Action |
|---|---|---|
| Any tile | OK | Open |
| Any tile | Hold OK / Menu | App menu |
| Move mode | Arrows | Reposition |
| Move mode | OK / Back | Drop |
| Home | Back | Jump to first tile |
| Home | Any letter key | Search |
| PIN pad | Number keys | Enter digits |

## Project layout

```
app/src/main/java/dev/orbit/launcher/
  LauncherApp.kt          singletons, memory trimming
  MainActivity.kt         Home intent handling, lifecycle
  data/                   models, JSON store, app repository, icon cache, weather, wallpapers, network/inputs
  ui/                     ViewModel, home grid, tiles & components, dialogs, settings, search, theme
```
