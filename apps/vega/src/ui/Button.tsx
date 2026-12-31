import React from 'react';
import {StyleSheet, type StyleProp, type ViewStyle} from 'react-native';
import {Focusable, type Target} from './focus';
import {Icon, type IconName} from './Icon';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  label: string;
  onPress: () => void;
  accessibilityLabel?: string;
  autoFocus?: boolean;
  disabled?: boolean;
  icon?: IconName;
  primary?: boolean;
  /** Marks the current one of several choices. */
  selected?: boolean;
  /** The secondary action of a card, below it: quiet until it takes the focus. */
  small?: boolean;
  style?: StyleProp<ViewStyle>;
  /** Receives the element, to move the focus to it. */
  targetRef?: React.RefObject<Target | null>;
  testID?: string;
}

/** Focus fills the button and draws a ring; it never changes its size, which would shift its neighbours. */
export const Button = ({
  label,
  onPress,
  accessibilityLabel,
  autoFocus,
  disabled,
  icon,
  primary,
  selected,
  small,
  style,
  targetRef,
  testID,
}: Props) => {
  const mark = selected ? 'check' : icon;
  return (
    <Focusable
      accessibilityLabel={accessibilityLabel ?? label}
      accessibilityRole="button"
      accessibilityState={{disabled: !!disabled, selected}}
      autoFocus={autoFocus}
      // A disabled button keeps the focus, which would otherwise jump elsewhere while a request runs.
      onPress={() => {
        if (!disabled) {
          onPress();
        }
      }}
      style={(focused) => [
        styles.button,
        primary && styles.primary,
        small && styles.small,
        focused && (primary ? styles.primaryFocused : styles.focused),
        disabled && styles.disabled,
        style,
      ]}
      targetRef={targetRef}
      testID={testID}>
      {(focused) => (
        <>
          {mark && <Icon color={primary || focused ? color.surface950 : color.text} name={mark} size={small ? 16 : undefined} />}
          <Text numberOfLines={1} style={[styles.label, small && styles.labelSmall, (primary || focused) && styles.labelDark]}>
            {label}
          </Text>
        </>
      )}
    </Focusable>
  );
};

const styles = StyleSheet.create({
  button: {
    flexDirection: 'row',
    gap: 8,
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
  small: {minHeight: 36, paddingHorizontal: 6, backgroundColor: 'transparent'},
  primaryFocused: {backgroundColor: color.accent300, borderColor: '#FFF'},
  disabled: {opacity: 0.45},
  label: {flexShrink: 1, color: color.text, fontSize: 16, fontWeight: '600'},
  labelSmall: {fontSize: 13},
  labelDark: {color: color.surface950},
});
