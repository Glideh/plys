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
      <ScrollView contentContainerStyle={styles.cards} horizontal showsHorizontalScrollIndicator={false} style={styles.list}>
        {accounts.map((account, index) => (
          <View key={account.key} style={styles.column}>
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
              small
              testID={`account-sign-out-${index}`}
            />
          </View>
        ))}
        <Focusable
          accessibilityLabel={t.addAccount}
          accessibilityRole="button"
          onPress={() => !working.current && onAdd()}
          style={(focused) => [styles.card, focused && styles.cardFocused]}
          testID="account-add">
          {(focused) => (
            <>
              <View style={[styles.add, focused && styles.addFocused]}>
                <Icon color={focused ? color.surface950 : color.text} name="personAdd" size={36} />
              </View>
              <Text numberOfLines={2} style={[styles.name, focused && styles.dark]}>
                {t.addAccount}
              </Text>
            </>
          )}
        </Focusable>
      </ScrollView>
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
      style={(focused) => [styles.card, focused && styles.cardFocused]}
      targetRef={targetRef}
      testID={`account-${index}`}>
      {(focused) => (
        <>
          <View>
            <Avatar account={account} size={AVATAR} style={account.current && styles.avatarCurrent} />
            {account.current && (
              <View style={styles.badge}>
                <Icon color={color.surface950} name="check" size={16} />
              </View>
            )}
          </View>
          <View style={styles.names}>
            <Text numberOfLines={1} style={[styles.name, focused && styles.dark]}>
              {account.name}
            </Text>
            <Text numberOfLines={1} style={[styles.server, focused && styles.dark]}>
              {server}
            </Text>
          </View>
        </>
      )}
    </Focusable>
  );
};

const AVATAR = 84;

const styles = StyleSheet.create({
  error: {color: color.error, fontSize: 14},
  list: {flexGrow: 0},
  cards: {gap: 16},
  column: {gap: 6},
  card: {
    width: 144,
    height: 162,
    alignItems: 'center',
    gap: 8,
    paddingHorizontal: 6,
    paddingTop: 13,
    borderRadius: 12,
    borderWidth: 3,
    borderColor: 'transparent',
    backgroundColor: color.glass,
  },
  cardFocused: {backgroundColor: color.text, borderColor: color.accent300},
  avatarCurrent: {borderWidth: 3, borderColor: color.accent400},
  badge: {
    position: 'absolute',
    right: 0,
    bottom: 0,
    padding: 4,
    borderRadius: 12,
    backgroundColor: color.accent400,
  },
  names: {alignSelf: 'stretch'},
  name: {color: color.text, fontSize: 16, fontWeight: '600', textAlign: 'center'},
  server: {color: color.subtle, fontSize: 12, textAlign: 'center'},
  dark: {color: color.surface950},
  add: {
    width: AVATAR,
    height: AVATAR,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: AVATAR / 2,
    backgroundColor: color.glass,
  },
  addFocused: {backgroundColor: 'transparent'},
});
