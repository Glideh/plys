import React from 'react';
import {StyleSheet, Text as Run, View} from 'react-native';
import type {Cue} from '../playback/subtitles';
import {fontOf, Text} from './Text';

/** Width of the black outline around the letters: text has no stroke in React Native, so copies are drawn behind it. */
const OUTLINE = 1.5;
const AROUND = [0, 1, 2, 3, 4, 5, 6, 7].map((step) => ({
  transform: [
    {translateX: Math.cos((step * Math.PI) / 4) * OUTLINE},
    {translateY: Math.sin((step * Math.PI) / 4) * OUTLINE},
  ],
}));

/** `raised` keeps the subtitles above the progress bar. */
export const Subtitles = ({cues, raised}: {cues: Cue[]; raised: boolean}) =>
  cues.length ? (
    <View pointerEvents="none" style={[styles.area, raised && styles.raised]} testID="subtitles">
      {cues.map((cue) => (
        <View key={`${cue.start} ${cue.runs[0].text}`}>
          {AROUND.map((offset, index) => (
            <CueText cue={cue} key={index} style={[styles.outline, offset]} />
          ))}
          <CueText cue={cue} style={styles.front} />
        </View>
      ))}
    </View>
  ) : null;

const CueText = ({cue, style}: {cue: Cue; style: object}) => (
  <Text accessible={false} style={[styles.text, style]}>
    {cue.runs.map(({text, italic}, index) => (
      <Run key={index} style={italic && styles.italic}>
        {text}
      </Run>
    ))}
  </Text>
);

const styles = StyleSheet.create({
  area: {position: 'absolute', left: 80, right: 80, bottom: 32, alignItems: 'center'},
  raised: {bottom: 112},
  // The medium size of the Android TV app.
  text: {fontSize: 30, lineHeight: 38, fontWeight: '800', textAlign: 'center'},
  outline: {position: 'absolute', left: 0, right: 0, top: 0, color: '#000'},
  front: {color: '#FFF'},
  italic: fontOf({fontWeight: '800', fontStyle: 'italic'}),
});
