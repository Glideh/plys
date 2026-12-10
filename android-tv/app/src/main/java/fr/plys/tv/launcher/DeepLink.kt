package fr.plys.tv.launcher

import fr.plys.tv.BuildConfig
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * A link into the app, `plys://play/<item>?server=<server>` or `plys://item/<item>?server=<server>`: from the
 * launcher's Watch Next row, another app or `adb shell am start -d`. Only identifiers are taken from the link: the
 * address of a paired server comes from the servers the app already knows, so a link cannot send the user's tokens
 * elsewhere.
 */
data class DeepLink(val action: Action, val itemId: String, val serverId: String? = null) {
    enum class Action(val host: String) { PLAY("play"), OPEN("item") }

    fun uri(scheme: String = BuildConfig.DEEP_LINK_SCHEME): String =
        "$scheme://${action.host}/$itemId" + (serverId?.let { "?server=" + URLEncoder.encode(it, "UTF-8") } ?: "")

    companion object {
        fun parse(value: String?, scheme: String = BuildConfig.DEEP_LINK_SCHEME): DeepLink? {
            val uri = try { URI(value ?: return null) } catch (_: URISyntaxException) { return null }
            if (!uri.scheme.equals(scheme, ignoreCase = true)) return null
            val action = Action.entries.firstOrNull { it.host == uri.host?.lowercase() } ?: return null
            val itemId = uri.path?.trim('/')?.takeIf(::isUuid) ?: return null
            val server = uri.rawQuery?.split('&')
                ?.map { it.split('=', limit = 2) }
                ?.firstOrNull { it[0] == "server" }
                ?.getOrNull(1)
                ?.let { URLDecoder.decode(it, "UTF-8") }
            if (server != null && !isUuid(server)) return null
            return DeepLink(action, itemId.lowercase(), server?.lowercase())
        }

        private fun isUuid(value: String): Boolean =
            value.length == 36 && runCatching { UUID.fromString(value) }.isSuccess
    }
}
