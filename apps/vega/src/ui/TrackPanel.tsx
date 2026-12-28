import React, {useEffect, useState} from 'react';
import {BackHandler, ScrollView, StyleSheet, View} from 'react-native';
import type {ItemDetail, NextItem, Version} from '../data/models';
import {t, uiLanguage} from '../i18n';
import type {PlaybackController} from '../playback/PlaybackController';
import {languageName} from '../playback/languages';
import {originalLanguage, trackLabels} from '../playback/tracks';
import {Choice} from './Choice';
import {episodeCode, itemTitle} from './format';
import {useNavigation} from './navigation';
import {Text} from './Text';
import {color} from './theme';

export const hasOptions = (version: Version | null, next?: NextItem | null) =>
  !!version &&
  (!!next || (version.audio?.length ?? 0) > 1 || !!version.subtitles?.length || !!version.externalSubtitles?.length);

interface Props {
  controller: PlaybackController;
  item: ItemDetail;
  onClose: () => void;
  onNext: () => void;
}

/** The choice of the audio and subtitle tracks, and the next episode, over the video that goes on. */
export const TrackPanel = ({controller, item, onClose, onNext}: Props) => {
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      onClose();
      return true;
    });
    return () => subscription.remove();
  }, [onClose]);
  const {version, state} = controller;
  const {selection} = state;
  if (!version || !selection) {
    return null;
  }
  const {audio = [], subtitles = [], externalSubtitles = []} = version;
  const audioLabels = trackLabels(audio, uiLanguage, originalLanguage(item));
  const subtitleLabels = trackLabels(subtitles, uiLanguage);
  const off = selection.subtitleIndex === null && selection.externalSubtitleId === null;
  return (
    <View style={styles.panel} testID="tracks">
      {audio.length > 0 && (
        <Column title={t.audio}>
          {audio.map(({index}, position) => (
            <Choice
              autoFocus={selection.audioIndex === index}
              key={index}
              label={audioLabels[position]}
              onPress={() => controller.selectAudio(index)}
              selected={selection.audioIndex === index}
              testID={`audio-${index}`}
            />
          ))}
        </Column>
      )}
      <Column title={t.subtitles}>
        <Choice
          autoFocus={!audio.length}
          label={t.noSubtitles}
          onPress={() => controller.selectSubtitles({subtitleIndex: null, externalSubtitleId: null})}
          selected={off}
          testID="subtitles-off"
        />
        {subtitles.map(({index}, position) => (
          <Choice
            key={index}
            label={subtitleLabels[position]}
            onPress={() => controller.selectSubtitles({subtitleIndex: index, externalSubtitleId: null})}
            selected={selection.subtitleIndex === index}
            testID={`subtitles-${index}`}
          />
        ))}
        {externalSubtitles.map(({id, language, release, hearingImpaired}) => (
          <Choice
            key={id}
            label={[languageName(language, uiLanguage), hearingImpaired && t.hearingImpaired, release]
              .filter(Boolean)
              .join(' · ')}
            onPress={() => controller.selectSubtitles({subtitleIndex: null, externalSubtitleId: id})}
            selected={selection.externalSubtitleId === id}
            testID={`subtitles-${id}`}
          />
        ))}
      </Column>
      {item.next && <NextColumn next={item.next} onNext={onNext} />}
    </View>
  );
};

const NextColumn = ({next, onNext}: {next: NextItem; onNext: () => void}) => {
  const {catalog} = useNavigation();
  const [autoplay, setAutoplay] = useState(catalog.autoplayNext);
  const toggle = () => {
    setAutoplay(!autoplay);
    catalog.setAutoplayNext(!autoplay).catch(() => setAutoplay(catalog.autoplayNext));
  };
  const code = episodeCode(next.seasonNumber, next.episodeNumber);
  return (
    <Column title={t.nextEpisode}>
      <Choice
        label={[code, next.title.trim() ? itemTitle(next) : null].filter(Boolean).join(' · ') || t.nextEpisode}
        icon="skipNext"
        onPress={onNext}
        testID="play-next"
      />
      <Choice label={t.autoplay} onPress={toggle} selected={autoplay} square testID="autoplay" />
    </Column>
  );
};

const Column = ({title, children}: React.PropsWithChildren<{title: string}>) => (
  <View style={styles.column}>
    <Text accessibilityRole="header" style={styles.title}>
      {title}
    </Text>
    <ScrollView contentContainerStyle={styles.list} showsVerticalScrollIndicator={false}>
      {children}
    </ScrollView>
  </View>
);

const styles = StyleSheet.create({
  panel: {
    position: 'absolute',
    left: 0,
    right: 0,
    bottom: 0,
    flexDirection: 'row',
    gap: 12,
    height: 300,
    paddingHorizontal: 32,
    paddingTop: 20,
    backgroundColor: 'rgba(16, 20, 27, 0.92)',
  },
  column: {flex: 1, gap: 10},
  title: {paddingHorizontal: 13, color: color.textStrong, fontSize: 20, fontWeight: '700'},
  list: {gap: 4, paddingBottom: 28},
});
