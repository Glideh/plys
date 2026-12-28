import React, {useState} from 'react';
import {StyleSheet, View} from 'react-native';
import type {ClientError} from '../data/errors';
import {addressUrl, editAddress, type ServerAddress} from '../data/serverAddress';
import {errorMessage, t} from '../i18n';
import {Button} from './Button';
import {Card} from './Card';
import {Field} from './Field';
import {Icon} from './Icon';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  server: ServerAddress;
  onServerChange: (server: ServerAddress) => void;
  busy: boolean;
  error: ClientError | null;
  onLogin: (username: string, password: string) => void;
  onPhoneLogin: () => void;
}

export const LoginScreen = ({server, onServerChange, busy, error, onLogin, onPhoneLogin}: Props) => {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const hasServer = addressUrl(server) !== '';
  return (
    <Card width={560}>
      <Text style={styles.title}>{t.signInTitle}</Text>
      {error && (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          {errorMessage(error)}
        </Text>
      )}
      <View style={styles.row}>
        <Button
          accessibilityLabel={t.scheme}
          disabled={busy}
          label={server.scheme}
          onPress={() => onServerChange({...server, scheme: server.scheme === 'https://' ? 'http://' : 'https://'})}
          testID="scheme"
        />
        <Field
          autoFocus
          editable={!busy}
          keyboardType="url"
          label={t.server}
          onChangeText={(value) => onServerChange(editAddress(server, value))}
          style={styles.grow}
          testID="server"
          value={server.address}
        />
      </View>
      <Field editable={!busy} label={t.username} onChangeText={setUsername} testID="username" value={username} />
      <Field
        editable={!busy}
        label={t.password}
        onChangeText={setPassword}
        secureTextEntry
        testID="password"
        value={password}
      />
      <View style={styles.warning}>
        <Icon color={color.subtle} name="lock" size={16} />
        <Text style={styles.hint}>{t.httpWarning}</Text>
      </View>
      <View style={styles.actions}>
        <Button
          disabled={busy || !hasServer}
          icon="qrCode"
          label={t.phone}
          onPress={onPhoneLogin}
          style={styles.action}
          testID="phone"
        />
        <Button
          disabled={busy || !hasServer || !username.trim() || !password}
          label={t.signIn}
          onPress={() => {
            onLogin(username.trim(), password);
            setPassword('');
          }}
          primary
          style={styles.action}
          testID="sign-in"
        />
      </View>
    </Card>
  );
};

const styles = StyleSheet.create({
  title: {color: color.muted, fontSize: 16},
  error: {color: color.error, fontSize: 14},
  row: {flexDirection: 'row', alignItems: 'flex-end', gap: 12},
  grow: {flex: 1},
  warning: {flexDirection: 'row', alignItems: 'center', gap: 8},
  hint: {color: color.subtle, fontSize: 12},
  actions: {flexDirection: 'row', justifyContent: 'flex-end', gap: 12},
  action: {minWidth: 140},
});
