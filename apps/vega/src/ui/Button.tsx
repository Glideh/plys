import React, {useState} from 'react';
import {Pressable, StyleSheet, Text, type StyleProp, type ViewStyle} from 'react-native';
import {color} from './theme';

interface Props {
  label: string;
  onPress: () => void;
  accessibilityLabel?: string;
  autoFocus?: boolean;
  disabled?: boolean;
  primary?: boolean;
  style?: StyleProp<ViewStyle>;
  testID?: string;
}

/** Focus fills the button and draws a ring; it never changes its size, which would shift its neighbours. */
export const Button = ({label, onPress, accessibilityLabel, autoFocus, disabled, primary, style, testID}: Props) => {
  const [focused, setFocused] = useState(false);
  return (
    <Pressable
      accessibilityLabel={accessibilityLabel ?? label}
      accessibilityRole="button"
      accessibilityState={{disabled: !!disabled}}
      // A disabled button keeps the focus, which would otherwise jump elsewhere while a request runs.
      onPress={() => {
        if (!disabled) {
          onPress();
        }
      }}
      hasTVPreferredFocus={autoFocus}
      onFocus={() => setFocused(true)}
      onBlur={() => setFocused(false)}
      style={[
        styles.button,
        primary && styles.primary,
        focused && (primary ? styles.primaryFocused : styles.focused),
        disabled && styles.disabled,
        style,
      ]}
      testID={testID}>
      <Text numberOfLines={1} style={[styles.label, (primary || focused) && styles.labelDark]}>
        {label}
      </Text>
    </Pressable>
  );
};

const styles = StyleSheet.create({
  button: {
    alignItems: 'center',
    justifyContent: 'center',
    minHeight: 44,
    paddingHorizontal: 18,
    borderRadius: 8,
    borderWidth: 3,
    borderColor: 'transparent',
    backgroundColor: color.glass,
  },
  focused: {backgroundColor: color.text, borderColor: color.accent300},
  primary: {backgroundColor: color.accent500},
  primaryFocused: {backgroundColor: color.accent300, borderColor: '#FFF'},
  disabled: {opacity: 0.45},
  label: {color: color.text, fontSize: 16, fontWeight: '600'},
  labelDark: {color: color.surface950},
});
