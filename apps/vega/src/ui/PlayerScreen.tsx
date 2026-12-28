import {useTVEventHandler, type HWEvent} from '@amazon-devices/react-native-kepler';
import {KeplerVideoSurfaceView} from '@amazon-devices/react-native-w3cmedia';
import React, {useCallback, useEffect, useRef, useState} from 'react';
import {ActivityIndicator, AppState, BackHandler, StyleSheet, Text, View} from 'react-native';
import type {ItemDetail, ItemRef} from '../data/models';
import {errorMessage, t} from '../i18n';
import {PlaybackController} from '../playback/PlaybackController';
import {seekPosition} from '../playback/position';
import {playable} from '../playback/tracks';
import {VegaEngine} from '../playback/VegaEngine';
import {Button} from './Button';
import {Focusable} from './focus';
import {clock, episodeCode, itemTitle} from './format';
import {Subtitles} from './Subtitles';
import {hasOptions, TrackPanel} from './TrackPanel';
import {useNavigation} from './navigation';
import {color} from './theme';

/** Seconds moved by a press of left or right, then of the rewind and fast forward keys. */
const STEP = 10;
const SKIP = 60;
/** Presses add up until this delay: one stream is opened, not one per press. */
const SEEK_DELAY_MS = 700;
const HIDE_DELAY_MS = 4000;

const SEEKS: Record<string, number> = {
  left: -STEP,
  right: STEP,
  rewind: -SKIP,
  skip_backward: -SKIP,
  forward: SKIP,
  fast_forward: SKIP,
  skip_forward: SKIP,
};

interface Props {
  item: ItemRef;
  detail: ItemDetail;
  position: number;
  advanced?: boolean;
}

/** The video, driven with the keys of the remote. Only the choice of the tracks and an error have something to focus. */
export const PlayerScreen = ({item, detail, position, advanced}: Props) => {
  const {catalog, back, replace, onSessionLost} = useNavigation();
  const [, refresh] = useState({});
  const controllerRef = useRef<PlaybackController | null>(null);
  controllerRef.current ??= new PlaybackController(catalog, item, detail, position, () => refresh({}));
  const controller = controllerRef.current;
  const {state} = controller;

  const [choosing, setChoosing] = useState(false);
  const surface = useRef<string | null>(null);
  const active = useRef(AppState.currentState !== 'background');
  const attach = useCallback(() => {
    const handle = surface.current;
    if (handle && active.current) {
      controller.resume((events) => new VegaEngine(handle, events));
    }
  }, [controller]);
  useEffect(() => {
    const subscription = AppState.addEventListener('change', (next) => {
      active.current = next === 'active';
      if (next === 'background') {
        controller.suspend();
      } else {
        attach();
      }
    });
    return () => subscription.remove();
  }, [controller, attach]);

  // The page behind reloads when it is shown again: the position must be saved before.
  const left = useRef(false);
  const leave = useCallback(() => {
    controller.close().then(() => {
      if (left.current) {
        return;
      }
      left.current = true;
      if (advanced) {
        replace(2, {name: 'detail', item});
      } else {
        back();
      }
    });
  }, [controller, back, replace, advanced, item]);
  const next = detail.next;
  const playNext = useCallback(async () => {
    if (!next) {
      return;
    }
    const ref = {id: next.id, source: item.source};
    const loading = catalog.item(ref).catch(() => null);
    await controller.close();
    const following = await loading;
    if (left.current) {
      return;
    }
    left.current = true;
    if (following && playable(following)) {
      replace(1, {name: 'player', item: ref, detail: following, position: next.positionSeconds, advanced: true});
    } else {
      // Its page tells what is wrong, and can try again.
      replace(2, {name: 'detail', item: ref});
    }
  }, [catalog, controller, item, next, replace]);
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      leave();
      return true;
    });
    return () => subscription.remove();
  }, [leave]);
  useEffect(
    () => () => {
      left.current = true;
      controller.close();
    },
    [controller],
  );
  useEffect(() => {
    if (!state.ended) {
      return;
    }
    setChoosing(false);
    if (next && catalog.autoplayNext) {
      playNext();
    } else {
      leave();
    }
  }, [state.ended, leave, next, catalog, playNext]);
  useEffect(() => {
    if (state.error?.failure === 'session') {
      onSessionLost(state.error);
    }
  }, [state.error, onSessionLost]);

  const canChoose = hasOptions(controller.version, next);
  useEffect(() => {
    if (state.error) {
      setChoosing(false);
    }
  }, [state.error]);
  const closePanel = useCallback(() => {
    setChoosing(false);
    setTouched({});
  }, []);

  const [pendingSeek, setPendingSeek] = useState(0);
  const [touched, setTouched] = useState({});
  const [shown, setShown] = useState(true);
  useEffect(() => {
    if (!pendingSeek) {
      return;
    }
    const timer = setTimeout(() => {
      controller.seek(pendingSeek);
      setPendingSeek(0);
    }, SEEK_DELAY_MS);
    return () => clearTimeout(timer);
  }, [pendingSeek, controller]);
  useEffect(() => {
    setShown(true);
    const timer = setTimeout(() => setShown(false), HIDE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [touched, state.paused, state.loading]);

  useTVEventHandler(({eventType, eventKeyAction}: HWEvent) => {
    // 1 is the release of the key. Holding it repeats the press.
    if (eventKeyAction === 1 || state.error) {
      return;
    }
    if (choosing && ['left', 'right', 'up', 'down', 'select'].includes(eventType)) {
      return;
    }
    if (canChoose && (eventType === 'down' || eventType === 'menu')) {
      setChoosing(!choosing);
    } else if (eventType in SEEKS) {
      setPendingSeek((pending) => pending + SEEKS[eventType]);
    } else if (eventType === 'select' || eventType === 'playpause' || eventType === 'play') {
      // Vega sends `play` for the play, the pause and the play/pause keys alike.
      controller.togglePause();
    } else if (eventType === 'pause') {
      controller.setPaused(true);
    } else if (eventType !== 'up' && eventType !== 'down') {
      return;
    }
    setTouched({});
  });

  const target = pendingSeek ? seekPosition(state.position, pendingSeek, state.duration) : state.position;
  const series = detail.ancestors?.[0]?.title;
  const context = [series, detail.kind === 'episode' ? episodeCode(detail.seasonNumber, detail.episodeNumber) : null]
    .filter(Boolean)
    .join(' · ');
  const visible = shown || state.paused || state.loading || !!state.error || pendingSeek !== 0;
  return (
    <View style={styles.screen} testID="player">
      <KeplerVideoSurfaceView
        onSurfaceViewCreated={(handle) => {
          surface.current = handle;
          attach();
        }}
        onSurfaceViewDestroyed={() => {
          surface.current = null;
          controller.suspend();
        }}
        scalingmode="fit"
        style={styles.video}
      />
      {/* The system only sends the keys to an app that has the focus. */}
      {!state.error && !choosing && (
        <Focusable accessibilityLabel={itemTitle(detail)} autoFocus style={styles.keys}>
          {null}
        </Focusable>
      )}
      {!choosing && <Subtitles cues={state.cues} raised={visible} />}
      {visible && !choosing && (
        <View pointerEvents="box-none" style={styles.overlay}>
          <View style={styles.top}>
            {!!context && <Text style={styles.context}>{context}</Text>}
            <Text numberOfLines={1} style={styles.title}>
              {itemTitle(detail)}
            </Text>
          </View>
          <View style={styles.bottom}>
            {state.error ? (
              <>
                <Text style={styles.error}>{errorMessage(state.error)}</Text>
                <View style={styles.actions}>
                  <Button autoFocus label={t.retry} onPress={() => controller.retry()} primary testID="retry" />
                  <Button label={t.back} onPress={leave} testID="back" />
                </View>
              </>
            ) : (
              <>
                <View style={styles.progress}>
                  <View style={styles.status}>
                    {state.loading ? (
                      <ActivityIndicator color={color.accent400} style={styles.spinner} />
                    ) : (
                      <PlayMark paused={state.paused} />
                    )}
                  </View>
                  <Text style={styles.time} testID="position">
                    {clock(target)}
                  </Text>
                  <View style={styles.track}>
                    <View
                      style={[
                        styles.bar,
                        {width: `${state.duration ? Math.min(1, target / state.duration) * 100 : 0}%`},
                      ]}
                    />
                  </View>
                  <Text style={styles.time}>{clock(state.duration)}</Text>
                </View>
                {canChoose && (
                  <View style={styles.hint}>
                    <View style={styles.downMark} />
                    <Text style={styles.hintLabel}>{next ? `${t.tracks} · ${t.nextEpisode}` : t.tracks}</Text>
                    {state.subtitlesFailed && <Text style={styles.hintError}>{t.subtitlesFailed}</Text>}
                  </View>
                )}
              </>
            )}
          </View>
        </View>
      )}
      {choosing && <TrackPanel controller={controller} item={detail} onClose={closePanel} onNext={playNext} />}
    </View>
  );
};

/** Drawn, like the watched mark: the system font has no such symbols. */
const PlayMark = ({paused}: {paused: boolean}) =>
  paused ? (
    <View style={styles.pauseMark} testID="paused">
      <View style={styles.pauseBar} />
      <View style={styles.pauseBar} />
    </View>
  ) : (
    <View style={styles.playMark} />
  );

const styles = StyleSheet.create({
  screen: {flex: 1, backgroundColor: '#000'},
  video: {...StyleSheet.absoluteFillObject},
  keys: {...StyleSheet.absoluteFillObject},
  overlay: {...StyleSheet.absoluteFillObject, justifyContent: 'space-between'},
  top: {gap: 2, paddingHorizontal: 48, paddingTop: 28, paddingBottom: 20, backgroundColor: 'rgba(0, 0, 0, 0.55)'},
  context: {color: color.accent300, fontSize: 16, fontWeight: '600'},
  title: {color: '#FFF', fontSize: 28, fontWeight: '700'},
  bottom: {paddingHorizontal: 48, paddingTop: 20, paddingBottom: 28, backgroundColor: 'rgba(0, 0, 0, 0.55)'},
  progress: {flexDirection: 'row', alignItems: 'center', gap: 16},
  status: {alignItems: 'center', justifyContent: 'center', width: 28, height: 28},
  // The indicator of the system is three wide dots.
  spinner: {transform: [{scale: 0.35}]},
  time: {color: '#FFF', fontSize: 16, fontWeight: '600'},
  track: {flex: 1, height: 6, borderRadius: 3, overflow: 'hidden', backgroundColor: 'rgba(255, 255, 255, 0.3)'},
  bar: {height: 6, backgroundColor: color.accent400},
  pauseMark: {flexDirection: 'row', gap: 5},
  pauseBar: {width: 6, height: 20, borderRadius: 1, backgroundColor: '#FFF'},
  playMark: {
    borderTopWidth: 10,
    borderBottomWidth: 10,
    borderLeftWidth: 17,
    borderTopColor: 'transparent',
    borderBottomColor: 'transparent',
    borderLeftColor: '#FFF',
  },
  hint: {flexDirection: 'row', alignItems: 'center', gap: 10, marginTop: 8, marginLeft: 6},
  downMark: {
    borderLeftWidth: 7,
    borderRightWidth: 7,
    borderTopWidth: 9,
    borderLeftColor: 'transparent',
    borderRightColor: 'transparent',
    borderTopColor: color.muted,
  },
  hintLabel: {color: color.muted, fontSize: 14, fontWeight: '600'},
  hintError: {color: color.error, fontSize: 14},
  error: {marginBottom: 14, color: color.error, fontSize: 16},
  actions: {flexDirection: 'row', gap: 12},
});
