import {useTVEventHandler, type HWEvent} from '@amazon-devices/react-native-kepler';
import React, {useCallback, useEffect, useImperativeHandle, useRef, useState} from 'react';
import {Animated, BackHandler, StyleSheet, View} from 'react-native';
import type {Account} from '../data/PlysApi';
import {fill, t} from '../i18n';
import {Avatar} from './Avatar';
import {Brand} from './Brand';
import {Focusable, type Target} from './focus';
import {Icon, type IconName} from './Icon';
import type {Screen} from './navigation';
import {Text} from './Text';
import {color} from './theme';

/** Width of the folded menu: the screens start after it. */
export const MENU_WIDTH = 52;
const UNFOLDED_WIDTH = 208;
const PADDING = 6;
const UNFOLD_MS = 160;
/** The key and the focus it moves are told apart, in any order. */
const KEY_DELAY_MS = 500;

const SECTIONS: {id: string; icon: IconName; label: string; screen: Screen}[] = [
  {id: 'home', icon: 'home', label: t.home, screen: {name: 'home'}},
  {id: 'search', icon: 'search', label: t.search, screen: {name: 'search'}},
  {id: 'movies', icon: 'movie', label: t.movies, screen: {name: 'catalog', kind: 'movies'}},
  {id: 'series', icon: 'tv', label: t.series, screen: {name: 'catalog', kind: 'series'}},
  {id: 'other', icon: 'videoLibrary', label: t.other, screen: {name: 'catalog', kind: 'other'}},
  {id: 'watchlist', icon: 'favoriteBorder', label: t.watchlist, screen: {name: 'watchlist'}},
];

export interface MenuHandle {
  /** The focus has moved to a screen. Tells whether it was in the menu. */
  leave: () => boolean;
}

interface Props {
  ref: React.Ref<MenuHandle>;
  /** Id of the current section. */
  section: string;
  /** The account in use. */
  account?: Account;
  onOpen: (screen: Screen) => void;
  onSignOut: () => void;
  /** Gives the focus back to the screen. */
  onClose: () => void;
}

/**
 * A column of icons that unfolds over the screen, with its labels, while the user is in it. It is not mounted during
 * playback.
 */
export const Menu = ({ref, section, account, onOpen, onSignOut, onClose}: Props) => {
  const inside = useRef(false);
  const lastKey = useRef(0);
  const [unfolded, setUnfolded] = useState(false);
  const currentItem = useRef<Target>(null);

  // The system also gives it the focus on its own, when the focused element of a screen goes away: only a key opens it.
  useTVEventHandler(({eventType, eventKeyAction}: HWEvent) => {
    if (eventKeyAction === 1 || !['left', 'up', 'down'].includes(eventType)) {
      return;
    }
    if (inside.current) {
      setUnfolded(true);
    } else if (eventType === 'left') {
      lastKey.current = Date.now();
    }
  });
  const enter = useCallback(() => {
    if (inside.current) {
      return;
    }
    inside.current = true;
    if (Date.now() - lastKey.current < KEY_DELAY_MS) {
      setUnfolded(true);
    }
    // The remote enters at the height it comes from, which may be the sign-out button: go to the current section.
    currentItem.current?.requestTVFocus?.();
  }, []);
  useImperativeHandle(
    ref,
    () => ({
      leave: () => {
        const left = inside.current;
        inside.current = false;
        setUnfolded(false);
        return left;
      },
    }),
    [],
  );
  useEffect(() => {
    if (!unfolded) {
      return;
    }
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      setUnfolded(false);
      onClose();
      return true;
    });
    return () => subscription.remove();
  }, [unfolded, onClose]);

  const progress = useRef(new Animated.Value(0)).current;
  useEffect(() => {
    const animation = Animated.timing(progress, {
      toValue: unfolded ? 1 : 0,
      duration: UNFOLD_MS,
      useNativeDriver: true,
    });
    animation.start();
    return () => animation.stop();
  }, [progress, unfolded]);
  const offset = progress.interpolate({inputRange: [0, 1], outputRange: [MENU_WIDTH - UNFOLDED_WIDTH, 0]});

  const choose = (screen: Screen) => {
    setUnfolded(false);
    onOpen(screen);
  };
  return (
    <>
      <Animated.View pointerEvents="none" style={[styles.shade, {opacity: progress}]} />
      <View accessibilityRole="menu" style={styles.menu}>
        <Animated.View pointerEvents="none" style={[styles.panel, {transform: [{translateX: offset}]}]} />
        <Brand showName={unfolded} size={32} style={styles.brand} />
        {SECTIONS.map(({id, icon, label, screen}) => (
          <MenuItem
            current={id === section}
            icon={icon}
            id={`menu-${id}`}
            key={id}
            label={label}
            onFocus={enter}
            onPress={() => choose(screen)}
            targetRef={id === section ? currentItem : undefined}
            unfolded={unfolded}
          />
        ))}
        <View style={styles.spacer} />
        {account && (
          <MenuItem
            accessibilityLabel={fill(t.accountMenu, {name: account.name})}
            current={section === 'accounts'}
            id="menu-accounts"
            image={
              <Avatar
                account={account}
                size={26}
                style={[styles.avatar, section === 'accounts' && styles.avatarCurrent]}
              />
            }
            label={account.name}
            onFocus={enter}
            onPress={() => choose({name: 'accounts'})}
            opensMenu
            targetRef={section === 'accounts' ? currentItem : undefined}
            unfolded={unfolded}
          />
        )}
        <MenuItem
          icon="logout"
          id="sign-out"
          label={t.signOut}
          onFocus={enter}
          onPress={onSignOut}
          unfolded={unfolded}
        />
      </View>
    </>
  );
};

interface MenuItemProps {
  id: string;
  icon?: IconName;
  /** In place of the icon. */
  image?: React.ReactElement;
  label: string;
  /** The label unless told otherwise. */
  accessibilityLabel?: string;
  /** Draws an arrow: the entry leads to more choices. */
  opensMenu?: boolean;
  unfolded: boolean;
  onPress: () => void;
  onFocus: () => void;
  current?: boolean;
  targetRef?: React.RefObject<Target | null>;
}

/** It keeps the width of the folded menu, and draws over it: the remote finds the screen on its right either way. */
const MenuItem = ({
  id,
  icon,
  image,
  label,
  accessibilityLabel = label,
  opensMenu,
  unfolded,
  onPress,
  onFocus,
  current,
  targetRef,
}: MenuItemProps) => (
  <Focusable
    accessibilityLabel={accessibilityLabel}
    accessibilityRole="menuitem"
    accessibilityState={{selected: !!current}}
    onFocus={onFocus}
    onPress={onPress}
    style={styles.item}
    targetRef={targetRef}
    testID={id}>
    {(focused) => (
      <View style={[styles.face, unfolded && styles.faceUnfolded, focused && styles.faceFocused]}>
        {image}
        {icon && <Icon color={focused ? color.surface950 : current ? color.accent400 : color.text} name={icon} />}
        {unfolded && (
          <Text
            numberOfLines={1}
            style={[styles.label, current && styles.labelCurrent, focused && styles.labelFocused]}>
            {label}
          </Text>
        )}
        {unfolded && opensMenu && <Icon color={focused ? color.surface950 : color.text} name="chevronRight" />}
      </View>
    )}
  </Focusable>
);

const ITEM_WIDTH = MENU_WIDTH - 2 * PADDING;

const styles = StyleSheet.create({
  shade: {...StyleSheet.absoluteFillObject, backgroundColor: 'rgba(16, 20, 27, 0.6)'},
  menu: {
    position: 'absolute',
    top: 0,
    bottom: 0,
    left: 0,
    width: MENU_WIDTH,
    gap: 6,
    paddingHorizontal: PADDING,
    paddingVertical: 20,
  },
  panel: {
    position: 'absolute',
    top: 0,
    bottom: 0,
    left: 0,
    width: UNFOLDED_WIDTH,
    backgroundColor: color.surface950,
  },
  brand: {width: UNFOLDED_WIDTH, marginBottom: 14, paddingLeft: 4},
  spacer: {flex: 1},
  /** Wider than an icon, it keeps its place. */
  avatar: {margin: -3},
  avatarCurrent: {borderWidth: 2, borderColor: color.accent400},
  item: {width: ITEM_WIDTH, height: ITEM_WIDTH},
  face: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    width: ITEM_WIDTH,
    height: ITEM_WIDTH,
    paddingHorizontal: 7,
    borderRadius: 10,
    borderWidth: 3,
    borderColor: 'transparent',
  },
  faceUnfolded: {width: UNFOLDED_WIDTH - 2 * PADDING},
  faceFocused: {backgroundColor: color.text, borderColor: color.accent300},
  label: {flex: 1, color: color.text, fontSize: 15, fontWeight: '600'},
  labelCurrent: {color: color.accent400, fontWeight: '700'},
  labelFocused: {color: color.surface950},
});
