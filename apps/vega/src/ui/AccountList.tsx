import React, {useEffect, useRef, useState} from 'react';
import {ScrollView, StyleSheet, View} from 'react-native';
import {toClientError, type ClientError} from '../data/errors';
import type {Account, PlysApi} from '../data/PlysApi';
import {errorMessage, fill, t} from '../i18n';
import {Avatar} from './Avatar';
import {Button} from './Button';
import {Focusable, type Target} from './focus';
import {Icon} from './Icon';
import {Text} from './Text';
import {color} from './theme';

interface Props {
  api: PlysApi;
  /** Why no account is in use, if something went wrong. */
  error?: ClientError | null;
  onAdd: () => void;
  /** The accounts, or the one in use, may have changed. */
  onChanged: () => void;
  /** The user picks the account already in use. */
  onCurrent?: () => void;
}

/**
 * The accounts of this device, each with its own sign-out: an account whose server is gone could not be opened to sign out
 * of it.
 */
export const AccountList = ({api, error: initialError = null, onAdd, onChanged, onCurrent}: Props) => {
  const {accounts} = api;
  const [error, setError] = useState(initialError);
  const [, setBusy] = useState(false);
  // Not the state, which a second press would find unchanged: a token sent twice ends the session.
  const working = useRef(false);
  const perform = async (action: () => Promise<void>) => {
    if (working.current) {
      return;
    }
    working.current = true;
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (caught) {
      setError(toClientError(caught));
    } finally {
      working.current = false;
      setBusy(false);
      onChanged();
    }
  };

  const preferred = Math.max(
    0,
    accounts.findIndex(({current}) => current),
  );
  const target = useRef<Target>(null);
  const count = useRef(accounts.length);
  useEffect(() => {
    // An account that leaves the list takes the focus with it.
    if (count.current !== accounts.length) {
      count.current = accounts.length;
      target.current?.requestTVFocus?.();
    }
  }, [accounts.length]);

  return (
    <>
      {error && (
        <Text accessibilityLiveRegion="polite" style={styles.error}>
          {errorMessage(error)}
        </Text>
      )}
      <ScrollView contentContainerStyle={styles.rows} showsVerticalScrollIndicator={false} style={styles.list}>
        {accounts.map((account, index) => (
          <View key={account.key} style={styles.row}>
            <AccountButton
              account={account}
              autoFocus={index === preferred}
              index={index}
              onPress={() => (account.current ? onCurrent?.() : perform(() => api.switchAccount(account)))}
              targetRef={index === preferred ? target : undefined}
            />
            <Button
              accessibilityLabel={fill(t.signOutOf, {name: account.name})}
              icon="logout"
              label={t.signOut}
              onPress={() => perform(() => api.logout(account))}
              testID={`account-sign-out-${index}`}
            />
          </View>
        ))}
      </ScrollView>
      <Button
        icon="personAdd"
        label={t.addAccount}
        onPress={() => !working.current && onAdd()}
        style={styles.add}
        testID="account-add"
      />
    </>
  );
};

interface AccountButtonProps {
  account: Account;
  autoFocus: boolean;
  index: number;
  onPress: () => void;
  targetRef?: React.RefObject<Target | null>;
}

const AccountButton = ({account, autoFocus, index, onPress, targetRef}: AccountButtonProps) => {
  const server = account.server.replace(/^https?:\/\//, '');
  return (
    <Focusable
      accessibilityLabel={[account.name, server, account.current && t.currentAccount].filter(Boolean).join(', ')}
      accessibilityRole="button"
      accessibilityState={{selected: account.current}}
      autoFocus={autoFocus}
      onPress={onPress}
      style={(focused) => [styles.account, focused && styles.accountFocused]}
      targetRef={targetRef}
      testID={`account-${index}`}>
      {(focused) => (
        <>
          <Avatar account={account} size={36} />
          <View style={styles.names}>
            <Text numberOfLines={1} style={[styles.name, focused && styles.dark]}>
              {account.name}
            </Text>
            <Text numberOfLines={1} style={[styles.server, focused && styles.dark]}>
              {server}
            </Text>
          </View>
          {account.current && <Icon color={focused ? color.surface950 : color.accent400} name="check" />}
        </>
      )}
    </Focusable>
  );
};

const styles = StyleSheet.create({
  error: {color: color.error, fontSize: 14},
  list: {flexGrow: 0, maxHeight: 300},
  rows: {gap: 10},
  row: {flexDirection: 'row', alignItems: 'center', gap: 12},
  account: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
    borderWidth: 3,
    borderColor: 'transparent',
    backgroundColor: color.glass,
  },
  accountFocused: {backgroundColor: color.text, borderColor: color.accent300},
  names: {flex: 1},
  name: {color: color.text, fontSize: 16, fontWeight: '600'},
  server: {color: color.subtle, fontSize: 12},
  dark: {color: color.surface950},
  add: {alignSelf: 'flex-start'},
});
