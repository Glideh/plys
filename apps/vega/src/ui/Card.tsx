import React, {type PropsWithChildren} from 'react';
import {StyleSheet, Text, View} from 'react-native';
import {color} from './theme';

/** A panel centred on the screen, under the name of the app. */
export const Card = ({width, children}: PropsWithChildren<{width: number}>) => (
  <View style={styles.screen}>
    <View style={[styles.card, {width}]}>
      <Text style={styles.brand}>Plys</Text>
      {children}
    </View>
  </View>
);

const styles = StyleSheet.create({
  screen: {flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: color.surface950},
  card: {
    gap: 14,
    paddingHorizontal: 40,
    paddingVertical: 24,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: color.hairline,
    backgroundColor: color.surface900,
  },
  brand: {color: color.textStrong, fontSize: 28, fontWeight: '800'},
});
