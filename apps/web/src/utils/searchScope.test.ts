import { describe, expect, it } from 'vitest'
import { isCatalogRoute, routeScope, termIn, withTerm } from './searchScope'

describe('search scope', () => {
  it('searches the catalog shown, and all of Plys elsewhere', () => {
    expect(isCatalogRoute('kind')).toBe(true)
    expect(isCatalogRoute('library')).toBe(true)
    expect(isCatalogRoute('peer-library')).toBe(true)
    expect(routeScope('kind', {})).toBe('catalog')
    expect(routeScope('library', { q: 'alien' })).toBe('catalog')
    expect(routeScope('home', {})).toBe('all')
    expect(routeScope('item', { q: 'alien' })).toBe('all')
  })

  it('restores a search of all of Plys started from a catalog', () => {
    expect(routeScope('kind', { search: 'alien' })).toBe('all')
  })

  it('reads the term of each scope', () => {
    const query = { q: 'alien', search: 'dune' }
    expect(termIn(query, 'catalog')).toBe('alien')
    expect(termIn(query, 'all')).toBe('dune')
    expect(termIn({}, 'all')).toBe('')
  })

  it('moves the term to another scope and keeps sort and filters', () => {
    const query = { q: 'alien', sort: 'year', filters: 'genres:1' }
    expect(withTerm(query, 'all', 'alien')).toEqual({ search: 'alien', sort: 'year', filters: 'genres:1' })
    expect(withTerm({ search: 'alien', sort: 'year' }, 'catalog', 'alien')).toEqual({ q: 'alien', sort: 'year' })
    expect(withTerm(query, 'catalog', '')).toEqual({ sort: 'year', filters: 'genres:1' })
  })
})
