import {createContext, useCallback, useContext, useEffect, useRef, useState} from 'react';
import type {Catalog} from '../data/Catalog';
import {useScreenVisible} from './focus';
import {toClientError, type ClientError} from '../data/errors';
import type {CatalogFilters, FilterCategory, FilterChoice, FilterOption} from '../data/filters';
import type {CatalogKind, ItemDetail, ItemRef, PlaybackSelection} from '../data/models';

export type Screen =
  | {name: 'home'}
  | {name: 'search'}
  | {name: 'watchlist'}
  | {name: 'accounts'}
  /** `query`: only the titles that contain it. */
  | {name: 'catalog'; kind: CatalogKind; query?: string}
  | {name: 'filters'; kind: CatalogKind; filters: CatalogFilters; onApply: (filters: CatalogFilters) => void}
  | {
      name: 'filterPicker';
      kind: CatalogKind;
      criterion: FilterCategory | FilterChoice;
      filters: CatalogFilters;
      /** `null`: any value. */
      onPick: (option: FilterOption | null) => void;
    }
  | {name: 'detail'; item: ItemRef}
  | {
      name: 'player';
      item: ItemRef;
      detail: ItemDetail;
      position: number;
      /** The version and the tracks picked on the page; the usual ones without it. */
      selection?: PlaybackSelection | null;
      /** The page behind is the one of an earlier episode. */
      advanced?: boolean;
      /** The page behind is the one of the series or of the season: Back returns to it whatever the episode. */
      fromSeries?: boolean;
    };

export interface Navigation {
  catalog: Catalog;
  open: (screen: Screen) => void;
  back: () => void;
  /** Opens a screen in place of the `count` last ones. */
  replace: (count: number, screen: Screen) => void;
  /** Titles marked since the lists were loaded, by item id. */
  watched: Record<string, boolean>;
  onWatched: (id: string, watched: boolean) => void;
  /** The session has ended: back to the sign-in screen. */
  onSessionLost: (error: ClientError) => void;
}

export const NavigationContext = createContext<Navigation | null>(null);

export function useNavigation(): Navigation {
  const navigation = useContext(NavigationContext);
  if (!navigation) {
    throw new Error('No navigation');
  }
  return navigation;
}

/** Turns a failure into one to show, or leaves the browser when the session is over. */
export function useFailure() {
  const {onSessionLost} = useNavigation();
  return useCallback(
    (caught: unknown): ClientError => {
      const error = toClientError(caught);
      if (error.failure === 'session') {
        onSessionLost(error);
      }
      return error;
    },
    [onSessionLost],
  );
}

/** Loads the data of a screen. `reload` keeps showing the previous data, and its answer replaces any older one. */
export function useLoad<T>(load: () => Promise<T>) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<ClientError | null>(null);
  const latest = useRef(0);
  const fail = useFailure();
  const reload = useCallback(async () => {
    const request = ++latest.current;
    setError(null);
    try {
      const value = await load();
      if (request === latest.current) {
        setData(value);
      }
    } catch (caught) {
      if (request === latest.current) {
        setError(fail(caught));
      }
    }
  }, [load, fail]);
  useEffect(() => {
    const requests = latest;
    reload();
    return () => {
      requests.current++;
    };
  }, [reload]);
  return {data, error, reload};
}

/** Reloads a screen when the user comes back to it: something may have been watched meanwhile. */
export function useReloadOnReturn(reload: () => void) {
  const visible = useScreenVisible();
  const covered = useRef(false);
  useEffect(() => {
    if (visible && covered.current) {
      reload();
    }
    covered.current = !visible;
  }, [visible, reload]);
}
