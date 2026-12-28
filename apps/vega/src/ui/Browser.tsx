import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {BackHandler, StyleSheet, Text, View} from 'react-native';
import {Catalog} from '../data/Catalog';
import type {ClientError} from '../data/errors';
import type {PlysApi} from '../data/PlysApi';
import {t} from '../i18n';
import {CatalogScreen} from './CatalogScreen';
import {DetailScreen} from './DetailScreen';
import {FilterPickerScreen} from './FilterPickerScreen';
import {FiltersScreen} from './FiltersScreen';
import {Focusable, ScreenHost, type Target} from './focus';
import {HomeScreen} from './HomeScreen';
import {PlayerScreen} from './PlayerScreen';
import {SearchScreen} from './SearchScreen';
import {NavigationContext, type Screen} from './navigation';
import {WatchlistScreen} from './WatchlistScreen';
import {color} from './theme';

interface Entry {
  key: number;
  screen: Screen;
}

const SECTIONS: {id: string; label: string; screen: Screen}[] = [
  {id: 'home', label: t.home, screen: {name: 'home'}},
  {id: 'search', label: t.search, screen: {name: 'search'}},
  {id: 'movies', label: t.movies, screen: {name: 'catalog', kind: 'movies'}},
  {id: 'series', label: t.series, screen: {name: 'catalog', kind: 'series'}},
  {id: 'other', label: t.other, screen: {name: 'catalog', kind: 'other'}},
  {id: 'watchlist', label: t.watchlist, screen: {name: 'watchlist'}},
];

/** The menu entry of a screen; a title opened from Home stays in Home. */
const sectionOf = (screen: Screen) =>
  screen.name === 'catalog' ? screen.kind : ['search', 'watchlist'].includes(screen.name) ? screen.name : 'home';

interface Props {
  api: PlysApi;
  onSignOut: () => void;
  onSessionLost: (error: ClientError) => void;
}

/** The signed-in app: a menu, and a stack of screens that Back goes down. Home is always at its bottom. */
export const Browser = ({api, onSignOut, onSessionLost}: Props) => {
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
  const openSection = (screen: Screen) => {
    const key = nextKey.current++;
    setStack(([home]) => (screen.name === 'home' ? [home] : [home, {key, screen}]));
  };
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

  // The remote enters the menu at the height it comes from, which may be the sign-out button: go to the current section.
  const inMenu = useRef(false);
  const currentItem = useRef<Target>(null);
  const enterMenu = useCallback(() => {
    if (!inMenu.current) {
      inMenu.current = true;
      currentItem.current?.requestTVFocus?.();
    }
  }, []);
  const leaveMenu = useCallback(() => {
    inMenu.current = false;
  }, []);
  return (
    <NavigationContext.Provider value={navigation}>
      <View style={styles.browser}>
        <View accessibilityRole="menu" style={[styles.menu, playing && styles.hidden]}>
          <Text style={styles.brand}>Plys</Text>
          {SECTIONS.map(({id, label, screen}) => (
            <MenuItem
              current={id === section}
              id={id}
              key={id}
              label={label}
              onFocus={enterMenu}
              onPress={() => openSection(screen)}
              targetRef={id === section ? currentItem : undefined}
            />
          ))}
          <View style={styles.spacer} />
          <MenuItem id="sign-out" label={t.signOut} onFocus={enterMenu} onPress={onSignOut} />
        </View>
        <View style={styles.screens}>
          {stack.map(({key, screen}, index) => (
            <ScreenHost key={key} onFocus={leaveMenu} visible={index === stack.length - 1}>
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
              {screen.name === 'detail' && <DetailScreen item={screen.item} />}
              {screen.name === 'player' && (
                <PlayerScreen
                  advanced={screen.advanced}
                  detail={screen.detail}
                  item={screen.item}
                  position={screen.position}
                />
              )}
            </ScreenHost>
          ))}
        </View>
      </View>
    </NavigationContext.Provider>
  );
};

interface MenuItemProps {
  id: string;
  label: string;
  onPress: () => void;
  onFocus: () => void;
  current?: boolean;
  targetRef?: React.RefObject<Target | null>;
}

const MenuItem = ({id, label, onPress, onFocus, current, targetRef}: MenuItemProps) => (
  <Focusable
    accessibilityLabel={label}
    accessibilityRole="menuitem"
    accessibilityState={{selected: !!current}}
    onFocus={onFocus}
    onPress={onPress}
    targetRef={targetRef}
    style={(focused) => [styles.item, focused && styles.itemFocused]}
    testID={id === 'sign-out' ? id : `menu-${id}`}>
    {(focused) => (
      <Text numberOfLines={1} style={[styles.label, current && styles.labelCurrent, focused && styles.labelFocused]}>
        {label}
      </Text>
    )}
  </Focusable>
);

const styles = StyleSheet.create({
  browser: {flex: 1, flexDirection: 'row', backgroundColor: color.surface950},
  menu: {width: 152, gap: 6, paddingHorizontal: 12, paddingVertical: 28, backgroundColor: color.surface900},
  hidden: {display: 'none'},
  brand: {marginBottom: 16, paddingHorizontal: 12, color: color.textStrong, fontSize: 24, fontWeight: '800'},
  spacer: {flex: 1},
  item: {
    justifyContent: 'center',
    height: 42,
    paddingHorizontal: 10,
    borderRadius: 8,
    borderWidth: 3,
    borderColor: 'transparent',
  },
  itemFocused: {backgroundColor: color.text, borderColor: color.accent300},
  label: {color: color.muted, fontSize: 15, fontWeight: '600'},
  labelCurrent: {color: color.accent300},
  labelFocused: {color: color.surface950},
  screens: {flex: 1},
});
