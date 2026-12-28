import {filtersJson, validFilters, withFilter, type CatalogFilters} from '../../src/data/filters';

const value = (id: string) => ({id, label: id});

it('writes the criteria as the API expects them', () => {
  const filters: CatalogFilters = {
    genres: value('28'),
    countries: value('FR'),
    yearMin: value('1990'),
    resolution: value('2160p'),
  };
  expect(JSON.parse(filtersJson(filters))).toEqual({
    genres: [28],
    countries: ['FR'],
    yearMin: 1990,
    resolution: '2160p',
  });
  expect(withFilter(filters, 'genres', null)).not.toHaveProperty('genres');
});

it('refuses the bounds that the server refuses', () => {
  expect(validFilters({})).toBe(true);
  expect(validFilters({yearMin: value('1990'), yearMax: value('1990')})).toBe(true);
  expect(validFilters({yearMin: value('2000'), yearMax: value('1990')})).toBe(false);
  expect(validFilters({yearMax: value('99')})).toBe(false);
  expect(validFilters({runtimeMin: value('90'), runtimeMax: value('60')})).toBe(false);
});
