import React, {useCallback, useEffect, useRef, useState} from 'react';
import {ScrollView, StyleSheet, View} from 'react-native';
import {MIN_SEARCH_LENGTH} from '../data/Catalog';
import type {ClientError} from '../data/errors';
import {
  isCategory,
  isSearchOnly,
  type CatalogFilters,
  type FilterCategory,
  type FilterChoice,
  type FilterOption,
} from '../data/filters';
import type {CatalogKind, FilterOptions} from '../data/models';
import {errorMessage, fill, t, uiLanguage} from '../i18n';
import {Button} from './Button';
import {Choice} from './Choice';
import {Field} from './Field';
import {CHOICES, filterLabel} from './filterLabels';
import {partialLabel} from './format';
import {useFailure, useNavigation} from './navigation';
import {SEARCH_DELAY_MS} from './SearchScreen';
import {Loading, Notice} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

const LOCALE = uiLanguage === 'pt' ? 'pt-BR' : uiLanguage;

/** The values of a criterion that match `term`; the previous ones stay until they arrive. */
function useOptions(kind: CatalogKind, criterion: FilterCategory | FilterChoice, term: string) {
  const {catalog} = useNavigation();
  const fail = useFailure();
  const [found, setFound] = useState<FilterOptions | null>(
    isCategory(criterion) ? null : {options: CHOICES[criterion]},
  );
  const [error, setError] = useState<ClientError | null>(null);
  const [attempt, setAttempt] = useState(0);
  const waiting = isSearchOnly(criterion) && [...term].length < MIN_SEARCH_LENGTH;
  const asked = useRef(false);
  useEffect(() => {
    if (!isCategory(criterion)) {
      return;
    }
    setError(null);
    if (waiting) {
      setFound(null);
      return;
    }
    let current = true;
    const ask = async () => {
      asked.current = true;
      try {
        const answer = await catalog.filterOptions(kind, criterion, term, LOCALE);
        if (current) {
          setFound(answer);
        }
      } catch (caught) {
        if (current) {
          setFound(null);
          setError(fail(caught));
        }
      }
    };
    // The whole list is asked for at once, a search when the user stops typing.
    const timer = setTimeout(ask, term || asked.current ? SEARCH_DELAY_MS : 0);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [catalog, fail, kind, criterion, term, waiting, attempt]);
  const retry = useCallback(() => setAttempt((count) => count + 1), []);
  return {found, error, waiting, retry};
}

interface Props {
  kind: CatalogKind;
  criterion: FilterCategory | FilterChoice;
  filters: CatalogFilters;
  onPick: (option: FilterOption | null) => void;
}

/** The choice of the value of a criterion. */
export const FilterPickerScreen = ({kind, criterion, filters, onPick}: Props) => {
  const {back} = useNavigation();
  const [text, setText] = useState('');
  const {found, error, waiting, retry} = useOptions(kind, criterion, text.trim());
  const current = filters[criterion];
  // The server refuses a genre both included and excluded.
  const opposite = criterion === 'genres' ? 'excludeGenres' : criterion === 'excludeGenres' ? 'genres' : null;
  const hidden = [current?.id, opposite && filters[opposite]?.id];
  // Values with a fixed list keep their order; elsewhere the current one comes first, whatever the search.
  const fixed = !isCategory(criterion);
  const options = (found?.options ?? []).filter(({id}) => fixed || !hidden.includes(id));
  const listed = current && !fixed ? [current, ...options] : options;
  const pick = (option: FilterOption | null) => {
    onPick(option);
    back();
  };
  const typing = isSearchOnly(criterion) && !current;
  return (
    <View style={styles.screen}>
      <Text accessibilityRole="header" style={styles.title}>
        {filterLabel(criterion, kind)}
      </Text>
      {!fixed && (
        <Field
          autoFocus={typing}
          label={t.search}
          onChangeText={setText}
          icon="search"
          returnKeyType="search"
          style={styles.gutter}
          testID="filter-search"
          value={text}
        />
      )}
      {waiting && <Text style={styles.hint}>{fill(t.searchHint, {count: MIN_SEARCH_LENGTH})}</Text>}
      {found && <Notice text={partialLabel(found)} />}
      <ScrollView keyboardShouldPersistTaps="handled" showsVerticalScrollIndicator={false}>
        <View style={styles.list}>
          <Choice
            autoFocus={!typing && !current}
            label={t.anyValue}
            onPress={() => pick(null)}
            selected={!current}
            style={styles.option}
            testID="option-any"
          />
          {listed.map((option) => (
            <Choice
              autoFocus={option.id === current?.id}
              key={option.id}
              label={option.label}
              onPress={() => pick(option)}
              selected={option.id === current?.id}
              style={styles.option}
              testID={`option-${option.id}`}
            />
          ))}
        </View>
        {error && (
          <View style={styles.failure}>
            <Text style={styles.error}>{errorMessage(error)}</Text>
            <Button icon="refresh" label={t.retry} onPress={retry} testID="retry" />
          </View>
        )}
        {!found && !error && !waiting && <Loading />}
        {found && !found.options.length && <Text style={styles.hint}>{t.noResults}</Text>}
      </ScrollView>
    </View>
  );
};

const styles = StyleSheet.create({
  screen: {flex: 1, gap: 12, paddingTop: 20},
  gutter: {paddingHorizontal: GUTTER},
  title: {paddingHorizontal: GUTTER, color: color.textStrong, fontSize: 24, fontWeight: '700'},
  hint: {paddingHorizontal: GUTTER, color: color.muted, fontSize: 16},
  list: {flexDirection: 'row', flexWrap: 'wrap', paddingHorizontal: GUTTER - 13, paddingBottom: 20},
  option: {width: '33.33%'},
  failure: {flexDirection: 'row', alignItems: 'center', gap: 16, paddingHorizontal: GUTTER},
  error: {color: color.error, fontSize: 14},
});
