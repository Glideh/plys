import React, {useCallback, useEffect, useReducer, useState} from 'react';
import {BackHandler, Image, StyleSheet, View} from 'react-native';
import {toClientError, type ClientError, type Failure} from './data/errors';
import type {DeviceLogin, User} from './data/models';
import {PlysApi} from './data/PlysApi';
import {addressUrl, editAddress, type ServerAddress} from './data/serverAddress';
import {errorMessage, t} from './i18n';
import {AccountList} from './ui/AccountList';
import {Browser} from './ui/Browser';
import {Button} from './ui/Button';
import {Card} from './ui/Card';
import {LoginScreen} from './ui/LoginScreen';
import {PhoneLoginScreen} from './ui/PhoneLoginScreen';
import {SplashScreen} from './ui/SplashScreen';
import {Text} from './ui/Text';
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
  /** The sign-in form for one more account: the one in use stays open meanwhile. */
  const [adding, setAdding] = useState(false);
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

  // The accounts are read from `api`, whatever changed them.
  const [, refresh] = useReducer((count: number) => count + 1, 0);
  const accountsChanged = useCallback(() => {
    setUser(api.user);
    if (api.user) {
      setSaved('done');
      setServer((current) => editAddress(current, api.server));
    }
    refresh();
  }, [api]);
  const signedIn = useCallback(() => {
    setPhoneLogin(null);
    setAdding(false);
    accountsChanged();
  }, [accountsChanged]);
  const addAccount = useCallback(() => {
    setError(null);
    setAdding(true);
  }, []);
  useEffect(() => {
    if (!adding || phoneLogin) {
      return;
    }
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      setError(null);
      setAdding(false);
      return true;
    });
    return () => subscription.remove();
  }, [adding, phoneLogin]);
  const phoneFailed = useCallback((failure: ClientError) => {
    setPhoneLogin(null);
    setError(failure);
  }, []);
  const sessionLost = useCallback(
    (failure: ClientError) => {
      if (api.user) {
        // A late answer to an account left meanwhile.
        return;
      }
      setError(failure);
      setUser(null);
      setServer((current) => editAddress(current, api.server));
    },
    [api],
  );
  const cancelPhone = useCallback(() => setPhoneLogin(null), []);
  usePhoneLogin(api, phoneLogin, signedIn, phoneFailed);

  const loginScreen = () => (
    <LoginScreen
      busy={busy}
      error={error}
      onLogin={(username, password) =>
        perform(async () => {
          await api.login(addressUrl(server), username, password);
          signedIn();
        })
      }
      onPhoneLogin={() => perform(async () => setPhoneLogin(await api.startDeviceLogin(addressUrl(server))))}
      onServerChange={setServer}
      server={server}
    />
  );
  const content = () => {
    if (saved === 'restoring') {
      return null;
    }
    if (phoneLogin) {
      return <PhoneLoginScreen login={phoneLogin} onCancel={cancelPhone} />;
    }
    if (adding) {
      return loginScreen();
    }
    // With other accounts, the list offers to try again as well as to open another one.
    if (saved === 'failed' && api.accounts.length < 2) {
      return (
        <Card width={560}>
          {error && <Text style={styles.error}>{errorMessage(error)}</Text>}
          <Button autoFocus icon="refresh" label={t.retry} onPress={restore} primary testID="retry" />
          <Button
            icon="logout"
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
          key={`${api.server} ${user.id}`}
          onAccountsChanged={accountsChanged}
          onAddAccount={addAccount}
          onSessionLost={sessionLost}
          onSignOut={() => perform(() => api.logout())}
        />
      );
    }
    if (api.accounts.length) {
      return (
        <Card width={api.accounts.length > 2 ? 720 : 560}>
          <Text style={styles.title}>{t.chooseAccount}</Text>
          <AccountList api={api} error={error} onAdd={addAccount} onChanged={accountsChanged} />
        </Card>
      );
    }
    return loginScreen();
  };
  return (
    <View style={styles.app}>
      <Image fadeDuration={0} source={require('./images/background.png')} style={styles.background} />
      {content()}
      <SplashScreen visible={saved === 'restoring'} />
    </View>
  );
};

const styles = StyleSheet.create({
  app: {flex: 1, backgroundColor: color.surface950},
  /** Behind every screen: they have no background of their own. */
  background: {...StyleSheet.absoluteFillObject, width: '100%', height: '100%'},
  title: {color: color.muted, fontSize: 16},
  error: {color: color.error, fontSize: 16},
});
