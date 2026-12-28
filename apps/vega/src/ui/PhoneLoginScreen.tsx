import React, {useEffect} from 'react';
import {ActivityIndicator, BackHandler, StyleSheet, View} from 'react-native';
import type {DeviceLogin} from '../data/models';
import {fill, t} from '../i18n';
import {Button} from './Button';
import {Card} from './Card';
import {QrCode} from './QrCode';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  login: DeviceLogin;
  onCancel: () => void;
}

export const PhoneLoginScreen = ({login, onCancel}: Props) => {
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      onCancel();
      return true;
    });
    return () => subscription.remove();
  }, [onCancel]);
  return (
    <Card width={820}>
      <Text style={styles.title}>{t.phoneTitle}</Text>
      <View style={styles.row}>
        <QrCode label={t.phoneQr} maxSize={260} value={login.verificationUrl} />
        <View style={styles.texts}>
          <Text style={styles.scan}>{t.phoneScan}</Text>
          <Text style={styles.manual}>{fill(t.phoneManual, {url: login.manualUrl})}</Text>
          <Text style={styles.code}>{login.userCode}</Text>
          <View style={styles.waiting}>
            <ActivityIndicator color={color.accent400} size="small" />
            <Text style={styles.manual}>{t.phoneWaiting}</Text>
          </View>
        </View>
      </View>
      <Button
        autoFocus
        icon="password"
        label={t.phoneBack}
        onPress={onCancel}
        style={styles.back}
        testID="phone-back"
      />
    </Card>
  );
};

const styles = StyleSheet.create({
  title: {color: color.textStrong, fontSize: 22, fontWeight: '600'},
  row: {flexDirection: 'row', alignItems: 'center', gap: 32},
  texts: {flex: 1, gap: 14},
  scan: {color: color.text, fontSize: 16},
  manual: {color: color.muted, fontSize: 14},
  code: {color: color.textStrong, fontSize: 34, letterSpacing: 4},
  waiting: {flexDirection: 'row', alignItems: 'center', gap: 10},
  back: {alignSelf: 'flex-start'},
});
