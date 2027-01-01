import React, {useCallback} from 'react';
import {ScrollView, StyleSheet, View} from 'react-native';
import {cardRef} from '../data/Catalog';
import type {HomeItem, ItemCard} from '../data/models';
import {fill, t} from '../i18n';
import {durationLabel, episodeCode, isLandscape, partialLabel} from './format';
import {useLoad, useNavigation, useReloadOnReturn} from './navigation';
import {PosterTile} from './PosterTile';
import {Rail} from './Rail';
import {Failed, Loading, Notice} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

const RECENT = [
  {kind: 'movies', title: t.recentMovies},
  {kind: 'series', title: t.recentSeries},
  {kind: 'other', title: t.recentOther},
] as const;

export const HomeScreen = () => {
  const {catalog, open} = useNavigation();
  const load = useCallback(async () => {
    const [home, ...recent] = await Promise.all([
      catalog.home(),
      ...RECENT.map(({kind}) => catalog.page(kind, 'added', 0, 20)),
    ]);
    return {home, recent};
  }, [catalog]);
  const {data, error, reload} = useLoad(load);
  useReloadOnReturn(reload);

  if (!data) {
    return error ? <Failed error={error} onRetry={reload} /> : <Loading />;
  }
  const watching = [
    {title: t.continueWatching, items: data.home.continueWatching},
    {title: t.nextUp, items: data.home.nextUp},
  ].filter((rail) => rail.items.length);
  const recent = RECENT.map(({title}, index) => ({title, items: data.recent[index].items})).filter(
    (rail) => rail.items.length,
  );
  return (
    <ScrollView contentContainerStyle={styles.content} showsVerticalScrollIndicator={false}>
      <Notice text={partialLabel(data.home)} />
      {watching.length > 0 && (
        <View style={styles.watching}>
          {watching.map((rail, row) => (
            <Rail
              fit
              items={rail.items}
              key={rail.title}
              keyOf={(item) => item.source.serverId + item.id}
              landscape
              renderItem={(item: HomeItem, index) => (
                <PosterTile
                  autoFocus={row === 0 && index === 0}
                  image={homeImage(item) ? catalog.mediaUrl(homeImage(item)!, item.source) : null}
                  landscape
                  // The landscape image alone hardly tells the title. A poster shown in its place already carries it.
                  logo={item.backdropUrl && item.logoUrl ? catalog.mediaUrl(item.logoUrl, item.source) : null}
                  onPress={() => open({name: 'detail', item: {id: item.id, source: item.source}})}
                  progress={item.durationSeconds ? (item.positionSeconds ?? 0) / item.durationSeconds : 0}
                  subtitle={homeSubtitle(item)}
                  title={item.showTitle || item.title}
                  // Without a landscape image, only videos have a thumbnail that fills the frame: posters are portrait.
                  whole={!item.backdropUrl && item.kind !== 'video'}
                />
              )}
              title={rail.title}
            />
          ))}
        </View>
      )}
      {recent.map((rail, row) => (
        <Rail
          items={rail.items}
          key={rail.title}
          keyOf={(card) => card.id}
          landscape={isLandscape(rail.items[0])}
          renderItem={(card: ItemCard, index) => (
            <PosterTile
              autoFocus={!watching.length && row === 0 && index === 0}
              image={card.posterUrl ? catalog.mediaUrl(card.posterUrl) : null}
              landscape={isLandscape(card)}
              onPress={() => open({name: 'detail', item: cardRef(card)})}
              subtitle={card.year?.toString()}
              testID={`recent-${card.id}`}
              title={card.title}
              unwatched={card.unwatchedCount}
              watched={card.watched}
            />
          )}
          title={rail.title}
        />
      ))}
      {!watching.length && !recent.length && <Text style={styles.empty}>{t.empty}</Text>}
    </ScrollView>
  );
};

const homeImage = (item: HomeItem) => item.backdropUrl ?? item.posterUrl;

function homeSubtitle(item: HomeItem): string {
  const left = item.positionSeconds && item.durationSeconds ? item.durationSeconds - item.positionSeconds : 0;
  return [
    episodeCode(item.seasonNumber, item.episodeNumber),
    left > 0 ? fill(t.timeLeft, {time: durationLabel(left)}) : null,
  ]
    .filter(Boolean)
    .join(' · ');
}

const styles = StyleSheet.create({
  content: {gap: 24, paddingVertical: 28},
  /** Both rails share a row while they fit, otherwise the second one wraps. */
  watching: {flexDirection: 'row', flexWrap: 'wrap', rowGap: 24},
  empty: {paddingHorizontal: GUTTER, color: color.muted, fontSize: 16},
});
