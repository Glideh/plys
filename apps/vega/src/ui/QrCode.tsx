import qrcode from 'qrcode-generator';
import React, {useMemo} from 'react';
import {StyleSheet, View} from 'react-native';

/** Horizontal runs of dark modules, `[row, column, length]`: far fewer views than one per module. */
export function qrRuns(value: string): {size: number; runs: [number, number, number][]} {
  const code = qrcode(0, 'M');
  code.addData(value);
  code.make();
  const size = code.getModuleCount();
  const runs: [number, number, number][] = [];
  for (let row = 0; row < size; row++) {
    for (let column = 0; column < size; column++) {
      const from = column;
      while (column < size && code.isDark(row, column)) {
        column++;
      }
      if (column > from) {
        runs.push([row, from, column - from]);
      }
    }
  }
  return {size, runs};
}

/** Scanners need four light modules around the code. */
const QUIET = 4;

interface Props {
  value: string;
  label: string;
  maxSize: number;
}

export const QrCode = ({value, label, maxSize}: Props) => {
  const {size, runs} = useMemo(() => qrRuns(value), [value]);
  // A whole number of points per module: fractions leave light lines between the rows.
  const module = Math.max(1, Math.floor(maxSize / (size + 2 * QUIET)));
  const side = module * (size + 2 * QUIET);
  return (
    <View
      accessible
      accessibilityLabel={label}
      accessibilityRole="image"
      style={[styles.code, {width: side, height: side}]}>
      {runs.map(([row, column, length]) => (
        <View
          key={`${row}-${column}`}
          style={[
            styles.dark,
            {top: (row + QUIET) * module, left: (column + QUIET) * module, width: length * module, height: module},
          ]}
        />
      ))}
    </View>
  );
};

const styles = StyleSheet.create({
  code: {backgroundColor: '#FFF', borderRadius: 8},
  dark: {position: 'absolute', backgroundColor: '#000'},
});
