package fr.plys.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.plys.tv.launcher.DeepLink
import fr.plys.tv.ui.PlysTheme
import fr.plys.tv.ui.CatalogViewModel
import fr.plys.tv.ui.CatalogApp
import fr.plys.tv.ui.PlaybackScreen

class MainActivity : ComponentActivity() {
    private val model: CatalogViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Silent and non-blocking: a newer release only shows up later as an entry in the rail.
        (application as PlysApplication).updater.start()
        splashScreen.setOnExitAnimationListener { splash ->
            splash.view.animate().alpha(0f).setDuration(280L).withEndAction { splash.remove() }.start()
        }
        // A recreated activity already followed the link it was started with.
        if (savedInstanceState == null) followLink(intent)
        setContent {
            PlysTheme {
                    val state by model.state.collectAsStateWithLifecycle()
                    val item = state.playback
                    if (item != null) {
                        PlaybackScreen(item, state.playbackPosition, model.api, model::closePlayer, state.playbackSource, state.playbackSelection)
                    } else {
                        CatalogApp(model, state, Modifier.fillMaxSize())
                    }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        followLink(intent)
    }

    private fun followLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        DeepLink.parse(intent.dataString)?.let(model::openLink)
    }
}
