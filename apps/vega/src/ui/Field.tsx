import React, {useState} from 'react';
import {StyleSheet, Text, TextInput, View, type TextInputProps} from 'react-native';
import {useFocusReport} from './focus';
import {color} from './theme';

interface Props extends TextInputProps {
  label: string;
}

export const Field = ({label, style, ...input}: Props) => {
  const [focused, setFocused] = useState(false);
  const report = useFocusReport();
  return (
    <View style={style}>
      <Text style={[styles.label, focused && styles.labelFocused]}>{label}</Text>
      <TextInput
        accessibilityLabel={label}
        autoCapitalize="none"
        autoCorrect={false}
        onBlur={() => setFocused(false)}
        onFocus={() => {
          setFocused(true);
          report();
        }}
        style={[styles.input, focused && styles.inputFocused]}
        {...input}
      />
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
  },
  inputFocused: {borderColor: color.accent400},
});
