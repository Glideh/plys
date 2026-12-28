import type {CatalogFilters, FilterChoice, FilterKey, FilterOption} from '../data/filters';
import type {CatalogKind} from '../data/models';
import {fill, t} from '../i18n';

export function filterLabel(key: FilterKey, kind: CatalogKind): string {
  switch (key) {
    case 'creators':
      return kind === 'movies' ? t.movieCreators : t.seriesCreators;
    case 'countries':
      return kind === 'movies' ? t.movieCountries : t.seriesCountries;
    case 'audio':
      return t.sound;
    default:
      return t[key];
  }
}

/** The filters in use, on one line. */
export const filtersSummary = (filters: CatalogFilters, kind: CatalogKind): string | null =>
  Object.entries(filters)
    .map(([key, option]) => fill(t.filterValue, {name: filterLabel(key as FilterKey, kind), value: option.label}))
    .join(' · ') || null;

/** The values that the API accepts. */
export const CHOICES: Record<FilterChoice, FilterOption[]> = {
  resolution: [
    {id: '2160p', label: '4K (2160p)'},
    {id: '1080p', label: 'Full HD (1080p)'},
    {id: '720p', label: 'HD (720p)'},
    {id: 'SD', label: 'SD'},
  ],
  audio: [
    {id: 'atmos', label: 'Dolby Atmos'},
    {id: 'truehd', label: 'Dolby TrueHD'},
    {id: 'eac3', label: 'Dolby Digital Plus'},
    {id: 'ac3', label: 'Dolby Digital'},
    {id: 'dtsHdMa', label: 'DTS-HD Master Audio'},
    {id: 'dts', label: t.dtsAll},
    {id: 'flac', label: 'FLAC'},
    {id: 'pcm', label: t.pcm},
    {id: 'aac', label: 'AAC'},
    {id: 'opus', label: 'Opus'},
    {id: 'mp3', label: 'MP3'},
  ],
};
