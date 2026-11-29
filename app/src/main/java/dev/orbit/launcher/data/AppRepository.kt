package dev.orbit.launcher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import java.text.Collator

/**
 * Source of truth for installed, launchable apps.
 *
 * Starts instantly from the cached list of the previous run, then refreshes in the
 * background and whenever a package is installed, removed or updated.
 */
class AppRepository(
    private val context: Context,
    private val store: Store,
    private val icons: IconCache,
) {
    private val pm = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _apps = MutableStateFlow(store.read<List<AppEntry>>(CACHE, emptyList()))
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    @Volatile
    private var includePhoneApps = true
    private var job: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let { icons.invalidatePackage(it) }
            refresh()
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    fun setIncludePhoneApps(value: Boolean) {
        includePhoneApps = value
        refresh()
    }

    @Synchronized
    fun refresh() {
        job?.cancel()
        job = scope.launch {
            val list = try {
                query()
            } catch (e: Exception) {
                return@launch
            }
            if (list != _apps.value) {
                _apps.value = list
                store.write(CACHE, ListSerializer(AppEntry.serializer()), list)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun query(): List<AppEntry> {
        val self = context.packageName
        val seenPackages = HashSet<String>()
        val out = ArrayList<AppEntry>()

        fun collect(category: String, leanback: Boolean) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == self) continue
                if (!seenPackages.add(ai.packageName)) continue
                val label = ri.loadLabel(pm).toString().trim().ifEmpty { ai.packageName }
                out += AppEntry(
                    key = "${ai.packageName}/${ai.name}",
                    pkg = ai.packageName,
                    cls = ai.name,
                    label = label,
                    leanback = leanback,
                )
            }
        }

        // TV apps first so a package with both a TV and phone activity uses the TV one.
        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, leanback = true)
        if (includePhoneApps) collect(Intent.CATEGORY_LAUNCHER, leanback = false)

        val collator = Collator.getInstance()
        return out.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private companion object {
        const val CACHE = "apps_cache.json"
    }
}
