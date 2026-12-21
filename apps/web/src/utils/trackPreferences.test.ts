import { describe, expect, it } from 'vitest'
import { languageKey } from './format'
import {
  audioRule,
  mergeTrackRules,
  originalLanguageKey,
  preferredAudio,
  preferredSubtitles,
  preferredTrack,
  subtitleRule,
  selectionForVersion,
  type TrackPreferences,
} from './trackPreferences'
import type { PlaybackSelection, Version } from '@/api/catalog'

const track = (index: number, language?: string, forced = false) => ({ index, language, forced })
const none: TrackPreferences = { audio: {}, subtitles: {} }

describe('languageKey', () => {
  it('gives the same key to every spelling of a language', () => {
    expect(languageKey('fre')).toBe('fr')
    expect(languageKey('fra')).toBe('fr')
    expect(languageKey('fr-CA')).toBe('fr')
    expect(languageKey('pt-BR')).toBe('pt')
    expect(languageKey('POR')).toBe('pt')
    expect(languageKey('xyz')).toBe('xyz')
  })
  it('has no key for a blank or undetermined language', () => {
    expect(languageKey('und')).toBeNull()
    expect(languageKey('')).toBeNull()
    expect(languageKey(undefined)).toBeNull()
  })
})

describe('originalLanguageKey', () => {
  it('matches TMDB codes with the tags of files', () => {
    expect(originalLanguageKey('en')).toBe('en')
    expect(originalLanguageKey('cn')).toBe('zh')
    expect(originalLanguageKey('xx')).toBeNull()
    expect(originalLanguageKey(undefined)).toBeNull()
  })
})

describe('preferredTrack', () => {
  const tracks = [track(1, 'eng'), track(2, 'fre', true), track(3, 'fre'), track(4, 'fra')]
  it('picks the first track in the language, a full subtitle before a forced one', () => {
    expect(preferredTrack(tracks, 'en')?.index).toBe(1)
    expect(preferredTrack(tracks, 'fr')?.index).toBe(3)
    expect(preferredTrack([track(2, 'fre', true)], 'fr')?.index).toBe(2)
  })
  it('finds nothing without a language or a matching track', () => {
    expect(preferredTrack(tracks, null)).toBeNull()
    expect(preferredTrack(tracks, 'de')).toBeNull()
  })
})

describe('preferredAudio', () => {
  const english = [track(1, 'eng'), track(2, 'fre')]
  const japanese = [track(1, 'jpn'), track(2, 'fre')]
  it('follows the rule of the original language', () => {
    const vo = { ...none, audio: { en: 'original', ja: 'fr' } }
    expect(preferredAudio(english, 'en', vo, 'fr')?.index).toBe(1)
    expect(preferredAudio(japanese, 'ja', vo, 'fr')?.index).toBe(2)
  })
  it('falls back on the interface language, then the original version', () => {
    expect(preferredAudio(japanese, 'ja', none, 'fr')?.index).toBe(2)
    expect(preferredAudio(japanese, 'ja', none, 'de')?.index).toBe(1)
    expect(preferredAudio([track(1, 'jpn')], 'ja', { ...none, audio: { ja: 'fr' } }, 'fr')?.index).toBe(1)
  })
  it('leaves the server choose without a known language', () => {
    expect(preferredAudio([track(1, 'und')], null, none, 'fr')).toBeNull()
  })
})

describe('preferredSubtitles', () => {
  const subs = [track(5, 'eng'), track(6, 'fre', true)]
  const downloaded = [{ id: 'os1', language: 'fr' }]
  it('follows the rule of the audio language', () => {
    const prefs = { ...none, subtitles: { en: 'en', fr: 'off' } }
    expect(preferredSubtitles(subs, downloaded, 'en', prefs, 'fr')).toEqual({ subtitleIndex: 5, externalSubtitleId: null })
    expect(preferredSubtitles(subs, downloaded, 'fr', prefs, 'fr')).toEqual({ subtitleIndex: null, externalSubtitleId: null })
  })
  it('shows the interface language only when the audio is in another one', () => {
    expect(preferredSubtitles(subs, [], 'en', none, 'fr')).toEqual({ subtitleIndex: 6, externalSubtitleId: null })
    expect(preferredSubtitles(subs, [], 'fr', none, 'fr')).toEqual({ subtitleIndex: null, externalSubtitleId: null })
    expect(preferredSubtitles(subs, [], null, none, 'fr')).toEqual({ subtitleIndex: null, externalSubtitleId: null })
  })
  it('falls back on a subtitle downloaded online', () => {
    expect(preferredSubtitles([track(5, 'eng')], downloaded, 'ja', none, 'fr')).toEqual({ subtitleIndex: null, externalSubtitleId: 'os1' })
  })
})

describe('rules learnt from choices', () => {
  it('learn the audio by original language', () => {
    expect(audioRule('eng', 'en')).toEqual({ audio: { en: 'original' } })
    expect(audioRule('fre', 'ja')).toEqual({ audio: { ja: 'fr' } })
    expect(audioRule('und', 'en')).toBeNull()
    expect(audioRule('fre', null)).toBeNull()
  })

  describe('selection on resume', () => {
    const version: Version = {
      id: 'v', label: '1080p', hdr: false, edition: null, size: 1, durationSeconds: 600,
      audio: [
        { index: 1, language: 'eng', codec: 'aac', default: true, forced: false },
        { index: 2, language: 'eng', codec: 'aac', default: false, forced: false },
      ],
      subtitles: [
        { index: 3, language: 'fr', codec: 'subrip', default: false, forced: false },
        { index: 4, language: 'fr', codec: 'subrip', default: false, forced: false },
      ],
      externalSubtitles: [{ id: 'x', language: 'fr', release: '', hearingImpaired: false, source: 'opensubtitles' }],
    }
    const saved: PlaybackSelection = { versionId: 'v', audioIndex: 2, subtitleIndex: 4, externalSubtitleId: null }

    it('restores exact indices rather than the first track in the same language', () => {
      expect(selectionForVersion(version, 'en', none, 'fr', saved)).toEqual({ audioIndex: 2, subtitleIndex: 4, externalSubtitleId: null })
    })

    it('keeps subtitles off or restores a downloaded subtitle despite changed preferences', () => {
      expect(selectionForVersion(version, 'en', none, 'fr', { ...saved, subtitleIndex: null }))
        .toEqual({ audioIndex: 2, subtitleIndex: null, externalSubtitleId: null })
      expect(selectionForVersion(version, 'en', none, 'fr', { ...saved, subtitleIndex: null, externalSubtitleId: 'x' }))
        .toEqual({ audioIndex: 2, subtitleIndex: null, externalSubtitleId: 'x' })
    })

    it('falls back to the rules for removed tracks or a different version', () => {
      const fallback = { audioIndex: 1, subtitleIndex: 3, externalSubtitleId: null }
      expect(selectionForVersion(version, 'en', none, 'fr', { ...saved, audioIndex: 99, subtitleIndex: 99 })).toEqual(fallback)
      expect(selectionForVersion(version, 'en', none, 'fr', { ...saved, versionId: 'other' })).toEqual(fallback)
      expect(selectionForVersion(version, 'en', none, 'fr', { ...saved, subtitleIndex: null, externalSubtitleId: 'removed' }))
        .toEqual({ ...fallback, audioIndex: 2 })
    })
  })
  it('learn the subtitles by audio language', () => {
    expect(subtitleRule('en', 'eng')).toEqual({ subtitles: { en: 'en' } })
    expect(subtitleRule('fr', null)).toEqual({ subtitles: { fr: 'off' } })
    expect(subtitleRule('en', 'und')).toBeNull()
    expect(subtitleRule(null, 'fre')).toBeNull()
  })
  it('merge into the known rules, null removing one', () => {
    const prefs = { audio: { en: 'original', ja: 'fr' }, subtitles: { en: 'en' } }
    expect(mergeTrackRules(prefs, { audio: { ja: null, ko: 'fr' } })).toEqual({ audio: { en: 'original', ko: 'fr' }, subtitles: { en: 'en' } })
  })
})
