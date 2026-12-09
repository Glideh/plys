import { languageKey } from './format'
import type { PlaybackSelection, Version } from '@/api/catalog'

/**
 * Track rules learnt from the user's choices and kept on their server, so that every device opens titles the same way:
 * the audio wanted for each original language ("original" or a language), and the subtitles wanted for each language
 * of the audio played ("off" or a language). Languages are keys from {@link languageKey}.
 */
export interface TrackPreferences {
  audio: Record<string, string>
  subtitles: Record<string, string>
}

/** Rules to set; null removes one, and the rules left out are kept. */
export interface TrackRulesPatch {
  audio?: Record<string, string | null>
  subtitles?: Record<string, string | null>
}

export const ORIGINAL = 'original'
export const OFF = 'off'

interface LanguageTrack {
  index: number
  language?: string
  forced?: boolean
}

interface LanguageSubtitle {
  id: string
  language: string
}

/** The tracks a title opens with; null indices leave the choice to the server. */
export interface TrackSelection {
  audioIndex: number | null
  subtitleIndex: number | null
  externalSubtitleId: string | null
}

/**
 * The key of a TMDB original language: TMDB writes Cantonese "cn" where files tag Chinese tracks, and "xx" for titles
 * without speech.
 */
export function originalLanguageKey(code: string | null | undefined): string | null {
  const key = languageKey(code)
  if (key === 'cn') return 'zh'
  return key === 'xx' ? null : key
}

/**
 * The first track in the wanted language, or null. A subtitle that is not forced comes first: forced ones only cover
 * the lines spoken in another language.
 */
export function preferredTrack<T extends LanguageTrack>(tracks: readonly T[], language: string | null): T | null {
  if (!language) return null
  const matching = tracks.filter((t) => languageKey(t.language) === language)
  return matching.find((t) => !t.forced) ?? matching[0] ?? null
}

/**
 * The audio track to open: the one the rule of the original language asks for, without a rule the interface
 * language, then the original version; null leaves the server's default.
 */
export function preferredAudio<T extends LanguageTrack>(
  tracks: readonly T[],
  original: string | null,
  prefs: TrackPreferences,
  interfaceLanguage: string | null,
): T | null {
  const rule = original ? prefs.audio[original] : undefined
  const wanted = rule === ORIGINAL ? original : (rule ?? interfaceLanguage)
  return preferredTrack(tracks, wanted) ?? preferredTrack(tracks, original)
}

/**
 * The language of the subtitles to show with audio in [audioLanguage]: the rule of that language, otherwise the
 * interface language when the audio is in another one. Null for none.
 */
export function wantedSubtitleLanguage(audioLanguage: string | null, prefs: TrackPreferences, interfaceLanguage: string | null): string | null {
  if (!audioLanguage) return null
  const rule = prefs.subtitles[audioLanguage]
  if (rule) return rule === OFF ? null : rule
  return audioLanguage === interfaceLanguage ? null : interfaceLanguage
}

/** The subtitles to show with audio in [audioLanguage]: a track of the file first, then one downloaded online. */
export function preferredSubtitles(
  tracks: readonly LanguageTrack[],
  external: readonly LanguageSubtitle[],
  audioLanguage: string | null,
  prefs: TrackPreferences,
  interfaceLanguage: string | null,
): Pick<TrackSelection, 'subtitleIndex' | 'externalSubtitleId'> {
  const wanted = wantedSubtitleLanguage(audioLanguage, prefs, interfaceLanguage)
  const track = preferredTrack(tracks, wanted)
  if (track) return { subtitleIndex: track.index, externalSubtitleId: null }
  const downloaded = wanted ? external.find((s) => languageKey(s.language) === wanted) : undefined
  return { subtitleIndex: null, externalSubtitleId: downloaded?.id ?? null }
}

/** The audio track the server plays when none is asked for: the default one, otherwise the first. */
export function defaultAudio<T extends { default?: boolean }>(tracks: readonly T[]): T | null {
  return tracks.find((t) => t.default) ?? tracks[0] ?? null
}

/** A resumable version keeps its exact tracks, with the rules as fallback for tracks no longer available. */
export function selectionForVersion(
  version: Version,
  original: string | null,
  prefs: TrackPreferences,
  interfaceLanguage: string | null,
  saved?: PlaybackSelection | null,
): TrackSelection {
  const resume = saved?.versionId === version.id ? saved : null
  const audio = version.audio.find((a) => a.index === resume?.audioIndex)
    ?? preferredAudio(version.audio, original, prefs, interfaceLanguage) ?? defaultAudio(version.audio)
  const fallback = preferredSubtitles(version.subtitles, version.externalSubtitles ?? [], languageKey(audio?.language), prefs, interfaceLanguage)
  const subtitlesAvailable = resume && (
    (resume.subtitleIndex === null && resume.externalSubtitleId === null)
    || version.subtitles.some((s) => s.index === resume.subtitleIndex)
    || version.externalSubtitles?.some((s) => s.id === resume.externalSubtitleId)
  )
  return {
    audioIndex: audio?.index ?? null,
    ...(subtitlesAvailable ? { subtitleIndex: resume.subtitleIndex, externalSubtitleId: resume.externalSubtitleId } : fallback),
  }
}

/** The rule learnt when the user picks audio in [trackLanguage]; null when either language is unknown. */
export function audioRule(trackLanguage: string | undefined, original: string | null): TrackRulesPatch | null {
  const language = languageKey(trackLanguage)
  if (!language || !original) return null
  return { audio: { [original]: language === original ? ORIGINAL : language } }
}

/**
 * The rule learnt when the user picks subtitles in [subtitleLanguage], null for off, while hearing [audioLanguage];
 * null when a language is unknown.
 */
export function subtitleRule(audioLanguage: string | null, subtitleLanguage: string | undefined | null): TrackRulesPatch | null {
  if (!audioLanguage) return null
  if (subtitleLanguage === null) return { subtitles: { [audioLanguage]: OFF } }
  const language = languageKey(subtitleLanguage)
  return language ? { subtitles: { [audioLanguage]: language } } : null
}

/** The rules once [patch] is applied. */
export function mergeTrackRules(prefs: TrackPreferences, patch: TrackRulesPatch): TrackPreferences {
  const merge = (rules: Record<string, string>, changes: Record<string, string | null> = {}) => {
    const out = { ...rules }
    for (const [key, value] of Object.entries(changes)) {
      if (value === null) delete out[key]
      else out[key] = value
    }
    return out
  }
  return { audio: merge(prefs.audio, patch.audio), subtitles: merge(prefs.subtitles, patch.subtitles) }
}

export function emptyTrackPreferences(): TrackPreferences {
  return { audio: {}, subtitles: {} }
}
