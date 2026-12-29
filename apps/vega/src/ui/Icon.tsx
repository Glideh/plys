import React from 'react';
import {Text, type StyleProp, type TextStyle} from 'react-native';

/** Codes of the font Material Icons Outlined: the icons of the Android TV app. */
const ICONS = {
  back: 0xe5c4,
  check: 0xe5ca,
  chevronRight: 0xe5cc,
  close: 0xe5cd,
  done: 0xe876,
  down: 0xe313,
  favorite: 0xe87d,
  favoriteBorder: 0xe87e,
  filter: 0xe152,
  home: 0xe88a,
  lock: 0xe897,
  logout: 0xe9ba,
  movie: 0xe02c,
  password: 0xf042,
  pause: 0xe034,
  personAdd: 0xe7fe,
  play: 0xe037,
  qrCode: 0xe00a,
  refresh: 0xe5d5,
  removeDone: 0xe9d3,
  replay: 0xe042,
  search: 0xe8b6,
  skipNext: 0xe044,
  tv: 0xe333,
  videoLibrary: 0xe04a,
};
export type IconName = keyof typeof ICONS;

interface Props {
  name: IconName;
  color: string;
  size?: number;
  style?: StyleProp<TextStyle>;
  testID?: string;
}

/** A decoration: the label beside it says the same. */
export const Icon = ({name, color, size = 20, style, testID}: Props) => (
  <Text
    accessible={false}
    style={[{width: size, color, fontFamily: 'Material Icons Outlined', fontSize: size, lineHeight: size}, style]}
    testID={testID}>
    {String.fromCharCode(ICONS[name])}
  </Text>
);
