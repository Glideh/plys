import type {ItemDetail, PlaybackSelection, Track, TrackPreferences, TrackRules, Version} from '../data/models';
import {fill, t} from '../i18n';
import {languageKey, languageName} from './languages';

/** Audio rule: the original version of the title. */
const ORIGINAL = 'original';
/** Subtitle rule: no subtitles. */
const OFF = 'off';

/** The key of a TMDB original language: "cn" is Cantonese, tagged as Chinese in files, and "xx" is no speech. */
export function originalLanguage(item: ItemDetail): string | null {
  const key = languageKey(item.originalLanguage);
  return key === 'cn' ? 'zh' : key === 'xx' ? null : key;
}

/** Forced subtitles only cover the lines spoken in another language: any other track comes first. */
function preferred(tracks: Track[] | undefined, language: string | null | undefined): Track | undefined {
  const matching = language ? tracks?.filter((track) => languageKey(track.language) === language) : undefined;
  return matching?.find((track) => !track.forced) ?? matching?.[0];
}

export const audioTrack = (version: Version, index: number | null): Track | undefined =>
  version.audio?.find((track) => track.index === index) ??
  // What the server plays when no track is asked for.
  version.audio?.find((track) => track.default) ??
  version.audio?.[0];

/** The subtitles the rules want with the audio of `selection`: a track of the file first, then a downloaded one. */
function withSubtitles(
  selection: PlaybackSelection,
  version: Version,
  rules: TrackPreferences,
  ui: string,
): PlaybackSelection {
  const audio = languageKey(audioTrack(version, selection.audioIndex)?.language);
  const rule = audio ? rules.subtitles[audio] ?? (audio === ui ? OFF : ui) : OFF;
  const wanted = rule === OFF ? null : rule;
  const track = preferred(version.subtitles, wanted);
  const downloaded = wanted
    ? version.externalSubtitles?.find((subtitle) => languageKey(subtitle.language) === wanted)
    : undefined;
  return {
    ...selection,
    subtitleIndex: track?.index ?? null,
    externalSubtitleId: track ? null : downloaded?.id ?? null,
  };
}

/** The version to play, or null when none can be. */
export function playable(item: ItemDetail): Version | null {
  const versions = item.versions?.filter((version) => !version.error) ?? [];
  return versions.find((version) => version.id === resumed(item)?.versionId) ?? versions[0] ?? null;
}

const resumed = (item: ItemDetail) => ((item.positionSeconds ?? 0) > 0 && !item.watched ? item.resumeSelection : null);

/**
 * The tracks a title opens with, like in the other apps: those saved with the position when it is resumed, otherwise
 * the ones that the rules learnt from the user want.
 */
export function initialSelection(
  item: ItemDetail,
  version: Version,
  rules: TrackPreferences,
  ui: string,
): PlaybackSelection {
  const last = resumed(item);
  const saved = last?.versionId === version.id ? last : null;
  const original = originalLanguage(item);
  const rule = original ? rules.audio[original] : undefined;
  const audio =
    version.audio?.find((track) => track.index === saved?.audioIndex) ??
    preferred(version.audio, rule === ORIGINAL ? original : rule ?? ui) ??
    preferred(version.audio, original) ??
    audioTrack(version, null);
  const selection = withSubtitles(
    {versionId: version.id, audioIndex: audio?.index ?? null, subtitleIndex: null, externalSubtitleId: null},
    version,
    rules,
    ui,
  );
  if (!saved) {
    return selection;
  }
  const {subtitleIndex, externalSubtitleId} = saved;
  const available =
    (subtitleIndex === null && externalSubtitleId === null) ||
    version.subtitles?.some((track) => track.index === subtitleIndex) ||
    version.externalSubtitles?.some((subtitle) => subtitle.id === externalSubtitleId);
  return available ? {...selection, subtitleIndex, externalSubtitleId} : selection;
}

export const sameSubtitles = (a: PlaybackSelection, b: PlaybackSelection) =>
  a.subtitleIndex === b.subtitleIndex && a.externalSubtitleId === b.externalSubtitleId;

/** The user picked another audio track: it brings the subtitles wanted with it. */
export const pickAudio = (
  selection: PlaybackSelection,
  audioIndex: number,
  version: Version,
  rules: TrackPreferences,
  ui: string,
) => withSubtitles({...selection, audioIndex}, version, rules, ui);

/** The rule taught by picking an audio track, or null when a language is unknown. */
export function audioRule(item: ItemDetail, version: Version, audioIndex: number): TrackRules | null {
  const original = originalLanguage(item);
  const language = languageKey(audioTrack(version, audioIndex)?.language);
  return original && language ? {audio: {[original]: language === original ? ORIGINAL : language}} : null;
}

/** The rule taught by picking subtitles, or turning them off, with the audio of `selection`. */
export function subtitleRule(version: Version, selection: PlaybackSelection): TrackRules | null {
  const audio = languageKey(audioTrack(version, selection.audioIndex)?.language);
  const {subtitleIndex, externalSubtitleId} = selection;
  const picked =
    version.subtitles?.find((track) => track.index === subtitleIndex) ??
    version.externalSubtitles?.find((subtitle) => subtitle.id === externalSubtitleId);
  const language = picked ? languageKey(picked.language) : OFF;
  return audio && language ? {subtitles: {[audio]: language}} : null;
}

const CHANNELS: Record<number, string> = {1: 'Mono', 2: '2.0', 6: '5.1', 8: '7.1'};
const CODECS: Record<string, string> = {
  hdmv_pgs_subtitle: 'PGS',
  dvd_subtitle: 'VobSub',
  subrip: 'SRT',
  mov_text: 'Text',
};

/** The names of tracks shown together. Those that would read the same also get their title or their number. */
export function trackLabels(tracks: Track[], ui: string, original: string | null = null): string[] {
  const labels = tracks.map((track) => {
    const {language, title, codec, channels, forced} = track;
    const notes = [
      original && languageKey(language) === original ? t.originalVersion : null,
      forced ? t.forced : null,
    ].filter(Boolean);
    const name = languageName(language, ui) ?? (title?.trim() || t.unknownLanguage);
    return [
      notes.length ? `${name} (${notes.join(', ')})` : name,
      codec ? CODECS[codec] ?? codec.toUpperCase() : null,
      channels ? CHANNELS[channels] ?? fill(t.channels, {count: channels}) : null,
    ]
      .filter(Boolean)
      .join(' · ');
  });
  const ambiguous = (all: string[], index: number) => all.filter((label) => label === all[index]).length > 1;
  const titled = labels.map((label, index) => {
    const title = tracks[index].title?.trim();
    return title && ambiguous(labels, index) && !label.startsWith(title) ? `${label} · ${title}` : label;
  });
  return titled.map((label, index) => (ambiguous(titled, index) ? `${label} · ${index + 1}` : label));
}
