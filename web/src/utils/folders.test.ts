import { describe, expect, it } from 'vitest'
import { filterFolders, folderMarks } from './folders'

const entries = [{ name: 'Films' }, { name: 'Séries' }, { name: 'Documentaires' }]

describe('filterFolders', () => {
  it('keeps every entry for an empty or blank query', () => {
    expect(filterFolders(entries, '')).toEqual(entries)
    expect(filterFolders(entries, '   ')).toEqual(entries)
  })

  it('matches a substring, ignoring case and accents', () => {
    expect(filterFolders(entries, 'SERIE')).toEqual([{ name: 'Séries' }])
    expect(filterFolders(entries, 'menta')).toEqual([{ name: 'Documentaires' }])
  })

  it('returns nothing when no name matches', () => {
    expect(filterFolders(entries, 'music')).toEqual([])
  })
})

describe('folderMarks', () => {
  const sources = [
    { path: '/media/films', library: 'Movies' },
    { path: '/media/films/', library: 'Movies' },
    { path: '/media/films', library: 'Kids' },
    { path: '/media/tv/anime', library: 'Anime' },
  ]

  it('names the libraries using the exact folder, once each', () => {
    expect(folderMarks('/media/films', sources)).toEqual({ source: ['Movies', 'Kids'], within: [], contains: false })
    expect(folderMarks('/media/films/', sources).source).toEqual(['Movies', 'Kids'])
  })

  it('names the libraries using a parent folder', () => {
    expect(folderMarks('/media/films/2024', sources)).toEqual({ source: [], within: ['Movies', 'Kids'], contains: false })
  })

  it('flags a folder holding a library folder', () => {
    expect(folderMarks('/media/tv', sources)).toEqual({ source: [], within: [], contains: true })
    expect(folderMarks('/media', sources).contains).toBe(true)
  })

  it('does not confuse folders sharing a name prefix', () => {
    expect(folderMarks('/media/films-4k', sources)).toEqual({ source: [], within: [], contains: false })
    expect(folderMarks('/media/tv/anim', sources)).toEqual({ source: [], within: [], contains: false })
  })
})
