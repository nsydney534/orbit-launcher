package dev.orbit.launcher

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.orbit.launcher.ui.HomeScreen
import dev.orbit.launcher.ui.LauncherViewModel
import dev.orbit.launcher.ui.OrbitTheme

class MainActivity : ComponentActivity() {
    private val vm: LauncherViewModel by viewModels()

    /** True from onStop until the next onResume, i.e. while another app was in front. */
    private var cameBackFromBackground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs by vm.prefs.collectAsState()
            OrbitTheme(prefs, vm.icons) {
                HomeScreen(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Pressing Home while already on the home screen jumps to the top;
            // coming back from an app keeps your place.
            vm.onHomePressed(jumpToTop = !cameBackFromBackground)
        }
    }

    override fun onResume() {
        super.onResume()
        cameBackFromBackground = false
        vm.onResumed()
    }

    override fun onPause() {
        vm.onPaused()
        super.onPause()
    }

    override fun onStop() {
        cameBackFromBackground = true
        vm.onStopped()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        vm.onUserActivity()
        return super.dispatchKeyEvent(event)
    }
}
