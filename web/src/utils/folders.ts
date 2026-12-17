/** Number of folders the picker renders at once; "show more" adds another page. */
export const FOLDER_PAGE_SIZE = 100

function fold(value: string): string {
  return value.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()
}

/** Keeps the entries whose name contains the query, ignoring case and accents. An empty query keeps everything. */
export function filterFolders<T extends { name: string }>(entries: T[], query: string): T[] {
  const needle = fold(query.trim())
  if (!needle) return entries
  return entries.filter((e) => fold(e.name).includes(needle))
}

/** A folder already used by a library, with the name to show beside it. */
export interface FolderSource {
  path: string
  library: string
}

/** How a browsed folder relates to the folders already used by libraries. */
export interface FolderMarks {
  /** Libraries that use this exact folder. */
  source: string[]
  /** Libraries that use a parent of this folder, so it is already scanned. */
  within: string[]
  /** True when a library uses one of its subfolders. */
  contains: boolean
}

function trimSlash(path: string): string {
  return path.length > 1 ? path.replace(/\/+$/, '') : path
}

function isUnder(path: string, parent: string): boolean {
  return path.startsWith(parent === '/' ? '/' : `${parent}/`) && path !== parent
}

function unique(values: string[]): string[] {
  return [...new Set(values)]
}

/** Compares a folder path with the library folders: the same folder, a folder inside one, or a folder holding one. */
export function folderMarks(path: string, sources: FolderSource[]): FolderMarks {
  const target = trimSlash(path)
  const source: string[] = []
  const within: string[] = []
  let contains = false
  for (const s of sources) {
    const p = trimSlash(s.path)
    if (p === target) source.push(s.library)
    else if (isUnder(target, p)) within.push(s.library)
    else if (isUnder(p, target)) contains = true
  }
  return { source: unique(source), within: unique(within), contains }
}
