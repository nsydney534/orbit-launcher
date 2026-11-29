package dev.orbit.launcher.data

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetKind { Offline, Wifi, Ethernet, Other }

class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(current())
    val state: StateFlow<NetKind> = _state.asStateFlow()

    init {
        try {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    _state.value = kindOf(caps)
                }

                override fun onLost(network: Network) {
                    _state.value = NetKind.Offline
                }
            })
        } catch (e: Exception) {
            // Some TV builds throw if too many callbacks are registered; the initial value still works.
        }
    }

    private fun current(): NetKind {
        val manager = cm ?: return NetKind.Offline
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return NetKind.Offline
        return kindOf(caps)
    }

    private fun kindOf(caps: NetworkCapabilities): NetKind = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetKind.Ethernet
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.Wifi
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetKind.Other
        else -> NetKind.Offline
    }
}

data class TvInputItem(val id: String, val label: String)

object SystemInfo {
    /** HDMI and other passthrough inputs (empty on streaming sticks). */
    fun tvInputs(ctx: Context): List<TvInputItem> {
        return try {
            val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
            tim.tvInputList
                .filter { it.isPassthroughInput }
                .map { TvInputItem(it.id, (it.loadCustomLabel(ctx) ?: it.loadLabel(ctx)).toString()) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun inputIntent(id: String): Intent =
        Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id))

    fun storageSummary(ctx: Context): String {
        return try {
            val s = StatFs(Environment.getDataDirectory().path)
            "${Formatter.formatShortFileSize(ctx, s.availableBytes)} free of ${Formatter.formatShortFileSize(ctx, s.totalBytes)}"
        } catch (e: Exception) {
            "Unknown"
        }
    }
}

fun Context.startSafely(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: Exception) {
    false
}
