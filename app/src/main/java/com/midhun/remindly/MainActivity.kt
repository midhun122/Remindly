package com.midhun.remindly

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.midhun.remindly.data.RemindlyStore
import com.midhun.remindly.data.ThemeMode
import com.midhun.remindly.ui.components.SplashLaunch
import com.midhun.remindly.ui.theme.RemindlyTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {

    // Goes up every time the app returns to the front, so permission statuses on the
    // Settings screen refresh after the user comes back from a system settings page.
    private var resumeTick by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate so the system splash hands off to our own window.
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val store = RemindlyStore(applicationContext)
        // Read the saved theme before the first frame so the app never flashes the wrong theme.
        val initialMode = runBlocking { store.themeMode.first() }

        setContent {
            val scope = rememberCoroutineScope()
            // Saved so rotation or returning from the background never replays the introduction.
            var showSplash by rememberSaveable { mutableStateOf(true) }
            // True once the splash word has landed on the home header; the dashboard is shown
            // instantly at that moment (the splash background still covers it) and then the
            // splash background dissolves to reveal it.
            var splashRevealed by remember { mutableStateOf(false) }
            val dashboardVisible = !showSplash || splashRevealed
            val themeMode by store.themeMode.collectAsState(initial = initialMode)
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // The launch surface is near-black, so system bars use light icons during it even
            // when the user's saved preference is light mode.
            DisposableEffect(darkTheme, showSplash, splashRevealed) {
                val useDarkBars = (showSplash && !splashRevealed) || darkTheme
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { useDarkBars },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { useDarkBars }
                )
                onDispose {}
            }

            Box(Modifier.fillMaxSize()) {
                // The real dashboard is already composed underneath the introduction, so loading
                // reminders and scheduling alarms are not delayed by the animation.
                Box(Modifier.fillMaxSize().alpha(if (dashboardVisible) 1f else 0f)) {
                    RemindlyTheme(darkTheme = darkTheme) {
                        RemindlyApp(
                            store = store,
                            themeMode = themeMode,
                            onThemeModeChange = { mode -> scope.launch { store.setThemeMode(mode) } },
                            resumeTick = resumeTick
                        )
                    }
                }
                if (showSplash) {
                    RemindlyTheme(darkTheme = true) {
                        SplashLaunch(
                            onReveal = { splashRevealed = true },
                            onFinished = { showSplash = false }
                        )
                    }
                }
            }
        }
    }
}
