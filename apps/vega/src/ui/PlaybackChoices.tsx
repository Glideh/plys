import React, {useEffect, useRef} from 'react';
import {StyleSheet, View} from 'react-native';
import type {ItemDetail, PlaybackSelection, ServerRef, TitleCopy, Version} from '../data/models';
import {t, uiLanguage} from '../i18n';
import {
  audioRule,
  audioTrack,
  externalLabel,
  initialSelection,
  originalLanguage,
  pickAudio,
  subtitleRule,
  trackLabels,
} from '../playback/tracks';
import {Button} from './Button';
import type {Choices, Option} from './ChoiceDialog';
import type {Target} from './focus';
import {versionLabel} from './format';
import {useNavigation} from './navigation';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  /** What plays: the title, or the next episode of a series. */
  item: ItemDetail;
  serverName: string;
  version: Version | null;
  selection: PlaybackSelection | null;
  /** The copies whose versions are offered, the one shown included. */
  copies: TitleCopy[];
  /** The other servers of a series, which switches server as a whole. */
  servers: ServerRef[];
  disabled: boolean;
  onSelection: (selection: PlaybackSelection) => void;
  onCopy: (copy: TitleCopy, selection: PlaybackSelection) => void;
  onServer: (server: ServerRef) => void;
  /** Shows the choices of a line over the page. */
  onOpen: (choices: Choices) => void;
  /** They are shown. */
  open: boolean;
}

type Line = 'version' | 'audio' | 'subtitles';

/**
 * The version, the audio and the subtitles that will play, one per line like in the Android TV app: a button that opens
 * the choices when there are several, plain text otherwise.
 */
export const PlaybackChoices = ({
  item,
  serverName,
  version,
  selection,
  copies,
  servers,
  disabled,
  onSelection,
  onCopy,
  onServer,
  onOpen,
  open,
}: Props) => {
  const {catalog} = useNavigation();
  const learn = (rules: ReturnType<typeof audioRule>) => {
    if (rules) {
      catalog.learnTracks(rules).catch(() => console.warn('Track choice not learnt'));
    }
  };

  const versions: Option[] = copies
    .flatMap((copy) => (copy.item.versions ?? []).map((candidate) => ({copy, candidate})))
    .filter(({candidate}) => !candidate.error)
    .sort((a, b) => (b.candidate.size ?? 0) - (a.candidate.size ?? 0))
    .map(({copy, candidate}) => ({
      id: `version-${candidate.id}`,
      label: versionLabel(copy.serverName, candidate),
      selected: copy.item.id === item.id && candidate.id === version?.id,
      onPress: () => {
        const next = initialSelection(copy.item, candidate, catalog.trackPreferences, uiLanguage);
        if (copy.item.id === item.id) {
          onSelection(next);
        } else {
          onCopy(copy, next);
        }
      },
    }));
  versions.push(
    ...servers.map((server) => ({
      id: `server-${server.serverId}`,
      label: server.serverName ?? '',
      selected: false,
      onPress: () => onServer(server),
    })),
  );

  const {audio = [], subtitles = [], externalSubtitles = []} = version ?? {};
  const audioLabels = trackLabels(audio, uiLanguage, originalLanguage(item));
  const playing = version && selection ? audioTrack(version, selection.audioIndex) : undefined;
  const audios: Option[] = audio.map(({index}, position) => ({
    id: `audio-${index}`,
    label: audioLabels[position],
    selected: index === playing?.index,
    onPress: () => {
      if (version && selection) {
        learn(audioRule(item, version, index));
        onSelection(pickAudio(selection, index, version, catalog.trackPreferences, uiLanguage));
      }
    },
  }));

  const subtitleLabels = trackLabels(subtitles, uiLanguage);
  const subtitle = (id: string, label: string, subtitleIndex: number | null, externalSubtitleId: string | null) => ({
    id: `subtitles-${id}`,
    label,
    selected: selection?.subtitleIndex === subtitleIndex && selection.externalSubtitleId === externalSubtitleId,
    onPress: () => {
      if (version && selection) {
        const next = {...selection, subtitleIndex, externalSubtitleId};
        learn(subtitleRule(version, next));
        onSelection(next);
      }
    },
  });
  const texts: Option[] = [
    subtitle('off', t.noSubtitles, null, null),
    ...subtitles.map(({index}, position) => subtitle(String(index), subtitleLabels[position], index, null)),
    ...externalSubtitles.map((external) => subtitle(external.id, externalLabel(external, uiLanguage), null, external.id)),
  ];

  const buttons = useRef<Record<Line, React.RefObject<Target | null>>>({
    version: React.createRef(),
    audio: React.createRef(),
    subtitles: React.createRef(),
  }).current;
  // The dialog takes the focus with it: it goes back to the line that opened it, once it can have it.
  const last = useRef<Line | null>(null);
  useEffect(() => {
    if (!open && !disabled && last.current) {
      buttons[last.current].current?.requestTVFocus?.();
      last.current = null;
    }
  }, [open, disabled, buttons]);

  const shownVersion = versionLabel(serverName, version);
  const lines: {line: Line; title: string; value: string; options: Option[]}[] = [];
  if (shownVersion || versions.length) {
    lines.push({line: 'version', title: t.version, value: shownVersion, options: versions});
  }
  if (version) {
    const chosen = (options: Option[]) => options.find((option) => option.selected)?.label;
    if (audios.length) {
      lines.push({line: 'audio', title: t.audio, value: chosen(audios) ?? '', options: audios});
    }
    lines.push({line: 'subtitles', title: t.subtitles, value: chosen(texts) ?? t.noSubtitles, options: texts});
  }
  return (
    <View style={styles.lines}>
      {lines.map(({line, title, value, options}) => (
        <View key={line} style={styles.line}>
          <Text numberOfLines={1} style={styles.name}>
            {title}
          </Text>
          {options.some((option) => !option.selected) ? (
            <Button
              accessibilityLabel={`${title}, ${value}`}
              disabled={disabled}
              label={value}
              onPress={() => {
                last.current = line;
                onOpen({title, options});
              }}
              style={styles.button}
              targetRef={buttons[line]}
              testID={`choose-${line}`}
            />
          ) : (
            <Text numberOfLines={1} style={styles.value} testID={`value-${line}`}>
              {value}
            </Text>
          )}
        </View>
      ))}
    </View>
  );
};

const styles = StyleSheet.create({
  lines: {gap: 6, marginTop: 4},
  // As high with a text as with a button, for the values to line up.
  line: {flexDirection: 'row', alignItems: 'center', height: 38},
  name: {width: 104, color: color.muted, fontSize: 14},
  button: {flexShrink: 1, minHeight: 38, paddingHorizontal: 12},
  // The padding and the border of the button.
  value: {flexShrink: 1, paddingHorizontal: 15, color: color.text, fontSize: 16, fontWeight: '600'},
});
