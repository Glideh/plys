package fr.plys.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.plys.mobile.ui.CastScreen
import fr.plys.mobile.ui.CatalogApp
import fr.plys.mobile.ui.CatalogViewModel
import fr.plys.mobile.ui.PlaybackScreen
import fr.plys.mobile.ui.PlysTheme
import fr.plys.mobile.ui.screenOrientation

class MainActivity : ComponentActivity() {
    private val model: CatalogViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        // The app is dark whatever the system theme: the bars keep light icons over it.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener { splash ->
            splash.view.animate().alpha(0f).setDuration(280L).withEndAction { splash.remove() }.start()
        }
        setContent {
            PlysTheme {
                val state by model.state.collectAsStateWithLifecycle()
                val item = state.playback
                // Picked from the cast button, a renderer plays every video started until the phone is picked again.
                val castTarget by (application as PlysApplication).cast.target.collectAsStateWithLifecycle()
                val playingHere = item != null && castTarget == null
                LaunchedEffect(playingHere) { requestedOrientation = screenOrientation(playing = playingHere) }
                val renderer = castTarget
                if (item != null && renderer != null) {
                    CastScreen(item, state.playbackPosition, model.api, renderer, model::closePlayer, state.playbackSource, state.playbackSelection)
                } else if (item != null) {
                    PlaybackScreen(item, state.playbackPosition, model.api, model::closePlayer, state.playbackSource, state.playbackSelection)
                } else {
                    CatalogApp(model, state, Modifier.fillMaxSize())
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Silent and non-blocking: a newer release only shows up later as a badge on the menu and an entry in it.
        (application as PlysApplication).updater.foreground()
    }
}
