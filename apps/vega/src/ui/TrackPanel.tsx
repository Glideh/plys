import React, {useEffect} from 'react';
import {BackHandler, ScrollView, StyleSheet, Text, View} from 'react-native';
import type {ItemDetail, Version} from '../data/models';
import {t, uiLanguage} from '../i18n';
import type {PlaybackController} from '../playback/PlaybackController';
import {languageName} from '../playback/languages';
import {originalLanguage, trackLabels} from '../playback/tracks';
import {Focusable} from './focus';
import {color} from './theme';

export const hasTracks = ({audio, subtitles, externalSubtitles}: Version) =>
  (audio?.length ?? 0) > 1 || !!subtitles?.length || !!externalSubtitles?.length;

interface Props {
  controller: PlaybackController;
  item: ItemDetail;
  onClose: () => void;
}

/** The choice of the audio and subtitle tracks, over the video that goes on. */
export const TrackPanel = ({controller, item, onClose}: Props) => {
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
    </View>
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

interface ChoiceProps {
  label: string;
  selected: boolean;
  onPress: () => void;
  testID: string;
  autoFocus?: boolean;
}

const Choice = ({label, selected, onPress, testID, autoFocus}: ChoiceProps) => (
  <Focusable
    accessibilityLabel={label}
    accessibilityRole="radio"
    accessibilityState={{checked: selected}}
    autoFocus={autoFocus}
    onPress={onPress}
    style={(focused) => [styles.choice, focused && styles.choiceFocused]}
    testID={testID}>
    {(focused) => (
      <>
        <View style={[styles.radio, focused && styles.radioFocused]}>
          {selected && <View style={[styles.dot, focused && styles.dotFocused]} />}
        </View>
        <Text numberOfLines={1} style={[styles.label, focused && styles.labelFocused]}>
          {label}
        </Text>
      </>
    )}
  </Focusable>
);

const styles = StyleSheet.create({
  panel: {
    position: 'absolute',
    left: 0,
    right: 0,
    bottom: 0,
    flexDirection: 'row',
    gap: 32,
    height: 300,
    paddingHorizontal: 48,
    paddingTop: 20,
    backgroundColor: 'rgba(16, 20, 27, 0.92)',
  },
  column: {flex: 1, gap: 10},
  title: {color: color.textStrong, fontSize: 20, fontWeight: '700'},
  list: {gap: 4, paddingBottom: 28},
  choice: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    height: 42,
    paddingHorizontal: 12,
    borderRadius: 8,
    borderWidth: 3,
    borderColor: 'transparent',
  },
  choiceFocused: {backgroundColor: color.text, borderColor: color.accent300},
  radio: {
    alignItems: 'center',
    justifyContent: 'center',
    width: 18,
    height: 18,
    borderRadius: 9,
    borderWidth: 2,
    borderColor: color.muted,
  },
  radioFocused: {borderColor: color.surface950},
  dot: {width: 8, height: 8, borderRadius: 4, backgroundColor: color.accent400},
  dotFocused: {backgroundColor: color.surface950},
  label: {flex: 1, color: color.text, fontSize: 16, fontWeight: '600'},
  labelFocused: {color: color.surface950},
});
