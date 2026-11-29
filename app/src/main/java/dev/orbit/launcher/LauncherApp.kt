package dev.orbit.launcher

import android.app.Application
import android.content.ComponentCallbacks2
import dev.orbit.launcher.data.AppRepository
import dev.orbit.launcher.data.IconCache
import dev.orbit.launcher.data.NetworkMonitor
import dev.orbit.launcher.data.Store
import dev.orbit.launcher.data.Wallpapers

class LauncherApp : Application() {
    lateinit var store: Store
        private set
    lateinit var icons: IconCache
        private set
    lateinit var repo: AppRepository
        private set
    lateinit var network: NetworkMonitor
        private set
    lateinit var wallpapers: Wallpapers
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(filesDir)
        icons = IconCache(this)
        repo = AppRepository(this, store, icons)
        network = NetworkMonitor(this)
        wallpapers = Wallpapers(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Low-RAM TV sticks kill background apps aggressively; giving memory back
        // while a video app is in front makes it much more likely we survive.
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> icons.clear()
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> icons.trimToHalf()
        }
    }
}
