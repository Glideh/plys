import type { ItemDetail } from '@/api/catalog'
import { absoluteUrl, type ServerRef } from '@/api/federation'

/** An item read from a paired server, whose image URLs are relative to that server; unchanged for this server's items. */
export function withServerImages(server: ServerRef | null, item: ItemDetail): ItemDetail {
  if (!server?.baseUrl) return item
  const url = (value: string | null) => absoluteUrl(server, value)
  return {
    ...item,
    posterUrl: url(item.posterUrl),
    backdropUrl: url(item.backdropUrl),
    logoUrl: url(item.logoUrl),
    thumbUrl: url(item.thumbUrl),
    directorCredits: item.directorCredits.map((p) => ({ ...p, photoUrl: url(p.photoUrl) })),
    cast: item.cast.map((p) => ({ ...p, photoUrl: url(p.photoUrl) })),
    children: item.children.map((c) => ({ ...c, posterUrl: url(c.posterUrl), thumbUrl: url(c.thumbUrl) })),
    collection: item.collection.map((c) => ({ ...c, posterUrl: url(c.posterUrl) })),
  }
}
