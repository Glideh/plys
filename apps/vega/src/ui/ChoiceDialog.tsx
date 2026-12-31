import {TVFocusGuideView} from '@amazon-devices/react-native-kepler';
import React, {useEffect} from 'react';
import {BackHandler, ScrollView, StyleSheet, View} from 'react-native';
import {t} from '../i18n';
import {Button} from './Button';
import {Choice} from './Choice';
import {ScreenHost} from './focus';
import {Text} from './Text';
import {color} from './theme';

export interface Option {
  /** Also the test id. */
  id: string;
  label: string;
  selected: boolean;
  onPress: () => void;
}

export interface Choices {
  title: string;
  options: Option[];
}

interface Props extends Choices {
  onClose: () => void;
}

/**
 * A list of values over the page, closed by a choice or by Back. It keeps the focus: its own `ScreenHost` leaves the page
 * under it the memory of the element focused last.
 */
export const ChoiceDialog = ({title, options, onClose}: Props) => {
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      onClose();
      return true;
    });
    return () => subscription.remove();
  }, [onClose]);
  const current = Math.max(
    0,
    options.findIndex((option) => option.selected),
  );
  return (
    <View style={styles.shade} testID="choices">
      <ScreenHost visible>
        <TVFocusGuideView style={styles.center} trapFocusDown trapFocusLeft trapFocusRight trapFocusUp>
          <View style={styles.panel}>
            <Text accessibilityRole="header" style={styles.title}>
              {title}
            </Text>
            <ScrollView contentContainerStyle={styles.list} showsVerticalScrollIndicator={false} style={styles.scroll}>
              {options.map(({id, label, selected, onPress}, index) => (
                <Choice
                  autoFocus={index === current}
                  key={id}
                  label={label}
                  onPress={() => {
                    onClose();
                    if (!selected) {
                      onPress();
                    }
                  }}
                  selected={selected}
                  testID={id}
                />
              ))}
            </ScrollView>
            <Button icon="back" label={t.back} onPress={onClose} style={styles.back} testID="choices-back" />
          </View>
        </TVFocusGuideView>
      </ScreenHost>
    </View>
  );
};

const styles = StyleSheet.create({
  shade: {...StyleSheet.absoluteFillObject, backgroundColor: 'rgba(0, 0, 0, 0.65)'},
  center: {flex: 1, alignItems: 'center', justifyContent: 'center'},
  panel: {
    gap: 12,
    width: 460,
    maxHeight: 440,
    padding: 22,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: color.hairline,
    backgroundColor: color.surface900,
  },
  title: {color: color.textStrong, fontSize: 22, fontWeight: '700'},
  scroll: {flexGrow: 0, flexShrink: 1},
  list: {gap: 4},
  back: {alignSelf: 'flex-start'},
});
