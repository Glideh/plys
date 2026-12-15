package fr.plys.mobile.ui

import android.content.Context
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/*
 * Bandwidth handling of the player, the same as the web player's (web/src/utils/bandwidth.ts). The user picks a
 * limit, or lets the player adapt (auto): the throughput of the downloaded segments gives the available bandwidth,
 * and when playback stalls on a stream heavier than it, the stream restarts within the detected bandwidth.
 */

/** Limits offered, in bits per second; 0 plays the original quality. */
val BANDWIDTH_LIMITS = listOf(0L, 20_000_000L, 12_000_000L, 8_000_000L, 4_000_000L, 2_000_000L, 1_000_000L)

/** null adapts to the detected bandwidth (auto); 0 plays the original quality; otherwise a limit in bits per second. */
typealias BandwidthChoice = Long?

/** Share of the detected bandwidth given to the stream, leaving room for its peaks. */
internal const val AUTO_HEADROOM = 0.75
/** A limit above this is no limit: the server copies such files anyway. */
private const val AUTO_CEILING = 60_000_000L
/** Below this, the server would only keep its minimal picture. */
private const val AUTO_FLOOR = 500_000L

/** What auto mode remembers on this device: the last detected bandwidth and the limit it settled on. */
data class AutoBandwidth(val estimate: Long = 0, val limit: Long = 0)

/** The limit fitting a detected bandwidth, 0 when it is high enough for any file. */
internal fun limitFor(estimate: Long): Long {
    val limit = (estimate * AUTO_HEADROOM / 100_000).roundToLong() * 100_000
    if (limit >= AUTO_CEILING) return 0
    return max(limit, AUTO_FLOOR)
}

/**
 * The limit an auto session starts with. Without a stall on this device, none. Once limited, the limit follows the
 * bandwidth detected since, so it rises again when the connection gets better.
 */
internal fun autoStartLimit(state: AutoBandwidth): Long {
    if (state.limit <= 0) return 0
    return if (state.estimate > 0) limitFor(max(state.estimate.toDouble(), state.limit / AUTO_HEADROOM).toLong()) else state.limit
}

/** The limit sent to the server for a choice. */
internal fun maxBitrateFor(choice: BandwidthChoice, state: AutoBandwidth): Long = choice ?: autoStartLimit(state)

/**
 * After a stall in auto mode: the new limit when the stream is heavier than the detected bandwidth, or null when
 * the stall has another cause (slow transcoding, server) and lowering the quality would not help.
 */
internal fun limitAfterStall(estimate: Long, streamBitrate: Long, currentLimit: Long): Long? {
    if (estimate <= 0 || streamBitrate <= 0 || estimate >= streamBitrate * 1.1) return null
    val limit = limitFor(estimate)
    if (limit == 0L) return null
    // A stream already at the lowest limits cannot be helped either.
    if (currentLimit > 0 && limit >= currentLimit) return null
    return limit
}

/**
 * Throughput of the downloads, in bits per second. Like the web player, it keeps a fast and a slow average and
 * trusts the lower one, so a drop is seen at once and a single fast download does not hide it.
 */
class BandwidthMeter {
    private var fast = 0.0
    private var slow = 0.0
    var samples = 0
        private set

    /** Adds a download of [bytes] received in [ms] milliseconds. */
    fun add(bytes: Long, ms: Long) {
        // Tiny or instant downloads say more about latency than about bandwidth.
        if (bytes < 16_000 || ms <= 0) return
        val bps = bytes * 8 * 1000.0 / ms
        fast = if (samples > 0) 0.5 * fast + 0.5 * bps else bps
        slow = if (samples > 0) 0.85 * slow + 0.15 * bps else bps
        samples++
    }

    /** 0 until enough downloads were measured. */
    val estimate: Long get() = if (samples >= 2) min(fast, slow).toLong() else 0
}

/** Bitrate of the stream being played, from the size and duration of its latest segments. */
class StreamBitrateMeter {
    private val segments = ArrayDeque<Pair<Long, Long>>()

    fun add(bytes: Long, durationMs: Long) {
        if (bytes <= 0 || durationMs <= 0) return
        segments.addLast(bytes to durationMs)
        if (segments.size > 8) segments.removeFirst()
    }

    fun reset() = segments.clear()

    val bitrate: Long get() {
        val ms = segments.sumOf { it.second }
        return if (ms <= 0) 0 else segments.sumOf { it.first } * 8 * 1000 / ms
    }
}

/** "8.5 Mb/s", "850 kb/s". */
fun formatBitrate(bps: Long, locale: Locale = Locale.getDefault()): String {
    val format = NumberFormat.getNumberInstance(locale)
    return if (bps >= 1_000_000) {
        val mbps = bps / 1_000_000.0
        format.maximumFractionDigits = if (mbps < 10) 1 else 0
        "${format.format(mbps)} Mb/s"
    } else {
        format.maximumFractionDigits = 0
        "${format.format(bps / 1000.0)} kb/s"
    }
}

/** Reads a stored choice; an unknown value falls back to auto. */
internal fun bandwidthChoiceOf(stored: String?): BandwidthChoice =
    stored?.toLongOrNull()?.takeIf { it in BANDWIDTH_LIMITS }

/** The bandwidth choice and what auto mode learned, kept in this device's local preferences. */
class BandwidthStore(context: Context) {
    private val preferences = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    fun choice(): BandwidthChoice = bandwidthChoiceOf(preferences.getString(CHOICE, null))

    fun saveChoice(choice: BandwidthChoice) {
        preferences.edit().putString(CHOICE, choice?.toString() ?: AUTO).apply()
    }

    fun auto(): AutoBandwidth = AutoBandwidth(
        preferences.getLong(ESTIMATE, 0).coerceAtLeast(0), preferences.getLong(LIMIT, 0).coerceAtLeast(0),
    )

    fun saveAuto(state: AutoBandwidth) {
        preferences.edit().putLong(ESTIMATE, state.estimate).putLong(LIMIT, state.limit).apply()
    }

    private companion object {
        const val CHOICE = "bandwidth"
        const val AUTO = "auto"
        const val ESTIMATE = "bandwidth_estimate"
        const val LIMIT = "bandwidth_auto_limit"
    }
}

/**
 * Times each network download from its first byte to its end, so the wait for the server to produce a segment
 * is not counted as slow bandwidth. Called on the loading threads.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ThroughputListener(private val onDownload: (bytes: Long, ms: Long) -> Unit) : androidx.media3.datasource.TransferListener {
    private class Transfer(val startedAt: Long) { var bytes = 0L }
    private val transfers = java.util.concurrent.ConcurrentHashMap<androidx.media3.datasource.DataSource, Transfer>()

    override fun onTransferInitializing(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {
        if (isNetwork) transfers[source] = Transfer(android.os.SystemClock.elapsedRealtime())
    }

    override fun onBytesTransferred(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        transfers[source]?.let { it.bytes += bytesTransferred }
    }

    override fun onTransferEnd(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {
        val transfer = transfers.remove(source) ?: return
        onDownload(transfer.bytes, android.os.SystemClock.elapsedRealtime() - transfer.startedAt)
    }
}
