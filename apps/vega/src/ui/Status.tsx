import React from 'react';
import {ActivityIndicator, StyleSheet, View} from 'react-native';
import type {ClientError} from '../data/errors';
import {errorMessage, t} from '../i18n';
import {Button} from './Button';
import {Text} from './Text';
import {color, GUTTER} from './theme';

export const Loading = () => (
  <View accessibilityLabel={t.loading} style={styles.center}>
    <ActivityIndicator color={color.accent400} />
  </View>
);

export const Failed = ({error, onRetry}: {error: ClientError; onRetry: () => void}) => (
  <View style={styles.center}>
    <Text style={styles.error}>{errorMessage(error)}</Text>
    <Button autoFocus icon="refresh" label={t.retry} onPress={onRetry} primary testID="retry" />
  </View>
);

/** A remark above the content, such as the paired servers that did not answer. */
export const Notice = ({text}: {text: string | null}) => (text ? <Text style={styles.notice}>{text}</Text> : null);

const styles = StyleSheet.create({
  center: {flex: 1, alignItems: 'center', justifyContent: 'center', gap: 20, padding: GUTTER},
  error: {color: color.error, fontSize: 16, textAlign: 'center'},
  notice: {paddingHorizontal: GUTTER, color: color.muted, fontSize: 13},
});
