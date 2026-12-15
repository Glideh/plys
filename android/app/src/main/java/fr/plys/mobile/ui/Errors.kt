package fr.plys.mobile.ui

import android.content.Context
import fr.plys.mobile.R
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.Failure

fun Context.errorMessage(error: ClientException): String = when (error.failure) {
    Failure.URL -> getString(R.string.error_url)
    Failure.NETWORK -> getString(R.string.error_network)
    Failure.CREDENTIALS -> getString(R.string.error_credentials)
    Failure.SESSION -> getString(R.string.error_session)
    Failure.SETUP -> getString(R.string.error_setup)
    Failure.DEVICE_LOGIN -> getString(R.string.error_device_login)
    Failure.BUSY -> getString(R.string.error_busy)
    Failure.RATE_LIMITED -> getString(R.string.error_rate_limited)
    Failure.NOT_FOUND -> getString(R.string.error_not_found)
    Failure.HOME_UNAVAILABLE -> getString(R.string.error_home_unavailable)
    Failure.SUBTITLES -> getString(R.string.error_subtitles)
    Failure.SUBTITLES_QUOTA -> getString(R.string.error_subtitles_quota)
    Failure.SUBTITLES_ONLINE -> getString(R.string.error_subtitles_online)
    Failure.STORAGE -> getString(R.string.error_storage)
    Failure.RESPONSE -> getString(R.string.error_response)
    Failure.SERVER -> getString(R.string.error_server, error.status)
}
