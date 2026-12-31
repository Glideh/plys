import React, {memo, useState} from 'react';
import {Image, StyleSheet, View} from 'react-native';
import {Focusable, type Target} from './focus';
import {Icon} from './Icon';
import {Text} from './Text';
import {color} from './theme';

/** Six columns fill the width of a screen. */
export const POSTER_WIDTH = 130;
export const POSTER_COLUMNS = 6;
export const LANDSCAPE_WIDTH = 232;
/** Three columns fill the width of a screen. */
export const LANDSCAPE_GRID_WIDTH = 276;
/** Without the title. */
export const tileHeight = (landscape?: boolean) => (landscape ? (LANDSCAPE_WIDTH * 9) / 16 : (POSTER_WIDTH * 3) / 2);

interface Props {
  title: string;
  image: string | null;
  onPress: () => void;
  autoFocus?: boolean;
  /** Fraction already played. */
  progress?: number;
  label?: string | null;
  landscape?: boolean;
  /** Title logo, drawn at the bottom left over a dark gradient. */
  logo?: string | null;
  onFocus?: () => void;
  subtitle?: string | null;
  targetRef?: React.RefObject<Target | null>;
  testID?: string;
  unwatched?: number | null;
  watched?: boolean;
  /** Shows an image that does not have the shape of the tile without cropping it. */
  whole?: boolean;
  /** In place of the one of a row. */
  width?: number;
}

/** A poster (2:3) or a thumbnail (16:9) with its title. Focus rings it without growing it, like on Android TV. */
export const PosterTile = memo(
  ({
    title,
    image,
    onPress,
    autoFocus,
    progress,
    label,
    landscape,
    logo,
    onFocus,
    subtitle,
    targetRef,
    testID,
    unwatched,
    watched,
    whole,
    width = landscape ? LANDSCAPE_WIDTH : POSTER_WIDTH,
  }: Props) => {
    const [broken, setBroken] = useState<string | null>(null);
    const height = landscape ? (width * 9) / 16 : (width * 3) / 2;
    return (
      <Focusable
        accessibilityLabel={[title, subtitle].filter(Boolean).join(', ')}
        accessibilityRole="button"
        autoFocus={autoFocus}
        onFocus={onFocus}
        onPress={onPress}
        style={{width}}
        targetRef={targetRef}
        testID={testID}>
        {(focused) => (
          <>
            <View style={[styles.frame, {height}, focused && styles.frameFocused]}>
              {image && broken !== image ? (
                <Image
                  onError={() => setBroken(image)}
                  resizeMode={whole ? 'contain' : 'cover'}
                  source={{uri: image}}
                  style={styles.image}
                />
              ) : (
                <Text style={styles.initial}>{title.trim().slice(0, 1).toUpperCase() || '?'}</Text>
              )}
              {!!logo && <Logo height={height * 0.36} uri={logo} width={width * 0.55} />}
              {!!label && <Text style={[styles.badge, styles.label]}>{label}</Text>}
              {unwatched ? (
                <Text style={[styles.badge, styles.unwatched]}>{unwatched}</Text>
              ) : (
                watched && (
                  <View style={styles.watched} testID="watched">
                    <Icon color={color.accent300} name="check" size={18} />
                  </View>
                )
              )}
              {!!progress && (
                <View style={styles.track}>
                  <View style={[styles.bar, {width: `${Math.min(1, progress) * 100}%`}]} />
                </View>
              )}
            </View>
            <Text numberOfLines={1} style={[styles.title, focused && styles.titleFocused]}>
              {title}
            </Text>
            {!!subtitle && (
              <Text numberOfLines={1} style={styles.subtitle}>
                {subtitle}
              </Text>
            )}
          </>
        )}
      </Focusable>
    );
  },
);

/** `contain` centres an image: the logo takes its own shape once it is known, to sit in the corner. */
const Logo = ({uri, width, height}: {uri: string; width: number; height: number}) => {
  const [ratio, setRatio] = useState(0);
  const fitted = ratio ? Math.min(width, height * ratio) : width;
  return (
    <>
      <Image resizeMode="stretch" source={require('../images/card_shade.png')} style={styles.shade} />
      <Image
        onLoad={({nativeEvent: {source}}) => setRatio(source?.height ? source.width / source.height : 0)}
        resizeMode="contain"
        source={{uri}}
        style={[styles.logo, {width: fitted, height: ratio ? fitted / ratio : height}]}
      />
    </>
  );
};

const styles = StyleSheet.create({
  frame: {
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
    borderRadius: 12,
    borderWidth: 3,
    borderColor: 'transparent',
    backgroundColor: color.surface800,
  },
  frameFocused: {borderColor: color.accent300},
  image: {...StyleSheet.absoluteFillObject, borderRadius: 9},
  shade: {...StyleSheet.absoluteFillObject, width: '100%', height: '100%', borderRadius: 9},
  logo: {position: 'absolute', bottom: 13, left: 10},
  initial: {color: 'rgba(255, 255, 255, 0.2)', fontSize: 36, fontWeight: '700'},
  badge: {
    position: 'absolute',
    overflow: 'hidden',
    borderRadius: 6,
    paddingHorizontal: 7,
    paddingVertical: 1,
    fontSize: 13,
    fontWeight: '700',
  },
  label: {bottom: 8, left: 8, color: '#FFF', backgroundColor: 'rgba(0, 0, 0, 0.65)'},
  unwatched: {top: 8, right: 8, color: color.surface950, backgroundColor: color.accent500},
  watched: {
    position: 'absolute',
    top: 8,
    right: 8,
    alignItems: 'center',
    justifyContent: 'center',
    width: 24,
    height: 24,
    borderRadius: 12,
    backgroundColor: 'rgba(0, 0, 0, 0.75)',
  },
  track: {position: 'absolute', right: 0, bottom: 0, left: 0, height: 5, backgroundColor: 'rgba(0, 0, 0, 0.6)'},
  bar: {height: 5, backgroundColor: color.accent400},
  title: {marginTop: 8, color: color.text, fontSize: 14, fontWeight: '600'},
  titleFocused: {color: color.textStrong},
  subtitle: {color: color.subtle, fontSize: 12},
});
