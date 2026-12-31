import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {BackHandler, StyleSheet, View} from 'react-native';
import {Catalog} from '../data/Catalog';
import type {ClientError} from '../data/errors';
import type {PlysApi} from '../data/PlysApi';
import {t} from '../i18n';
import {AccountList} from './AccountList';
import {CatalogScreen} from './CatalogScreen';
import {DetailScreen} from './DetailScreen';
import {FilterPickerScreen} from './FilterPickerScreen';
import {FiltersScreen} from './FiltersScreen';
import {ScreenHost} from './focus';
import {HomeScreen} from './HomeScreen';
import {Menu, MENU_WIDTH, type MenuHandle} from './Menu';
import {PlayerScreen} from './PlayerScreen';
import {SearchScreen} from './SearchScreen';
import {NavigationContext, type Screen} from './navigation';
import {WatchlistScreen} from './WatchlistScreen';
import {Text} from './Text';
import {color, GUTTER} from './theme';

interface Entry {
  key: number;
  screen: Screen;
}

/** The menu entry of a screen; a title opened from Home stays in Home. */
const sectionOf = (screen: Screen) =>
  screen.name === 'catalog'
    ? screen.kind
    : ['search', 'watchlist', 'accounts'].includes(screen.name)
    ? screen.name
    : 'home';

interface Props {
  api: PlysApi;
  onSignOut: () => void;
  onAddAccount: () => void;
  /** The accounts of the device, or the one in use, may have changed. */
  onAccountsChanged: () => void;
  onSessionLost: (error: ClientError) => void;
}

/** The signed-in app: a menu, and a stack of screens that Back goes down. Home is always at its bottom. */
export const Browser = ({api, onSignOut, onAddAccount, onAccountsChanged, onSessionLost}: Props) => {
  const catalog = useMemo(() => new Catalog(api), [api]);
  const nextKey = useRef(1);
  const [stack, setStack] = useState<Entry[]>([{key: 0, screen: {name: 'home'}}]);

  const open = useCallback((screen: Screen) => {
    const key = nextKey.current++;
    setStack((entries) => [...entries, {key, screen}]);
  }, []);
  const back = useCallback(() => setStack((entries) => (entries.length > 1 ? entries.slice(0, -1) : entries)), []);
  const replace = useCallback((count: number, screen: Screen) => {
    const key = nextKey.current++;
    setStack((entries) => [...entries.slice(0, Math.max(1, entries.length - count)), {key, screen}]);
  }, []);
  const [watched, setWatched] = useState<Record<string, boolean>>({});
  const onWatched = useCallback((id: string, value: boolean) => setWatched((known) => ({...known, [id]: value})), []);
  const navigation = useMemo(
    () => ({catalog, open, back, replace, watched, onWatched, onSessionLost}),
    [catalog, open, back, replace, watched, onWatched, onSessionLost],
  );

  const deep = stack.length > 1;
  useEffect(() => {
    if (!deep) {
      // Home leaves Back to the system, which closes the app.
      return;
    }
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      back();
      return true;
    });
    return () => subscription.remove();
  }, [deep, back]);

  const playing = stack[stack.length - 1].screen.name === 'player';
  const section = sectionOf((stack[1] ?? stack[0]).screen);

  const menu = useRef<MenuHandle>(null);
  const focusScreen = useRef<(() => void) | null>(null);
  const closeMenu = useCallback(() => focusScreen.current?.(), []);
  // Coming from the menu, the remote lands on the nearest element: go back to the one that had the focus.
  const onScreenFocus = useCallback(() => {
    if (menu.current?.leave()) {
      focusScreen.current?.();
    }
  }, []);
  const openSection = (screen: Screen) => {
    const key = nextKey.current++;
    setStack(([home]) => (screen.name === 'home' ? [home] : [home, {key, screen}]));
    if (screen.name === 'home' && !deep) {
      closeMenu();
    }
  };
  return (
    <NavigationContext.Provider value={navigation}>
      <View style={styles.browser}>
        <View style={[styles.screens, playing && styles.full]}>
          {stack.map(({key, screen}, index) => (
            <ScreenHost focusRef={focusScreen} key={key} onFocus={onScreenFocus} visible={index === stack.length - 1}>
              {screen.name === 'home' && <HomeScreen />}
              {screen.name === 'catalog' && <CatalogScreen kind={screen.kind} query={screen.query} />}
              {screen.name === 'filters' && (
                <FiltersScreen filters={screen.filters} kind={screen.kind} onApply={screen.onApply} />
              )}
              {screen.name === 'filterPicker' && (
                <FilterPickerScreen
                  criterion={screen.criterion}
                  filters={screen.filters}
                  kind={screen.kind}
                  onPick={screen.onPick}
                />
              )}
              {screen.name === 'search' && <SearchScreen />}
              {screen.name === 'watchlist' && <WatchlistScreen />}
              {screen.name === 'accounts' && (
                <View style={styles.accounts}>
                  <Text accessibilityRole="header" style={styles.title}>
                    {t.accounts}
                  </Text>
                  <AccountList
                    api={api}
                    onAdd={onAddAccount}
                    onChanged={onAccountsChanged}
                    onCurrent={() => openSection({name: 'home'})}
                  />
                </View>
              )}
              {screen.name === 'detail' && <DetailScreen item={screen.item} />}
              {screen.name === 'player' && (
                <PlayerScreen
                  advanced={screen.advanced}
                  detail={screen.detail}
                  fromSeries={screen.fromSeries}
                  item={screen.item}
                  position={screen.position}
                  selection={screen.selection}
                />
              )}
            </ScreenHost>
          ))}
        </View>
        {/* Last, to unfold over the screens. */}
        {!playing && (
          <Menu
            account={api.accounts.find(({current}) => current)}
            onClose={closeMenu}
            onOpen={openSection}
            onSignOut={onSignOut}
            ref={menu}
            section={section}
          />
        )}
      </View>
    </NavigationContext.Provider>
  );
};

const styles = StyleSheet.create({
  browser: {flex: 1, backgroundColor: color.surface950},
  screens: {flex: 1, marginLeft: MENU_WIDTH},
  full: {marginLeft: 0},
  accounts: {gap: 14, paddingHorizontal: GUTTER, paddingTop: 20},
  title: {color: color.textStrong, fontSize: 24, fontWeight: '700'},
});
