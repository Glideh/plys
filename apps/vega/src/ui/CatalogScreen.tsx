import React, {useCallback, useEffect, useRef, useState} from 'react';
import {FlatList, StyleSheet, View} from 'react-native';
import type {ClientError} from '../data/errors';
import {filterCount, filtersJson, hasFilters, type CatalogFilters} from '../data/filters';
import type {CatalogKind, CatalogSort, ItemCard, ItemPage} from '../data/models';
import {errorMessage, fill, t, titleCount} from '../i18n';
import {Button} from './Button';
import {filtersSummary} from './filterLabels';
import {partialLabel} from './format';
import {useFailure, useNavigation} from './navigation';
import {CardTile} from './CardTile';
import {LANDSCAPE_GRID_WIDTH, POSTER_COLUMNS} from './PosterTile';
import {Failed, Loading, Notice} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

const SORTS: {sort: CatalogSort; label: string}[] = [
  {sort: 'title', label: t.sortTitle},
  {sort: 'added', label: t.sortAdded},
  {sort: 'year', label: t.sortYear},
  {sort: 'rating', label: t.sortRating},
];

/** The pages of a sorted and filtered catalog, loaded as the list is scrolled. */
function usePages(kind: CatalogKind, sort: CatalogSort, filters: CatalogFilters, query?: string) {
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
      const next = await catalog.page(kind, sort, current.offset, undefined, query, filters);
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
        if (!current.offset) {
          // The titles shown do not match what is now asked for.
          setItems([]);
        }
      }
    } finally {
      current.loading = false;
    }
  }, [catalog, kind, sort, query, filters, fail]);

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
  const [filters, setFilters] = useState<CatalogFilters>({});
  const {open} = useNavigation();
  const count = filterCount(filters);
  const {items, page, error, more} = usePages(kind, sort, filters, query);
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
        {hasFilters(kind) && (
          <Button
            icon="filter"
            label={fill(t.filters, {count})}
            onPress={() => open({name: 'filters', kind, filters, onApply: setFilters})}
            primary={count > 0}
            style={[styles.option, styles.filters]}
            testID="filters"
          />
        )}
      </View>
      <Notice text={filtersSummary(filters, kind)} />
      <Notice text={partialLabel(page)} />
      <FlatList
        columnWrapperStyle={styles.row}
        contentContainerStyle={styles.content}
        data={items}
        key={`${sort} ${filtersJson(filters)}`}
        keyExtractor={(card) => card.id}
        ListEmptyComponent={error ? null : <Text style={styles.count}>{count ? t.noResults : t.empty}</Text>}
        ListFooterComponent={
          error && (
            <View style={styles.footer}>
              <Text style={styles.error}>{errorMessage(error)}</Text>
              <Button icon="refresh" label={t.retry} onPress={more} testID="more" />
            </View>
          )
        }
        numColumns={landscape ? 3 : POSTER_COLUMNS}
        onEndReached={error ? undefined : more}
        onEndReachedThreshold={2}
        renderItem={({item: card, index}) => (
          <CardTile autoFocus={index === 0} card={card} width={landscape ? LANDSCAPE_GRID_WIDTH : undefined} />
        )}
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
  filters: {marginLeft: 'auto'},
  content: {gap: 20, paddingHorizontal: GUTTER, paddingTop: 12, paddingBottom: 40},
  row: {gap: 16},
  footer: {flexDirection: 'row', alignItems: 'center', gap: 16},
  error: {color: color.error, fontSize: 14},
});
