import React from 'react';
import {Image, StyleSheet, View, type StyleProp, type ViewStyle} from 'react-native';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  size?: number;
  showName?: boolean;
  style?: StyleProp<ViewStyle>;
}

/** The brand mark and name. */
export const Brand = ({size = 40, showName = true, style}: Props) => (
  <View style={[styles.brand, style]}>
    <Image source={require('../images/brand_mark.png')} style={{width: size, height: size}} />
    {showName && <Text style={styles.name}>Plys</Text>}
  </View>
);

const styles = StyleSheet.create({
  brand: {flexDirection: 'row', alignItems: 'center', gap: 12},
  name: {color: color.textStrong, fontSize: 24, fontWeight: '800'},
});
