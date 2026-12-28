import React, {useState} from 'react';
import {ScrollView, StyleSheet, View} from 'react-native';
import {
  hasRuntime,
  PICKED,
  validFilters,
  withFilter,
  type CatalogFilters,
  type FilterKey,
  type FilterNumber,
  type FilterOption,
} from '../data/filters';
import type {CatalogKind} from '../data/models';
import {fill, t} from '../i18n';
import {Button} from './Button';
import {Field} from './Field';
import {filterLabel} from './filterLabels';
import {Focusable} from './focus';
import {useNavigation} from './navigation';
import {Text} from './Text';
import {color, GUTTER} from './theme';

interface Props {
  kind: CatalogKind;
  filters: CatalogFilters;
  onApply: (filters: CatalogFilters) => void;
}

/** The criteria of a catalog. Nothing changes there until they are applied: Back drops them. */
export const FiltersScreen = ({kind, filters, onApply}: Props) => {
  const {open, back} = useNavigation();
  const [draft, setDraft] = useState(filters);
  const [invalid, setInvalid] = useState(false);
  const set = (key: FilterKey, option: FilterOption | null) => {
    setDraft((known) => withFilter(known, key, option));
    setInvalid(false);
  };
  const number = (key: FilterNumber, label: string) => (
    <Field
      accessibilityLabel={filterLabel(key, kind)}
      key={key}
      keyboardType="number-pad"
      label={label}
      maxLength={9}
      onChangeText={(text) => {
        const digits = text.replace(/\D/g, '');
        set(key, digits ? {id: digits, label: digits} : null);
      }}
      style={styles.field}
      testID={`filter-${key}`}
      value={draft[key]?.label ?? ''}
    />
  );
  return (
    <ScrollView contentContainerStyle={styles.screen} showsVerticalScrollIndicator={false}>
      <View style={styles.header}>
        <Text accessibilityRole="header" style={styles.title}>
          {`${t[kind]} · ${t.filtersTitle}`}
        </Text>
        <Button
          icon="close"
          label={t.reset}
          onPress={() => {
            setDraft({});
            setInvalid(false);
          }}
          style={styles.reset}
          testID="reset"
        />
      </View>
      <View style={styles.grid}>
        {PICKED.map((key, index) => (
          <Criterion
            autoFocus={index === 0}
            key={key}
            label={filterLabel(key, kind)}
            onPress={() =>
              open({name: 'filterPicker', kind, criterion: key, filters: draft, onPick: (option) => set(key, option)})
            }
            testID={`filter-${key}`}
            value={draft[key]?.label}
          />
        ))}
      </View>
      <View style={styles.groups}>
        <Group title={t.year}>
          {number('yearMin', t.from)}
          {number('yearMax', t.to)}
        </Group>
        {hasRuntime(kind) && (
          <Group title={t.runtime}>
            {number('runtimeMin', t.minimum)}
            {number('runtimeMax', t.maximum)}
          </Group>
        )}
        <Group title={t.votesMin}>{number('votesMin', t.minimum)}</Group>
      </View>
      {invalid && <Text style={styles.error}>{t.invalidFilters}</Text>}
      {/* As wide as the page: Down leads there from every field. */}
      <Button
        icon="check"
        label={t.apply}
        onPress={() => {
          if (validFilters(draft)) {
            onApply(draft);
            back();
          } else {
            setInvalid(true);
          }
        }}
        primary
        testID="apply"
      />
    </ScrollView>
  );
};

const Group = ({title, children}: React.PropsWithChildren<{title: string}>) => (
  <View style={styles.group}>
    <Text style={styles.groupTitle}>{title}</Text>
    <View style={styles.fields}>{children}</View>
  </View>
);

interface CriterionProps {
  label: string;
  value?: string;
  onPress: () => void;
  testID: string;
  autoFocus: boolean;
}

const Criterion = ({label, value, onPress, testID, autoFocus}: CriterionProps) => (
  <Focusable
    accessibilityLabel={value ? fill(t.filterValue, {name: label, value}) : label}
    accessibilityRole="button"
    autoFocus={autoFocus}
    onPress={onPress}
    style={(focused) => [styles.criterion, focused && styles.criterionFocused]}
    testID={testID}>
    {(focused) => (
      <>
        <Text numberOfLines={1} style={[styles.label, focused && styles.labelFocused]}>
          {label}
        </Text>
        <Text numberOfLines={1} style={[styles.value, !value && styles.any, focused && styles.labelFocused]}>
          {value ?? t.anyValue}
        </Text>
      </>
    )}
  </Focusable>
);

const styles = StyleSheet.create({
  screen: {gap: 18, paddingHorizontal: GUTTER, paddingTop: 20, paddingBottom: 28},
  header: {flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between'},
  reset: {minHeight: 36, paddingHorizontal: 12},
  title: {color: color.textStrong, fontSize: 24, fontWeight: '700'},
  grid: {flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'space-between', rowGap: 8},
  criterion: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    width: '49.2%',
    height: 44,
    paddingHorizontal: 12,
    borderRadius: 8,
    borderWidth: 3,
    borderColor: 'transparent',
    backgroundColor: color.glass,
  },
  criterionFocused: {backgroundColor: color.text, borderColor: color.accent300},
  label: {color: color.text, fontSize: 15, fontWeight: '600'},
  value: {flex: 1, color: color.accent400, fontSize: 15, fontWeight: '600', textAlign: 'right'},
  any: {color: color.muted, fontWeight: '400'},
  labelFocused: {color: color.surface950},
  groups: {flexDirection: 'row', gap: 24},
  group: {flexShrink: 1, gap: 6},
  groupTitle: {color: color.textStrong, fontSize: 15, fontWeight: '700'},
  fields: {flexDirection: 'row', gap: 12},
  field: {width: 120},
  error: {color: color.error, fontSize: 14},
});
