package fr.plys.mobile.ui

import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.webvtt.WebvttParser

/**
 * The cues of a sideloaded WebVTT subtitle, shown by the player itself rather than by Media3: a subtitle that the
 * server is still writing is fetched again and replaced while it plays, as the web player does, which a subtitle
 * given to Media3 with the media item cannot be.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SubtitleCues(events: List<CuesWithTiming>) {
    private val events = events.filter { it.startTimeUs != androidx.media3.common.C.TIME_UNSET }.sortedBy { it.startTimeUs }

    val size: Int get() = events.size

    /** The cues on screen at [positionUs], in the stream's clock; empty between cues. */
    fun at(positionUs: Long): List<Cue> {
        var low = 0
        var high = events.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (events[mid].startTimeUs <= positionUs) { found = mid; low = mid + 1 } else high = mid - 1
        }
        // Events may overlap in a file written by hand: the latest one started that still runs wins.
        for (i in found downTo 0) {
            val event = events[i]
            if (event.durationUs == androidx.media3.common.C.TIME_UNSET || positionUs < event.endTimeUs) return event.cues
            if (found - i >= MAX_OVERLAP) break
        }
        return emptyList()
    }

    companion object {
        private const val MAX_OVERLAP = 8
        val EMPTY = SubtitleCues(emptyList())

        /** Parses a WebVTT file. */
        fun parse(vtt: String): SubtitleCues {
            val events = mutableListOf<CuesWithTiming>()
            WebvttParser().parse(vtt.toByteArray(Charsets.UTF_8), SubtitleParser.OutputOptions.allCues()) { events.add(it) }
            return SubtitleCues(events)
        }
    }
}
