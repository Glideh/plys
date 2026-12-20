package fr.plys.mobile.data

/** The scheme picked beside the server address on the sign-in screen, so that it is not typed. */
enum class Scheme(val prefix: String) {
    HTTPS("https://"),
    HTTP("http://"),
}

/** A server address as the sign-in screen shows it: a scheme picker (HTTPS by default) and the rest of the URL. */
data class ServerAddress(val scheme: Scheme = Scheme.HTTPS, val address: String = "") {
    /** The URL to sign in to, or an empty string while no address is entered. */
    val url: String get() = address.trim().let { if (it.isEmpty()) "" else scheme.prefix + it }

    /** The field changed to [value]: a scheme typed or pasted in it moves to the picker. */
    fun edit(value: String): ServerAddress = parse(value, scheme, trimSlash = false)

    companion object {
        /** Splits a saved server URL (`https://host/`) into the picker and the field. */
        fun from(url: String): ServerAddress = parse(url, Scheme.HTTPS, trimSlash = true)

        private fun parse(value: String, fallback: Scheme, trimSlash: Boolean): ServerAddress {
            val trimmed = value.trimStart()
            val scheme = Scheme.entries.firstOrNull { trimmed.startsWith(it.prefix, ignoreCase = true) }
                ?: return ServerAddress(fallback, value)
            val rest = trimmed.substring(scheme.prefix.length)
            return ServerAddress(scheme, if (trimSlash) rest.trimEnd().removeSuffix("/") else rest)
        }
    }
}
