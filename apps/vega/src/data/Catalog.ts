import type {CatalogKind, CatalogSort, Home, ItemCard, ItemDetail, ItemPage, ItemRef, ServerRef} from './models';
import type {PlysApi} from './PlysApi';

export const PAGE_SIZE = 40;

/** The titles of the user's server and of its paired servers. */
export class Catalog {
  private localServerId: Promise<string> | null = null;

  constructor(private readonly api: PlysApi) {}

  home(): Promise<Home> {
    return this.get('me/home');
  }

  async page(kind: CatalogKind, sort: CatalogSort, offset: number, limit = PAGE_SIZE): Promise<ItemPage> {
    const localId = await this.localId();
    const page = await this.get<ItemPage>(`kinds/${kind}/items?query=&sort=${sort}&offset=${offset}&limit=${limit}`);
    // The own server is reached at the address the user signed in with, not at the public one it advertises.
    const local = (source: ServerRef) => (source.serverId === localId ? {...source, serverUrl: null} : source);
    return {...page, items: page.items.map((card) => ({...card, sources: card.sources?.map(local)}))};
  }

  item({id, source}: ItemRef): Promise<ItemDetail> {
    return this.api.requestFrom(source, `items/${encodeURIComponent(id)}`) as Promise<unknown> as Promise<ItemDetail>;
  }

  async setWatched({id, source}: ItemRef, watched: boolean): Promise<void> {
    await this.api.requestFrom(source, `items/${encodeURIComponent(id)}/watched`, watched ? 'POST' : 'DELETE');
  }

  async setWatchlisted({id, source}: ItemRef, item: ItemDetail, listed: boolean): Promise<void> {
    const kind = {movie: 'movies', series: 'series'}[item.kind];
    if (!listed && kind && item.tmdbId) {
      // The listed copy may be another one, on another server: this removes them all.
      await this.api.request(`kinds/${kind}/titles/${item.tmdbId}/watchlist`, 'DELETE');
    } else {
      await this.api.requestFrom(source, `items/${encodeURIComponent(id)}/watchlist`, listed ? 'POST' : 'DELETE');
    }
  }

  /** The address of an image of the API. Images need no token. */
  imageUrl(path: string, source?: ServerRef): string {
    return /^https?:\/\//i.test(path) ? path : (source?.serverUrl ?? this.api.server).replace(/\/+$/, '') + path;
  }

  private localId(): Promise<string> {
    this.localServerId ??= this.get<{id: string}>('server').then(
      (server) => server.id,
      (error) => {
        this.localServerId = null;
        throw error;
      },
    );
    return this.localServerId;
  }

  private get<T>(path: string): Promise<T> {
    return this.api.request(path) as Promise<unknown> as Promise<T>;
  }
}

/** The copy of a title to open: the one of the user's own server when it has one. */
export function cardRef(card: ItemCard): ItemRef {
  const source = card.sources?.find((copy) => !copy.serverUrl) ?? card.sources?.[0];
  return source ? {id: source.itemId || card.id, source} : {id: card.id};
}
