import React, {useCallback, useEffect, useRef, useState} from 'react';
import {ScrollView, StyleSheet, View} from 'react-native';
import {MIN_SEARCH_LENGTH} from '../data/Catalog';
import type {ClientError} from '../data/errors';
import type {SearchResult} from '../data/models';
import {errorMessage, fill, t} from '../i18n';
import {Button} from './Button';
import {CardTile} from './CardTile';
import {Field} from './Field';
import type {Target} from './focus';
import {isLandscape, partialLabel} from './format';
import {useFailure, useNavigation} from './navigation';
import {tileHeight} from './PosterTile';
import {Rail} from './Rail';
import {Loading, Notice} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

/** Between the last key and the request. */
export const SEARCH_DELAY_MS = 350;

interface Found {
  term: string;
  result: SearchResult;
}

/** Searches while the user types. The matches of the previous search stay until the next ones arrive. */
function useSearch(term: string) {
  const {catalog} = useNavigation();
  const fail = useFailure();
  const [found, setFound] = useState<Found | null>(null);
  const [error, setError] = useState<ClientError | null>(null);
  const [attempt, setAttempt] = useState(0);
  // Counted like the server does, not in UTF-16 units.
  const active = [...term].length >= MIN_SEARCH_LENGTH;
  useEffect(() => {
    setError(null);
    if (!active) {
      setFound(null);
      return;
    }
    let current = true;
    const timer = setTimeout(async () => {
      try {
        const result = await catalog.search(term);
        if (current) {
          setFound({term, result});
        }
      } catch (caught) {
        if (current) {
          setError(fail(caught));
        }
      }
    }, SEARCH_DELAY_MS);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [catalog, fail, term, active, attempt]);
  const retry = useCallback(() => setAttempt((count) => count + 1), []);
  return {active, found, error, retry};
}

export const SearchScreen = () => {
  const {open} = useNavigation();
  const [text, setText] = useState('');
  const term = text.trim();
  const {active, found, error, retry} = useSearch(term);

  // The search key of the keyboard moves to the first match, once it is there.
  const first = useRef<Target>(null);
  const [submitted, setSubmitted] = useState<string | null>(null);
  useEffect(() => {
    if (submitted !== null && found?.term === submitted) {
      setSubmitted(null);
      first.current?.requestTVFocus?.();
    }
  }, [submitted, found]);

  const groups = found?.result.groups ?? [];
  return (
    <View style={styles.screen}>
      <Field
        autoFocus
        label={t.searchLabel}
        onChangeText={(value) => {
          setText(value);
          setSubmitted(null);
        }}
        onSubmitEditing={() => setSubmitted(term)}
        icon="search"
        returnKeyType="search"
        style={styles.field}
        testID="search"
        value={text}
      />
      {!active && <Text style={styles.hint}>{fill(t.searchHint, {count: MIN_SEARCH_LENGTH})}</Text>}
      {error && (
        <View style={styles.failure}>
          <Text style={styles.error}>{errorMessage(error)}</Text>
          <Button icon="refresh" label={t.retry} onPress={retry} testID="retry" />
        </View>
      )}
      {active && !found && !error && <Loading />}
      {found && (
        <ScrollView
          contentContainerStyle={styles.content}
          keyboardShouldPersistTaps="handled"
          showsVerticalScrollIndicator={false}>
          <Notice text={partialLabel(found.result)} />
          {!groups.length && <Text style={styles.hint}>{fill(t.noMatch, {query: found.term})}</Text>}
          {groups.map(({kind, items, total}, row) => (
            <Rail
              footer={
                total > items.length ? (
                  <Button
                    label={fill(t.seeAll, {count: total})}
                    onPress={() => open({name: 'catalog', kind, query: found.term})}
                    style={[styles.all, {height: tileHeight(isLandscape(items[0]))}]}
                    testID={`all-${kind}`}
                  />
                ) : null
              }
              items={items}
              key={kind}
              keyOf={(card) => card.id}
              landscape={isLandscape(items[0])}
              renderItem={(card, index) => (
                <CardTile card={card} targetRef={row === 0 && index === 0 ? first : undefined} />
              )}
              title={t[kind]}
            />
          ))}
        </ScrollView>
      )}
    </View>
  );
};

const styles = StyleSheet.create({
  screen: {flex: 1, gap: 14, paddingTop: 20},
  field: {paddingHorizontal: GUTTER},
  hint: {paddingHorizontal: GUTTER, color: color.muted, fontSize: 16},
  failure: {flexDirection: 'row', alignItems: 'center', gap: 16, paddingHorizontal: GUTTER},
  error: {color: color.error, fontSize: 14},
  content: {gap: 24, paddingBottom: 28},
  // As high as the tiles: the remote only reaches what is level with them.
  all: {marginLeft: 16},
});
