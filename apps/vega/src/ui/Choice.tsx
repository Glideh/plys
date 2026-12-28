import React from 'react';
import {StyleSheet, Text, View, type StyleProp, type ViewStyle} from 'react-native';
import {Focusable} from './focus';
import {color} from './theme';

interface Props {
  label: string;
  /** Left out for an action. */
  selected?: boolean;
  square?: boolean;
  onPress: () => void;
  testID: string;
  autoFocus?: boolean;
  style?: StyleProp<ViewStyle>;
}

/** An entry of a list of values. */
export const Choice = ({label, selected, square, onPress, testID, autoFocus, style}: Props) => (
  <Focusable
    accessibilityLabel={label}
    accessibilityRole={selected === undefined ? 'button' : square ? 'checkbox' : 'radio'}
    accessibilityState={{checked: selected}}
    autoFocus={autoFocus}
    onPress={onPress}
    style={(focused) => [styles.choice, focused && styles.choiceFocused, style]}
    testID={testID}>
    {(focused) => (
      <>
        {selected === undefined ? (
          <View style={[styles.play, focused && styles.playFocused]} />
        ) : (
          <View style={[styles.radio, square && styles.square, focused && styles.radioFocused]}>
            {selected && <View style={[styles.dot, square && styles.squareDot, focused && styles.dotFocused]} />}
          </View>
        )}
        <Text numberOfLines={1} style={[styles.label, focused && styles.labelFocused]}>
          {label}
        </Text>
      </>
    )}
  </Focusable>
);

const styles = StyleSheet.create({
  choice: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    height: 42,
    paddingHorizontal: 10,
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
  square: {borderRadius: 4},
  squareDot: {borderRadius: 1},
  play: {
    marginHorizontal: 3,
    borderTopWidth: 7,
    borderBottomWidth: 7,
    borderLeftWidth: 12,
    borderTopColor: 'transparent',
    borderBottomColor: 'transparent',
    borderLeftColor: color.muted,
  },
  playFocused: {borderLeftColor: color.surface950},
  dotFocused: {backgroundColor: color.surface950},
  label: {flex: 1, color: color.text, fontSize: 15, fontWeight: '600'},
  labelFocused: {color: color.surface950},
});
