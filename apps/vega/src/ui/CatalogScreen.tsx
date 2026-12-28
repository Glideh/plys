import React, {useCallback, useEffect, useRef, useState} from 'react';
import {FlatList, StyleSheet, Text, View} from 'react-native';
import type {ClientError} from '../data/errors';
import type {CatalogKind, CatalogSort, ItemCard, ItemPage} from '../data/models';
import {errorMessage, t, titleCount} from '../i18n';
import {Button} from './Button';
import {partialLabel} from './format';
import {useFailure, useNavigation} from './navigation';
import {CardTile} from './CardTile';
import {Failed, Loading, Notice} from './Status';
import {color, GUTTER} from './theme';

const SORTS: {sort: CatalogSort; label: string}[] = [
  {sort: 'title', label: t.sortTitle},
  {sort: 'added', label: t.sortAdded},
  {sort: 'year', label: t.sortYear},
  {sort: 'rating', label: t.sortRating},
];

/** The pages of a sorted catalog, loaded as the list is scrolled. */
function usePages(kind: CatalogKind, sort: CatalogSort, query?: string) {
  const {catalog} = useNavigation();
  const fail = useFailure();
  const [items, setItems] = useState<ItemCard[]>([]);
  const [page, setPage] = useState<ItemPage | null>(null);
  const [error, setError] = useState<ClientError | null>(null);
  /** Position of the next page; the titles received so far, repeated ones included. */
  const list = useRef({offset: 0, total: Infinity, loading: false});

  const more = useCallback(async () => {
    const current = list.current;
    if (current.loading || current.offset >= current.total) {
      return;
    }
    current.loading = true;
    setError(null);
    try {
      const next = await catalog.page(kind, sort, current.offset, undefined, query);
      if (current !== list.current) {
        return;
      }
      const first = current.offset === 0;
      current.offset += next.items.length;
      current.total = next.items.length ? next.total : current.offset;
      setPage(next);
      // A title added meanwhile shifts the pages, which then repeat one.
      setItems((known) => {
        const ids = new Set(first ? [] : known.map((card) => card.id));
        return [...(first ? [] : known), ...next.items.filter((card) => !ids.has(card.id))];
      });
    } catch (caught) {
      if (current === list.current) {
        setError(fail(caught));
      }
    } finally {
      current.loading = false;
    }
  }, [catalog, kind, sort, query, fail]);

  useEffect(() => {
    list.current = {offset: 0, total: Infinity, loading: false};
    more();
    return () => {
      list.current = {offset: 0, total: 0, loading: false};
    };
  }, [more]);
  return {items, page, error, more};
}

export const CatalogScreen = ({kind, query}: {kind: CatalogKind; query?: string}) => {
  const [sort, setSort] = useState<CatalogSort>('title');
  const {items, page, error, more} = usePages(kind, sort, query);
  const landscape = kind === 'other';
  if (!page) {
    return error ? <Failed error={error} onRetry={more} /> : <Loading />;
  }
  return (
    <View style={styles.screen}>
      <View style={styles.header}>
        <Text accessibilityRole="header" style={styles.title}>
          {query ? `${t[kind]} · ${query}` : t[kind]}
        </Text>
        <Text style={styles.count}>{titleCount(page.total)}</Text>
      </View>
      {/* Above the first column: Up from there would otherwise enter the menu. */}
      <View accessibilityLabel={t.sort} style={styles.header}>
        {SORTS.map((option) => (
          <Button
            key={option.sort}
            label={option.label}
            onPress={() => setSort(option.sort)}
            primary={option.sort === sort}
            style={styles.option}
            testID={`sort-${option.sort}`}
          />
        ))}
      </View>
      <Notice text={partialLabel(page)} />
      <FlatList
        columnWrapperStyle={styles.row}
        contentContainerStyle={styles.content}
        data={items}
        key={sort}
        keyExtractor={(card) => card.id}
        ListEmptyComponent={<Text style={styles.count}>{t.empty}</Text>}
        ListFooterComponent={
          error && (
            <View style={styles.footer}>
              <Text style={styles.error}>{errorMessage(error)}</Text>
              <Button label={t.retry} onPress={more} testID="more" />
            </View>
          )
        }
        numColumns={landscape ? 3 : 5}
        onEndReached={error ? undefined : more}
        onEndReachedThreshold={2}
        renderItem={({item: card, index}) => <CardTile autoFocus={index === 0} card={card} />}
        showsVerticalScrollIndicator={false}
        testID="grid"
      />
    </View>
  );
};

const styles = StyleSheet.create({
  screen: {flex: 1, gap: 8, paddingTop: 20},
  header: {flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: GUTTER},
  title: {color: color.textStrong, fontSize: 24, fontWeight: '700'},
  count: {flex: 1, color: color.muted, fontSize: 14},
  option: {minHeight: 36, paddingHorizontal: 12},
  content: {gap: 20, paddingHorizontal: GUTTER, paddingTop: 12, paddingBottom: 40},
  row: {gap: 16},
  footer: {flexDirection: 'row', alignItems: 'center', gap: 16},
  error: {color: color.error, fontSize: 14},
});
