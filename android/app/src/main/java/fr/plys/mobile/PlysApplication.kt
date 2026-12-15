package fr.plys.mobile

import android.app.Application
import fr.plys.mobile.cast.CastManager
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.SecureSessionStore
import fr.plys.mobile.update.AppUpdater
import fr.plys.mobile.ui.PlaybackBuffer

class PlysApplication : Application() {
    val api by lazy { PlysApi(SecureSessionStore(this)) }
    val updater by lazy { AppUpdater(this) }
    val playbackBuffer by lazy { PlaybackBuffer(this) }
    val cast by lazy { CastManager(this) }
}
