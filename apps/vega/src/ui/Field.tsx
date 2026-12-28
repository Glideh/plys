import React, {useState} from 'react';
import {StyleSheet, TextInput, View, type TextInputProps} from 'react-native';
import {useFocusReport} from './focus';
import {Icon, type IconName} from './Icon';
import {fontOf, Text} from './Text';
import {color} from './theme';

interface Props extends TextInputProps {
  label: string;
  icon?: IconName;
}

export const Field = ({label, icon, style, ...input}: Props) => {
  const [focused, setFocused] = useState(false);
  const report = useFocusReport();
  return (
    <View style={style}>
      <Text style={[styles.label, focused && styles.labelFocused]}>{label}</Text>
      <View>
        <TextInput
          accessibilityLabel={label}
          autoCapitalize="none"
          autoCorrect={false}
          onBlur={() => setFocused(false)}
          onFocus={() => {
            setFocused(true);
            report();
          }}
          style={[styles.input, !!icon && styles.inputWithIcon, focused && styles.inputFocused]}
          {...input}
        />
        {icon && <Icon color={color.muted} name={icon} style={styles.icon} />}
      </View>
    </View>
  );
};

const styles = StyleSheet.create({
  label: {color: color.muted, fontSize: 13, marginBottom: 4},
  labelFocused: {color: color.accent300},
  input: {
    height: 44,
    paddingHorizontal: 12,
    paddingVertical: 0,
    textAlignVertical: 'center',
    borderRadius: 8,
    borderWidth: 3,
    borderColor: color.surface600,
    backgroundColor: color.surface800,
    color: color.textStrong,
    fontSize: 16,
    ...fontOf(),
  },
  inputWithIcon: {paddingLeft: 38},
  icon: {position: 'absolute', top: 12, left: 13},
  inputFocused: {borderColor: color.accent400},
});
