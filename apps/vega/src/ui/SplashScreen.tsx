import {useHideSplashScreenCallback, usePreventHideSplashScreen} from '@amazon-devices/react-native-kepler';
import React, {useCallback, useEffect, useRef, useState} from 'react';
import {Animated, Image, StyleSheet} from 'react-native';
import {t} from '../i18n';
import {Text} from './Text';

const FADE_MS = 280;
/** The app never waits longer for the picture. */
const PICTURE_MS = 1500;

/**
 * The intro, over the app until it is ready. The system shows the same picture while the app loads
 * (`assets/raw/SplashScreenImages.zip`), kept until this one can take over: only the tagline appears.
 */
export const SplashScreen = ({visible}: {visible: boolean}) => {
  const opacity = useRef(new Animated.Value(1)).current;
  const [gone, setGone] = useState(false);
  const [shown, setShown] = useState(false);
  usePreventHideSplashScreen();
  const hideSystemScreen = useHideSplashScreenCallback();
  const show = useCallback(() => setShown(true), []);
  useEffect(() => {
    const timer = setTimeout(show, PICTURE_MS);
    return () => clearTimeout(timer);
  }, [show]);
  useEffect(() => {
    if (shown) {
      hideSystemScreen();
    }
    // The callback is another one at each render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [shown]);

  const covering = visible || !shown;
  useEffect(() => {
    if (covering) {
      opacity.setValue(1);
      setGone(false);
      return;
    }
    const fade = Animated.timing(opacity, {toValue: 0, duration: FADE_MS, useNativeDriver: true});
    fade.start(({finished}) => finished && setGone(true));
    return () => fade.stop();
  }, [covering, opacity]);
  return gone ? null : (
    <Animated.View pointerEvents="none" style={[styles.screen, {opacity}]} testID="splash">
      <Image
        fadeDuration={0}
        onError={show}
        onLoad={show}
        source={require('../images/splash.png')}
        style={styles.picture}
      />
      {shown && <Text style={styles.tagline}>{t.tagline}</Text>}
    </Animated.View>
  );
};

const styles = StyleSheet.create({
  screen: {...StyleSheet.absoluteFillObject, backgroundColor: '#0B2A47'},
  picture: {...StyleSheet.absoluteFillObject, width: '100%', height: '100%'},
  tagline: {position: 'absolute', top: '84%', left: 0, right: 0, color: '#C0D8E8', fontSize: 22, textAlign: 'center'},
});
