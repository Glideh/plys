import React, {useCallback, useRef} from 'react';
import {FlatList, StyleSheet, View} from 'react-native';
import type {WatchlistItem} from '../data/models';
import {t, titleCount} from '../i18n';
import {CardTile} from './CardTile';
import {POSTER_COLUMNS} from './PosterTile';
import {partialLabel} from './format';
import {useLoad, useNavigation, useReloadOnReturn} from './navigation';
import {Failed, Loading, Notice} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

const keyOf = (item: WatchlistItem) => `${item.source.serverId}/${item.id}`;

/** The titles the user plans to watch, on every server. */
export const WatchlistScreen = () => {
  const {catalog} = useNavigation();
  const {data, error, reload} = useLoad(useCallback(() => catalog.watchlist(), [catalog]));
  useReloadOnReturn(reload);
  // A title removed from its page is gone when coming back: the one that takes its place gets the focus.
  const focused = useRef(0);
  if (!data) {
    return error ? <Failed error={error} onRetry={reload} /> : <Loading />;
  }
  const preferred = Math.min(focused.current, data.items.length - 1);
  return (
    <View style={styles.screen}>
      <View style={styles.header}>
        <Text accessibilityRole="header" style={styles.title}>
          {t.watchlist}
        </Text>
        <Text style={styles.muted}>{titleCount(data.items.length)}</Text>
      </View>
      <Notice text={partialLabel(data)} />
      <FlatList
        columnWrapperStyle={styles.row}
        contentContainerStyle={styles.content}
        data={data.items}
        keyExtractor={keyOf}
        ListEmptyComponent={<Text style={styles.muted}>{t.watchlistEmpty}</Text>}
        numColumns={POSTER_COLUMNS}
        renderItem={({item, index}) => (
          <CardTile
            autoFocus={index === preferred}
            card={{...item, sources: [item.source]}}
            // Videos are cropped like posters, as on the web: the list mixes them with movies and series.
            landscape={false}
            onFocus={() => {
              focused.current = index;
            }}
            subtitle={[item.year, item.source.serverUrl && item.source.serverName].filter(Boolean).join(' · ')}
          />
        )}
        showsVerticalScrollIndicator={false}
      />
    </View>
  );
};

const styles = StyleSheet.create({
  screen: {flex: 1, gap: 8, paddingTop: 20},
  header: {flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: GUTTER},
  title: {color: color.textStrong, fontSize: 24, fontWeight: '700'},
  muted: {color: color.muted, fontSize: 14},
  content: {gap: 20, paddingHorizontal: GUTTER, paddingTop: 12, paddingBottom: 40},
  row: {gap: 16},
});
