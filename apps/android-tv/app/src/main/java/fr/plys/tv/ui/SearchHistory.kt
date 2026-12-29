package fr.plys.tv.ui

import android.content.Context
import fr.plys.tv.data.Account
import java.util.Locale

/** How many previous searches the search page keeps. */
internal const val SEARCH_HISTORY_SIZE = 10

/**
 * The history once [term] was searched again: most recent first, an earlier search of the same term (whatever its
 * case) moved up rather than repeated, and the oldest ones dropped past [max]. A blank term leaves it as it was.
 */
internal fun withSearch(history: List<String>, term: String, max: Int = SEARCH_HISTORY_SIZE): List<String> {
    val search = term.trim()
    if (search.isEmpty()) return history
    val key = search.lowercase(Locale.ROOT)
    return (listOf(search) + history.filter { it.lowercase(Locale.ROOT) != key }).take(max)
}

/** The history without [term], whatever its case. */
internal fun withoutSearch(history: List<String>, term: String): List<String> {
    val key = term.trim().lowercase(Locale.ROOT)
    return history.filter { it.lowercase(Locale.ROOT) != key }
}

/** One search per line: the search field holds a single line. */
internal fun encodeSearchHistory(history: List<String>): String = history.joinToString("\n")

internal fun decodeSearchHistory(stored: String?): List<String> =
    stored.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }.take(SEARCH_HISTORY_SIZE)

/**
 * The searches validated on the home screen or the search page, kept in this device's local preferences between sessions.
 * Each account has its own, which it finds again after signing out and in.
 */
class SearchHistoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("search", Context.MODE_PRIVATE)

    fun read(account: Account): List<String> {
        // Versions up to 1.0.0 kept one history for the device: it goes to the first account opened since, and to no other.
        val shared = preferences.getString(SHARED_HISTORY, null)
        if (shared != null) {
            val edit = preferences.edit().remove(SHARED_HISTORY)
            if (key(account) !in preferences) edit.putString(key(account), shared)
            edit.apply()
        }
        return decodeSearchHistory(preferences.getString(key(account), null))
    }

    fun save(account: Account, history: List<String>) {
        preferences.edit().putString(key(account), encodeSearchHistory(history)).apply()
    }

    private fun key(account: Account) = "$SHARED_HISTORY ${account.key}"

    private companion object {
        const val SHARED_HISTORY = "history"
    }
}
