import type {CatalogKind} from './models';

/** Criteria whose values come from the catalog. */
const CATEGORIES = ['genres', 'excludeGenres', 'actors', 'creators', 'languages', 'countries'] as const;
export type FilterCategory = (typeof CATEGORIES)[number];
/** Criteria with a fixed list of values. */
export type FilterChoice = 'resolution' | 'audio';
export type FilterNumber = 'yearMin' | 'yearMax' | 'votesMin' | 'runtimeMin' | 'runtimeMax';
export type FilterKey = FilterCategory | FilterChoice | FilterNumber;

/** The criteria picked from a list, in the order of the filters page. */
export const PICKED: readonly (FilterCategory | FilterChoice)[] = [...CATEGORIES, 'resolution', 'audio'];

export interface FilterOption {
  id: string;
  label: string;
}

/** One value per criterion, kept with its label since the API only takes the id. */
export type CatalogFilters = Partial<Record<FilterKey, FilterOption>>;

export const isCategory = (key: FilterKey): key is FilterCategory => (CATEGORIES as readonly string[]).includes(key);

/** Too many values to list: they wait for a search. */
export const isSearchOnly = (key: FilterKey) => ['actors', 'creators', 'countries'].includes(key);

export const filterCount = (filters: CatalogFilters) => Object.values(filters).filter(Boolean).length;

export function withFilter(filters: CatalogFilters, key: FilterKey, option: FilterOption | null): CatalogFilters {
  const next = {...filters};
  delete next[key];
  return option ? {...next, [key]: option} : next;
}

/** The bounds that the server accepts. */
const RANGES: Record<FilterNumber, [number, number]> = {
  yearMin: [1800, 9999],
  yearMax: [1800, 9999],
  votesMin: [0, 2147483647],
  runtimeMin: [0, 10000],
  runtimeMax: [0, 10000],
};

export function validFilters(filters: CatalogFilters): boolean {
  const value = (key: FilterNumber) => (filters[key] ? Number(filters[key].id) : null);
  const inRange = (Object.keys(RANGES) as FilterNumber[]).every((key) => {
    const number = value(key);
    return number === null || (Number.isInteger(number) && number >= RANGES[key][0] && number <= RANGES[key][1]);
  });
  const ordered = (min: FilterNumber, max: FilterNumber) => (value(min) ?? -Infinity) <= (value(max) ?? Infinity);
  return inRange && ordered('yearMin', 'yearMax') && ordered('runtimeMin', 'runtimeMax');
}

/** `CatalogFilters` of docs/openapi.yaml. */
export function filtersJson(filters: CatalogFilters): string {
  const json: Record<string, unknown> = {};
  for (const [name, option] of Object.entries(filters)) {
    const key = name as FilterKey;
    if (key === 'languages' || key === 'countries') {
      json[key] = [option.id];
    } else if (isCategory(key)) {
      json[key] = [Number(option.id)];
    } else {
      json[key] = key === 'resolution' || key === 'audio' ? option.id : Number(option.id);
    }
  }
  return JSON.stringify(json);
}

/** Only movies can be filtered by runtime, and other videos not at all. */
export const hasFilters = (kind: CatalogKind) => kind !== 'other';
export const hasRuntime = (kind: CatalogKind) => kind === 'movies';
