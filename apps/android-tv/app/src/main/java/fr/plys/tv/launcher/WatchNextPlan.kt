package fr.plys.tv.launcher

import fr.plys.tv.data.HomeItem
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.ServerRef
import java.time.Instant

/** A card of the launcher's Watch Next row, built from the server's resume and next-up rails. */
data class WatchNextEntry(
    val key: String,
    val item: HomeItem,
    val next: Boolean,
    val engagedAtMillis: Long,
) {
    val link: DeepLink get() = DeepLink(DeepLink.Action.PLAY, item.id, item.source.serverId.takeIf { it.isNotBlank() })
}

/** A Watch Next program the app published earlier; [browsable] is false once the user removed it from the row. */
data class PublishedProgram(val id: Long, val key: String?, val browsable: Boolean)

data class WatchNextPlan(
    val insert: List<WatchNextEntry>,
    val update: List<Pair<Long, WatchNextEntry>>,
    val delete: List<Long>,
)

fun watchNextKey(serverId: String, itemId: String): String = "$serverId/$itemId"

private fun serverOf(key: String): String = key.substringBefore('/')

/** The cards to show, a title once even when it is in both rails, most recently watched first. */
fun watchNextEntries(home: HomeResponse, now: Long): List<WatchNextEntry> {
    val seen = mutableSetOf<String>()
    val rails = home.continueWatching.map { it to false } + home.nextUp.map { it to true }
    return rails.mapIndexedNotNull { index, (item, next) ->
        val key = watchNextKey(item.source.serverId, item.id)
        if (!seen.add(key)) return@mapIndexedNotNull null
        // Without a date, the server's order is kept.
        val engaged = item.updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: (now - index * 1000L)
        WatchNextEntry(key, item, next && item.positionSeconds <= 0, engaged)
    }
}

/**
 * What to change in the published programs. A program the user removed from the row stays in the provider as not
 * browsable: it is never published again while it is still suggested, and deleted once it is not, so the title can
 * come back later. The programs of the [unavailable] servers, which did not answer, are kept as they are; a server
 * that answered without suggestions loses its programs.
 */
fun watchNextPlan(entries: List<WatchNextEntry>, published: List<PublishedProgram>, unavailable: Set<String>): WatchNextPlan {
    val wanted = entries.associateBy { it.key }
    val kept = mutableSetOf<String>()
    val update = mutableListOf<Pair<Long, WatchNextEntry>>()
    val delete = mutableListOf<Long>()
    for (program in published) {
        val key = program.key
        val entry = key?.let(wanted::get)
        when {
            key == null || key in kept -> delete += program.id
            entry == null && serverOf(key) in unavailable -> kept += key
            entry == null -> delete += program.id
            !program.browsable -> kept += key
            else -> { kept += key; update += program.id to entry }
        }
    }
    val insert = entries.filter { it.key !in kept }
    return WatchNextPlan(insert, update, delete)
}

/**
 * The servers that did not answer the home. Older servers only name them: the names are matched against the servers
 * remembered from earlier homes, the only ones that can have published programs.
 */
fun unavailableServers(home: HomeResponse, known: Collection<ServerRef>): Set<String> =
    home.unavailableServerIds?.toSet()
        ?: if (home.unavailableServers == 0) emptySet()
        else known.filter { it.serverName in home.unavailableServerNames }.map { it.serverId }.toSet()
