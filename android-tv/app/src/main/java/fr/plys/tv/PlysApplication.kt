package fr.plys.tv

import android.app.Application
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.SecureSessionStore
import fr.plys.tv.launcher.WatchNext
import fr.plys.tv.update.AppUpdater
import fr.plys.tv.ui.PlaybackBuffer

class PlysApplication : Application() {
    val api by lazy { PlysApi(SecureSessionStore(this)) }
    val updater by lazy { AppUpdater(this) }
    val watchNext by lazy { WatchNext(this, api) }
    val playbackBuffer by lazy { PlaybackBuffer(this) }
}
