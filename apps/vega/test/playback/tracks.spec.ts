import type {ItemDetail, TrackPreferences, Version} from '../../src/data/models';
import {t} from '../../src/i18n';
import {languageKey, languageName} from '../../src/playback/languages';
import {audioRule, initialSelection, pickAudio, subtitleRule, trackLabels} from '../../src/playback/tracks';

const version: Version = {
  id: 'v',
  audio: [
    {index: 1, language: 'jpn', codec: 'flac', channels: 2, default: true},
    {index: 2, language: 'fre', codec: 'ac3', channels: 6},
    {index: 3, language: 'eng', codec: 'aac'},
  ],
  subtitles: [
    {index: 4, language: 'fre', codec: 'subrip', forced: true},
    {index: 5, language: 'fra', codec: 'subrip'},
  ],
  externalSubtitles: [{id: 'x', language: 'pt-BR'}],
};
const item: ItemDetail = {id: 'i', kind: 'movie', title: 'I', originalLanguage: 'ja', versions: [version]};
const none: TrackPreferences = {audio: {}, subtitles: {}};
const tracks = (rules: TrackPreferences, ui: string, of = item) => {
  const {audioIndex, subtitleIndex, externalSubtitleId} = initialSelection(of, version, rules, ui);
  return [audioIndex, subtitleIndex, externalSubtitleId];
};

it('opens a title in the language of the app, then in its original version with subtitles', () => {
  expect(tracks(none, 'fr')).toEqual([2, null, null]);
  expect(tracks(none, 'pt')).toEqual([1, null, 'x']);
  expect(tracks(none, 'de')).toEqual([1, null, null]);
});

it('follows the rules of the user', () => {
  // The complete subtitles, not the forced ones that come first.
  expect(tracks({audio: {ja: 'original'}, subtitles: {}}, 'fr')).toEqual([1, 5, null]);
  expect(tracks({audio: {ja: 'original'}, subtitles: {ja: 'off'}}, 'fr')).toEqual([1, null, null]);
  expect(tracks({audio: {ja: 'en'}, subtitles: {en: 'fr'}}, 'pt')).toEqual([3, 5, null]);
});

it('keeps the saved tracks only while the title is being watched', () => {
  const resumeSelection = {versionId: 'v', audioIndex: 3, subtitleIndex: 4, externalSubtitleId: null};
  const started = {...item, positionSeconds: 10, resumeSelection};
  expect(tracks(none, 'fr', started)).toEqual([3, 4, null]);
  expect(tracks(none, 'fr', {...started, watched: true})).toEqual([2, null, null]);
  expect(tracks(none, 'fr', {...started, resumeSelection: {...resumeSelection, subtitleIndex: 9}})).toEqual([
    3,
    5,
    null,
  ]);
});

it('learns from the choices', () => {
  expect(audioRule(item, version, 1)).toEqual({audio: {ja: 'original'}});
  expect(audioRule(item, version, 2)).toEqual({audio: {ja: 'fr'}});
  expect(audioRule({...item, originalLanguage: 'xx'}, version, 2)).toBeNull();
  const selection = pickAudio(initialSelection(item, version, none, 'fr'), 1, version, none, 'fr');
  expect(selection).toMatchObject({audioIndex: 1, subtitleIndex: 5});
  expect(subtitleRule(version, selection)).toEqual({subtitles: {ja: 'fr'}});
  expect(subtitleRule(version, {...selection, subtitleIndex: null})).toEqual({subtitles: {ja: 'off'}});
});

it('names the tracks', () => {
  expect(languageKey('fr-CA')).toBe('fr');
  expect(languageKey('und')).toBeNull();
  expect(languageName('ger', 'fr')).toBe('Allemand');
  expect(languageName('pt-BR', 'en')).toBe('Portuguese (BR)');
  expect(languageName('tlh', 'en')).toBe('TLH');
  expect(trackLabels(version.audio!, 'fr', 'ja')).toEqual([
    `Japonais (${t.originalVersion}) · FLAC · 2.0`,
    'Français · AC3 · 5.1',
    'Anglais · AAC',
  ]);
  const same = {language: 'eng', codec: 'subrip'};
  expect(
    trackLabels(
      [
        {index: 1, ...same, title: 'SDH'},
        {index: 2, ...same},
        {index: 3, ...same},
      ],
      'en',
    ),
  ).toEqual(['English · SRT · SDH', 'English · SRT · 2', 'English · SRT · 3']);
});
