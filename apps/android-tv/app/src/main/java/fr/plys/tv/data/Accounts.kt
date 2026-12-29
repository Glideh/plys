package fr.plys.tv.data

import kotlinx.serialization.Serializable

/** What the account list shows of a user, kept on the device: another server cannot be asked before it is signed in to. */
@Serializable
data class AccountUser(val id: String, val name: String, val avatarUpdatedAt: String? = null)

/** The session of one account; [user] is unknown for a session saved by a version that only kept one. */
@Serializable
data class StoredSession(val server: String, val refreshToken: String, val user: AccountUser? = null) {
    /** A session whose user is unknown stands for any account of its server: signing in there again replaces it. */
    fun isSameAccount(other: StoredSession): Boolean =
        server == other.server && (user == null || other.user == null || user.id == other.user.id)
}

/** Every account signed in on this device, in the order they were added; [current] is null once signed out of the one in use. */
@Serializable
data class SavedAccounts(val sessions: List<StoredSession> = emptyList(), val current: Int? = null) {
    val currentSession: StoredSession? get() = current?.let(sessions::getOrNull)

    /** Makes [session] the current one, in place of the previous session of the same account. */
    fun opened(session: StoredSession): SavedAccounts {
        val known = sessions.indexOfFirst { it.isSameAccount(session) }
        return if (known < 0) SavedAccounts(sessions + session, sessions.size)
        else SavedAccounts(sessions.toMutableList().also { it[known] = session }, known)
    }

    fun without(session: StoredSession): SavedAccounts {
        val left = sessions.filterNot { it.isSameAccount(session) }
        return SavedAccounts(left, currentSession?.let { kept -> left.indexOfFirst { it.isSameAccount(kept) }.takeIf { it >= 0 } })
    }
}

/** An account as the screens show it, without its token. */
data class Account(
    val server: String,
    val userId: String?,
    val name: String,
    val avatarUrl: String?,
    /** The account in use. */
    val current: Boolean,
) {
    /** Names the account on this device, whichever its server. */
    val key: String get() = "$server $userId"
}
