import React from 'react';
import {StyleSheet, Text as NativeText, type TextProps, type TextStyle} from 'react-native';

/**
 * Nunito, the font of every client. Vega neither picks a weight in a font nor slants it: each face is a family, made by
 * `scripts/nunito.py`.
 */
const FAMILIES: Record<string, string> = {600: 'Nunito600', 700: 'Nunito700', 800: 'Nunito800'};
const ITALICS: Record<string, string> = {800: 'Nunito800Italic'};

export const fontOf = ({fontWeight, fontStyle}: TextStyle = {}): TextStyle => ({
  fontFamily:
    fontStyle === 'italic'
      ? ITALICS[String(fontWeight)] ?? 'Nunito400Italic'
      : FAMILIES[String(fontWeight)] ?? 'Nunito400',
  fontWeight: 'normal',
  fontStyle: 'normal',
});

/** A text in Nunito, in the `fontWeight` of its style. A part of another text must keep the native one, to inherit it. */
export const Text = ({style, ...props}: TextProps) => (
  <NativeText {...props} style={[style, fontOf(StyleSheet.flatten(style))]} />
);
