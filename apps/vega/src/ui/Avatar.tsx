import React, {useState} from 'react';
import {Image, StyleSheet, View, type StyleProp, type ViewStyle} from 'react-native';
import type {Account} from '../data/PlysApi';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  account: Account;
  size: number;
  style?: StyleProp<ViewStyle>;
}

/** The picture of a user, or their initial without one. The label beside it says the name. */
export const Avatar = ({account: {avatar, name}, size, style}: Props) => {
  const [broken, setBroken] = useState<string | null>(null);
  const round = {width: size, height: size, borderRadius: size / 2};
  return (
    <View accessible={false} style={[styles.avatar, round, style]}>
      {avatar && broken !== avatar ? (
        <Image onError={() => setBroken(avatar)} source={{uri: avatar}} style={round} testID="avatar-image" />
      ) : (
        <Text style={[styles.initial, {fontSize: size * 0.45}]}>{name.trim().slice(0, 1).toUpperCase() || '?'}</Text>
      )}
    </View>
  );
};

const styles = StyleSheet.create({
  avatar: {alignItems: 'center', justifyContent: 'center', overflow: 'hidden', backgroundColor: color.surface600},
  initial: {color: color.textStrong, fontWeight: '600'},
});
