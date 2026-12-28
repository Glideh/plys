import React, {useCallback, useEffect, useState} from 'react';
import {StyleSheet, Text} from 'react-native';
import {toClientError, type ClientError, type Failure} from './data/errors';
import type {DeviceLogin, User} from './data/models';
import {PlysApi} from './data/PlysApi';
import {addressUrl, editAddress, type ServerAddress} from './data/serverAddress';
import {errorMessage, t} from './i18n';
import {Browser} from './ui/Browser';
import {Button} from './ui/Button';
import {Card} from './ui/Card';
import {LoginScreen} from './ui/LoginScreen';
import {PhoneLoginScreen} from './ui/PhoneLoginScreen';
import {color} from './ui/theme';
import {usePhoneLogin} from './ui/usePhoneLogin';

/** The saved session is gone or unreadable: only a new sign-in helps. Any other failure may pass. */
const NEEDS_SIGN_IN: Failure[] = ['session', 'storage', 'url'];

export const App = ({api}: {api: PlysApi}) => {
  /** `failed` keeps a saved session that the server could not confirm yet. */
  const [saved, setSaved] = useState<'restoring' | 'failed' | 'done'>('restoring');
  const [user, setUser] = useState<User | null>(api.user);
  const [server, setServer] = useState<ServerAddress>({scheme: 'https://', address: ''});
  const [phoneLogin, setPhoneLogin] = useState<(DeviceLogin & {server: string}) | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ClientError | null>(null);

  const perform = async (action: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (caught) {
      setError(toClientError(caught));
    } finally {
      // The session may have closed even though the action failed.
      setUser(api.user);
      setBusy(false);
    }
  };

  const restore = useCallback(async () => {
    setSaved('restoring');
    setError(null);
    let next: 'failed' | 'done' = 'done';
    try {
      await api.restore();
    } catch (caught) {
      const failure = toClientError(caught);
      setError(failure);
      next = NEEDS_SIGN_IN.includes(failure.failure) ? 'done' : 'failed';
    }
    if (api.server) {
      setServer((current) => editAddress(current, api.server));
    }
    setUser(api.user);
    setSaved(next);
  }, [api]);
  useEffect(() => {
    restore();
  }, [restore]);

  const signedIn = useCallback(() => {
    setPhoneLogin(null);
    setUser(api.user);
  }, [api]);
  const phoneFailed = useCallback((failure: ClientError) => {
    setPhoneLogin(null);
    setError(failure);
  }, []);
  const sessionLost = useCallback(
    (failure: ClientError) => {
      setError(failure);
      setUser(api.user);
      setServer((current) => editAddress(current, api.server));
    },
    [api],
  );
  const cancelPhone = useCallback(() => setPhoneLogin(null), []);
  usePhoneLogin(api, phoneLogin, signedIn, phoneFailed);

  if (saved === 'restoring') {
    return (
      <Card width={560}>
        <Text style={styles.name}>{t.loading}</Text>
      </Card>
    );
  }
  if (saved === 'failed') {
    return (
      <Card width={560}>
        {error && <Text style={styles.error}>{errorMessage(error)}</Text>}
        <Button autoFocus label={t.retry} onPress={restore} primary testID="retry" />
        <Button
          label={t.signOut}
          onPress={() =>
            perform(async () => {
              await api.logout();
              setSaved('done');
            })
          }
          testID="sign-out"
        />
      </Card>
    );
  }
  if (user) {
    return (
      <Browser
        api={api}
        // The key drops the screens of the previous account.
        key={user.id}
        onSessionLost={sessionLost}
        onSignOut={() => perform(() => api.logout())}
      />
    );
  }
  if (phoneLogin) {
    return <PhoneLoginScreen login={phoneLogin} onCancel={cancelPhone} />;
  }
  return (
    <LoginScreen
      busy={busy}
      error={error}
      onLogin={(username, password) => perform(() => api.login(addressUrl(server), username, password))}
      onPhoneLogin={() => perform(async () => setPhoneLogin(await api.startDeviceLogin(addressUrl(server))))}
      onServerChange={setServer}
      server={server}
    />
  );
};

const styles = StyleSheet.create({
  name: {color: color.text, fontSize: 18},
  error: {color: color.error, fontSize: 16},
});
