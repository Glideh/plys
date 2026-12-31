import {ClientError} from './errors';
import {filterCount, filtersJson, type CatalogFilters, type FilterCategory} from './filters';
import {CAPS, playable} from '../playback/defaultVersion';
import type {
  CatalogKind,
  CatalogSort,
  FilterOptions,
  Home,
  ItemCard,
  ItemDetail,
  ItemPage,
  ItemRef,
  PlaybackSelection,
  PlaybackSession,
  PlayTarget,
  SearchResult,
  ServerRef,
  Title,
  TitleCopy,
  TitleSources,
  TrackPreferences,
  TrackRules,
  Watchlist,
} from './models';
import type {PlysApi} from './PlysApi';

export const PAGE_SIZE = 40;
/** The server refuses shorter searches. */
export const MIN_SEARCH_LENGTH = 3;

/** The titles of the user's server and of its paired servers. */
export class Catalog {
  private localServer: Promise<{id: string; name?: string}> | null = null;

  constructor(private readonly api: PlysApi) {}

  home(): Promise<Home> {
    return this.get('me/home');
  }

  watchlist(): Promise<Watchlist> {
    return this.get('me/watchlist');
  }

  async page(
    kind: CatalogKind,
    sort: CatalogSort,
    offset: number,
    limit = PAGE_SIZE,
    query = '',
    filters: CatalogFilters = {},
  ): Promise<ItemPage> {
    const localize = await this.localizeCards();
    const criteria = filterCount(filters) ? `&filters=${encodeURIComponent(filtersJson(filters))}` : '';
    const page = await this.get<ItemPage>(
      `kinds/${kind}/items?query=${encodeURIComponent(query)}&sort=${sort}&offset=${offset}&limit=${limit}${criteria}`,
    );
    return {...page, items: localize(page.items)};
  }

  /** The values of a criterion found in a catalog whose label contains `query`, named in the language `locale`. */
  async filterOptions(kind: CatalogKind, key: FilterCategory, query: string, locale: string): Promise<FilterOptions> {
    const category = key === 'excludeGenres' ? 'genres' : key;
    const ask = (language: string) =>
      this.get<{options: Partial<Record<string, FilterOptions['options']>>} & Omit<FilterOptions, 'options'>>(
        `kinds/${kind}/filters?category=${category}&query=${encodeURIComponent(query)}&locale=${language}`,
      );
    let answer;
    try {
      answer = await ask(locale);
    } catch (error) {
      // Servers released before the Portuguese translation refuse this locale.
      if (!(locale === 'pt-BR' && error instanceof ClientError && error.status === 400)) {
        throw error;
      }
      answer = await ask('en');
    }
    return {...answer, options: answer.options[category] ?? []};
  }

  /** The titles of every kind that contain `query`, at most `limit` per kind. */
  async search(query: string, limit = 20): Promise<SearchResult> {
    const localize = await this.localizeCards();
    const result = await this.get<SearchResult>(`search?query=${encodeURIComponent(query)}&limit=${limit}`);
    return {...result, groups: result.groups.map((group) => ({...group, items: localize(group.items)}))};
  }

  item({id, source}: ItemRef): Promise<ItemDetail> {
    return this.api.requestFrom(source, `items/${encodeURIComponent(id)}`) as Promise<unknown> as Promise<ItemDetail>;
  }

  /**
   * A title with its other copies. Unless the user picked this copy, one that cannot be played gives way to the first
   * one that can, on any server.
   */
  async title(ref: ItemRef, picked = false): Promise<Title> {
    const item = await this.item(ref);
    if (!isTitle(item)) {
      return {ref, item, sources: [], serverName: await this.serverName(ref), target: await this.target(ref, item)};
    }
    const local = await this.localize();
    let known: TitleSources = {sources: item.sources ?? [], inWatchlist: !!item.inWatchlist};
    // A paired server only knows its own copies: the user's own server knows them all.
    if (ref.source?.serverUrl || !item.sources) {
      const all = await optional(this.get<TitleSources>(`kinds/${item.kind}/titles/${item.tmdbId}/sources`));
      known = all ?? known;
    }
    const sources = known.sources.filter((copy) => copy.itemId).map(local);
    // The watchlist holds the title, not one copy of it.
    const inWatchlist = !!item.inWatchlist || known.inWatchlist;
    if (!picked && !item.children?.length && !playable(item)) {
      for (const source of sources.filter((copy) => copy.itemId !== item.id)) {
        const other = {id: source.itemId!, source};
        const copy = await optional(this.item(other));
        if (copy && playable(copy)) {
          return {ref: other, item: {...copy, inWatchlist}, sources, serverName: source.serverName ?? '', target: null};
        }
      }
    }
    const [serverName, target] = await Promise.all([this.serverName(ref, sources), this.target(ref, item)]);
    return {ref, item: {...item, inWatchlist}, sources, serverName, target};
  }

  /** The copies of a movie on the servers that answer, to offer their versions. */
  async copies(sources: ServerRef[]): Promise<TitleCopy[]> {
    const copies = await Promise.all(
      sources.map(async (source) => {
        const ref = {id: source.itemId!, source};
        const item = await optional(this.item(ref));
        return item && {ref, item, serverName: source.serverName ?? ''};
      }),
    );
    return copies.filter((copy) => copy !== null);
  }

  private async target({source}: ItemRef, item: ItemDetail): Promise<PlayTarget | null> {
    const next = item.children?.length ? item.playTarget : null;
    if (!next) {
      return null;
    }
    const ref = {id: next.id, source};
    const episode = await optional(this.item(ref));
    return episode && playable(episode) ? {ref, item: episode, position: next.positionSeconds} : null;
  }

  /** Items opened from another page of the user's own server come without its name. */
  private async serverName({id, source}: ItemRef, sources: ServerRef[] = []): Promise<string> {
    const known = source?.serverName || sources.find((copy) => copy.itemId === id)?.serverName;
    if (known || source?.serverUrl) {
      return known ?? '';
    }
    return (await optional(this.local()))?.name ?? '';
  }

  async setWatched({id, source}: ItemRef, watched: boolean): Promise<void> {
    await this.api.requestFrom(source, `items/${encodeURIComponent(id)}/watched`, watched ? 'POST' : 'DELETE');
  }

  async setWatchlisted({id, source}: ItemRef, item: ItemDetail, listed: boolean): Promise<void> {
    if (!listed && isTitle(item)) {
      // The listed copy may be another one, on another server: this removes them all.
      await this.api.request(`kinds/${item.kind}/titles/${item.tmdbId}/watchlist`, 'DELETE');
    } else {
      await this.api.requestFrom(source, `items/${encodeURIComponent(id)}/watchlist`, listed ? 'POST' : 'DELETE');
    }
  }

  async startPlayback(
    {source}: ItemRef,
    {versionId, audioIndex, subtitleIndex, externalSubtitleId}: PlaybackSelection,
    start: number,
  ): Promise<PlaybackSession> {
    const open = (caps: object) =>
      this.api.requestFrom(source, 'playback/sessions', 'POST', {
        versionId,
        start,
        audioIndex,
        subtitleIndex,
        // Older servers refuse the fields they do not know.
        ...(externalSubtitleId && {externalSubtitleId}),
        caps,
      });
    let session;
    try {
      session = await open({...CAPS, maxAudioChannels: 2});
    } catch (error) {
      // Servers up to 1.0.0 refuse the fields they do not know.
      if (!(error instanceof ClientError && error.status === 400)) {
        throw error;
      }
      session = await open(CAPS);
    }
    if (typeof session.id !== 'string' || typeof session.playlistUrl !== 'string') {
      throw new ClientError('response');
    }
    return session as unknown as PlaybackSession;
  }

  async stopPlayback({source}: ItemRef, sessionId: string): Promise<void> {
    await this.api.requestFrom(source, `playback/sessions/${encodeURIComponent(sessionId)}`, 'DELETE');
  }

  async saveProgress(
    {id, source}: ItemRef,
    positionSeconds: number,
    durationSeconds: number,
    selection: PlaybackSelection,
  ): Promise<void> {
    await this.api.requestFrom(source, `items/${encodeURIComponent(id)}/progress`, 'PUT', {
      positionSeconds,
      durationSeconds,
      selection,
    });
  }

  get trackPreferences(): TrackPreferences {
    return this.api.user?.trackPreferences ?? {audio: {}, subtitles: {}};
  }

  learnTracks(rules: TrackRules): Promise<void> {
    return this.api.learnTracks(rules);
  }

  get autoplayNext(): boolean {
    return this.api.user?.autoplayNext ?? false;
  }

  setAutoplayNext(enabled: boolean): Promise<void> {
    return this.api.setAutoplayNext(enabled);
  }

  /** The address of an image or of a stream of the API. They need no token. */
  mediaUrl(path: string, source?: ServerRef): string {
    return /^https?:\/\//i.test(path) ? path : (source?.serverUrl ?? this.api.server).replace(/\/+$/, '') + path;
  }

  /** The own server is reached at the address the user signed in with, not at the public one it advertises. */
  private async localize(): Promise<(source: ServerRef) => ServerRef> {
    const {id: localId} = await this.local();
    return (source) => (source.serverId === localId ? {...source, serverUrl: null} : source);
  }

  private async localizeCards(): Promise<(cards: ItemCard[]) => ItemCard[]> {
    const local = await this.localize();
    return (cards) => cards.map((card) => ({...card, sources: card.sources?.map(local)}));
  }

  private local(): Promise<{id: string; name?: string}> {
    this.localServer ??= this.get<{id: string; name?: string}>('server').catch((error) => {
      this.localServer = null;
      throw error;
    });
    return this.localServer;
  }

  private get<T>(path: string): Promise<T> {
    return this.api.request(path) as Promise<unknown> as Promise<T>;
  }
}

/** Movies and series are matched with TMDB: several servers can hold the same one. */
const isTitle = (item: ItemDetail) => ['movie', 'series'].includes(item.kind) && !!item.tmdbId;

/** An answer the page can do without. The end of the session still goes through. */
const optional = <T>(answer: Promise<T>): Promise<T | null> =>
  answer.catch((error) => {
    if (error instanceof ClientError && error.failure === 'session') {
      throw error;
    }
    return null;
  });

/** The copy of a title to open: the one of the user's own server when it has one. */
export function cardRef(card: ItemCard): ItemRef {
  const source = card.sources?.find((copy) => !copy.serverUrl) ?? card.sources?.[0];
  return source ? {id: source.itemId || card.id, source} : {id: card.id};
}
