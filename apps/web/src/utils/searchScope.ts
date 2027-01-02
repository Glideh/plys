import type { LocationQuery, RouteRecordNameGeneric } from 'vue-router'

/**
 * The header search covers either the catalog shown (a kind or a library, filtered by its own `q`)
 * or the whole of Plys (`search`, results shown in place of the page).
 */
export type SearchScope = 'catalog' | 'all'

const catalogRoutes: RouteRecordNameGeneric[] = ['kind', 'library', 'peer-library']

export function isCatalogRoute(name: RouteRecordNameGeneric | null | undefined): boolean {
  return name != null && catalogRoutes.includes(name)
}

/** URL parameter holding the term of a scope. */
export function scopeParam(scope: SearchScope): 'q' | 'search' {
  return scope === 'catalog' ? 'q' : 'search'
}

/** Scope a page opens with: a catalog searches itself unless the URL carries a search of all of Plys. */
export function routeScope(name: RouteRecordNameGeneric | null | undefined, query: LocationQuery): SearchScope {
  return isCatalogRoute(name) && typeof query.search !== 'string' ? 'catalog' : 'all'
}

/** The term of a scope as the URL holds it. */
export function termIn(query: LocationQuery, scope: SearchScope): string {
  const value = query[scopeParam(scope)]
  return typeof value === 'string' ? value : ''
}

/** The URL query with `term` searched in `scope`; the rest (sort, filters) is kept. */
export function withTerm(query: LocationQuery, scope: SearchScope, term: string): LocationQuery {
  const next: LocationQuery = { ...query }
  delete next.q
  delete next.search
  if (term) next[scopeParam(scope)] = term
  return next
}
