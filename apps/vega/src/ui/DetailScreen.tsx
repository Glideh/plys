import React, {useCallback, useState} from 'react';
import {Image, ScrollView, StyleSheet, View} from 'react-native';
import type {ClientError} from '../data/errors';
import type {ChildItem, ItemDetail, ItemRef, ServerRef} from '../data/models';
import {errorMessage, fill, t} from '../i18n';
import {playable as playableVersion} from '../playback/tracks';
import {Button} from './Button';
import {clock, durationLabel, episodeCode, itemTitle} from './format';
import {useFailure, useLoad, useNavigation, useReloadOnReturn} from './navigation';
import {PosterTile} from './PosterTile';
import {Rail} from './Rail';
import {Failed, Loading} from './Status';
import {Text} from './Text';
import {color, GUTTER} from './theme';

export const DetailScreen = ({item: opened}: {item: ItemRef}) => {
  const {catalog, open, onWatched} = useNavigation();
  const [picked, setPicked] = useState<ItemRef | null>(null);
  const {
    data: title,
    error,
    reload,
  } = useLoad(useCallback(() => catalog.title(picked ?? opened, !!picked), [catalog, opened, picked]));
  useReloadOnReturn(reload);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<ClientError | null>(null);
  const fail = useFailure();
  if (!title) {
    return error ? <Failed error={error} onRetry={reload} /> : <Loading />;
  }
  // The copy shown, which may be on another server than the one opened.
  const {ref, item} = title;
  const servers = title.sources.filter(
    (copy, index, all) => all.findIndex((other) => other.serverId === copy.serverId) === index,
  );
  const shownServer = title.sources.find((copy) => copy.itemId === item.id)?.serverId;
  const toggleWatched = async (watched: boolean) => {
    await catalog.setWatched(ref, watched);
    onWatched(ref.id, watched);
  };

  const act = async (action: () => Promise<void>) => {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      await reload();
    } catch (caught) {
      setActionError(fail(caught));
    } finally {
      setBusy(false);
    }
  };
  /** Asks for the copy first: the page keeps the one it shows when the other server does not answer. */
  const pick = async (copy: ServerRef) => {
    const target = {id: copy.itemId!, source: copy};
    setBusy(true);
    setActionError(null);
    try {
      await catalog.item(target);
      setPicked(target);
    } catch (caught) {
      setActionError(fail(caught));
    } finally {
      setBusy(false);
    }
  };
  // The other levels of a series are on the same server.
  const go = (id: string) => open({name: 'detail', item: {id, source: ref.source}});
  const image = (path?: string | null) => (path ? catalog.mediaUrl(path, ref.source) : null);

  const children = item.children ?? [];
  const playable = playableVersion(item) !== null;
  const play = (position: number) => open({name: 'player', item: ref, detail: item, position});
  const resumeAt = item.positionSeconds ?? 0;
  const poster = image(item.posterUrl ?? item.thumbUrl);
  const portrait = !!item.posterUrl && item.kind !== 'video';
  const backdrop = image(item.backdropUrl ?? item.thumbUrl);
  const canWatchlist = !item.ancestors?.length && ['movie', 'series', 'video'].includes(item.kind);
  const failure = actionError ?? error;
  return (
    <View style={styles.screen}>
      {backdrop && <Image resizeMode="cover" source={{uri: backdrop}} style={styles.backdrop} />}
      <ScrollView contentContainerStyle={styles.content} showsVerticalScrollIndicator={false}>
        <View style={styles.header}>
          {poster && (
            <Image
              resizeMode="cover"
              source={{uri: poster}}
              style={!portrait ? styles.thumbnail : children.length ? styles.posterSmall : styles.poster}
            />
          )}
          <View style={styles.texts}>
            {!!item.ancestors?.length && (
              <View style={styles.actions}>
                {item.ancestors.map((ancestor) => (
                  <Button
                    key={ancestor.id}
                    label={itemTitle(ancestor)}
                    onPress={() => go(ancestor.id)}
                    style={styles.ancestor}
                    testID={`ancestor-${ancestor.kind}`}
                  />
                ))}
              </View>
            )}
            <Text accessibilityRole="header" numberOfLines={2} style={styles.title}>
              {itemTitle(item)}
            </Text>
            {!!item.originalTitle && item.originalTitle !== item.title && (
              <Text numberOfLines={1} style={styles.muted}>
                {item.originalTitle}
              </Text>
            )}
            {!!facts(item, ref.source) && <Text style={styles.facts}>{facts(item, ref.source)}</Text>}
            {!!item.tagline && (
              <Text numberOfLines={1} style={styles.tagline}>
                {item.tagline}
              </Text>
            )}
            {!!item.overview && (
              <Text numberOfLines={children.length ? 4 : 8} style={styles.overview}>
                {item.overview}
              </Text>
            )}
            {!playable && !children.length && <Text style={styles.warning}>{t.unavailable}</Text>}
            {failure && <Text style={styles.error}>{errorMessage(failure)}</Text>}
            <View style={styles.actions}>
              {playable && (
                <Button
                  autoFocus
                  icon="play"
                  label={resumeAt > 0 ? fill(t.resume, {time: clock(resumeAt)}) : t.play}
                  onPress={() => play(resumeAt)}
                  primary
                  testID="play"
                />
              )}
              {playable && resumeAt > 0 && (
                <Button icon="replay" label={t.restart} onPress={() => play(0)} testID="restart" />
              )}
              {(playable || item.kind === 'episode' || children.length > 0) && (
                <Button
                  autoFocus={!playable && !children.length}
                  disabled={busy}
                  icon={item.watched ? 'removeDone' : 'done'}
                  label={item.watched ? t.markUnwatched : t.markWatched}
                  onPress={() => act(() => toggleWatched(!item.watched))}
                  testID="watched"
                />
              )}
              {canWatchlist && (
                <Button
                  disabled={busy}
                  icon={item.inWatchlist ? 'favorite' : 'favoriteBorder'}
                  label={item.inWatchlist ? t.removeFromWatchlist : t.addToWatchlist}
                  onPress={() => act(() => catalog.setWatchlisted(ref, item, !item.inWatchlist))}
                  testID="watchlist"
                />
              )}
              {item.next && (
                <Button icon="skipNext" label={t.nextEpisode} onPress={() => go(item.next!.id)} testID="next" />
              )}
            </View>
            {servers.length > 1 && (
              <View style={styles.servers}>
                <Text style={styles.muted}>{t.heldBy}</Text>
                {servers.map((copy) => (
                  <Button
                    key={copy.serverId}
                    selected={copy.serverId === shownServer}
                    label={copy.serverName ?? ''}
                    disabled={busy}
                    onPress={() => copy.serverId !== shownServer && pick(copy)}
                    style={styles.ancestor}
                    testID={`server-${copy.serverId}`}
                  />
                ))}
              </View>
            )}
          </View>
        </View>
        {children.length > 0 && (
          <Rail
            items={children}
            keyOf={(child) => child.id}
            landscape={children[0].kind !== 'season'}
            renderItem={(child, index) => (
              <Child autoFocus={index === 0} child={child} image={image} onPress={() => go(child.id)} />
            )}
            title={item.kind === 'series' ? t.seasons : t.episodes}
          />
        )}
        <Credits label={item.kind === 'series' ? t.creators : t.directors} names={item.directors} />
        <Credits label={t.cast} names={item.cast?.map((person) => person.name)} />
      </ScrollView>
    </View>
  );
};

interface ChildProps {
  child: ChildItem;
  autoFocus: boolean;
  image: (path?: string | null) => string | null;
  onPress: () => void;
}

const Child = ({child, autoFocus, image, onPress}: ChildProps) => {
  const season = child.kind === 'season';
  const seconds = (child.runtimeMinutes ?? 0) * 60;
  return (
    <PosterTile
      autoFocus={autoFocus}
      image={image(season ? child.posterUrl : child.thumbUrl ?? child.posterUrl)}
      label={season ? null : episodeCode(null, child.episodeNumber)}
      landscape={!season}
      onPress={onPress}
      progress={seconds ? (child.positionSeconds ?? 0) / seconds : 0}
      subtitle={seconds ? durationLabel(seconds) : null}
      testID={`child-${child.id}`}
      title={itemTitle(child)}
      unwatched={child.unwatchedCount}
      watched={child.watched}
    />
  );
};

const Credits = ({label, names}: {label: string; names?: string[]}) =>
  names?.length ? (
    <Text numberOfLines={2} style={styles.credits}>
      <Text style={styles.creditsLabel}>{label}</Text>
      {`  ${names.join(', ')}`}
    </Text>
  ) : null;

function facts(item: ItemDetail, source?: ServerRef): string {
  return [
    item.kind === 'episode' ? episodeCode(item.seasonNumber, item.episodeNumber) : null,
    item.year,
    item.runtimeMinutes ? durationLabel(item.runtimeMinutes * 60) : null,
    item.watched ? t.watched : null,
    item.rating ? `TMDB ${item.rating.toFixed(1)}` : null,
    item.imdbRating ? `IMDb ${item.imdbRating.toFixed(1)}` : null,
    item.genres?.slice(0, 4).join(', '),
    // Only a paired server is worth naming.
    source?.serverUrl ? source.serverName : null,
  ]
    .filter(Boolean)
    .join('  ·  ');
}

const styles = StyleSheet.create({
  screen: {flex: 1},
  backdrop: {...StyleSheet.absoluteFillObject, opacity: 0.15},
  content: {gap: 18, paddingVertical: 20},
  header: {flexDirection: 'row', gap: 28, paddingHorizontal: GUTTER},
  poster: {width: 172, height: 258, borderRadius: 12},
  // Leaves room for the first row of seasons or episodes under the header.
  posterSmall: {width: 140, height: 210, borderRadius: 12},
  thumbnail: {width: 232, height: 131, borderRadius: 12},
  texts: {flex: 1, gap: 8},
  title: {color: color.textStrong, fontSize: 30, fontWeight: '700'},
  muted: {color: color.muted, fontSize: 14},
  facts: {color: color.text, fontSize: 14},
  tagline: {color: color.muted, fontSize: 15, fontStyle: 'italic'},
  overview: {color: color.text, fontSize: 15, lineHeight: 21},
  warning: {color: color.muted, fontSize: 15},
  error: {color: color.error, fontSize: 14},
  actions: {flexDirection: 'row', flexWrap: 'wrap', gap: 12},
  servers: {flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: 12},
  ancestor: {minHeight: 34, paddingHorizontal: 12},
  credits: {paddingHorizontal: GUTTER, color: color.text, fontSize: 14, lineHeight: 20},
  creditsLabel: {color: color.muted},
});
