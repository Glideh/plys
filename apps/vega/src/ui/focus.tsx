import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type PropsWithChildren,
} from 'react';
import {TVFocusGuideView} from '@amazon-devices/react-native-kepler';
import {Pressable, StyleSheet, View, type PressableProps, type StyleProp, type ViewStyle} from 'react-native';

/** Vega adds this method to the native elements, without typing it. */
export type Target = View & {requestTVFocus?: () => void};

interface ScreenFocus {
  /** The element focused last on this screen. */
  last: Target | null;
  visible: boolean;
  /** Coming back: the focus that the system gives meanwhile is not the user's choice. */
  restoring: boolean;
  onFocus?: () => void;
}

const ScreenContext = createContext<ScreenFocus | null>(null);

const VisibleContext = createContext(true);

/** Tells the screen that an element which is not a `Focusable`, such as a text field, takes the focus. */
export function useFocusReport() {
  const screen = useContext(ScreenContext);
  return useCallback(() => screen?.onFocus?.(), [screen]);
}

const RESTORE_DELAY_MS = 50;

/** Whether this screen is on top of the stack. */
export const useScreenVisible = () => useContext(VisibleContext);

interface HostProps {
  visible: boolean;
  /** An element of the screen takes the focus. */
  onFocus?: () => void;
  /** Receives a function that gives the focus back to the element of the visible screen that had it last. */
  focusRef?: React.RefObject<(() => void) | null>;
}

/**
 * A screen of the stack. A covered screen stays mounted, hidden, so that coming back finds the same scroll position and
 * the same focused element.
 */
export const ScreenHost = ({visible, onFocus, focusRef, children}: PropsWithChildren<HostProps>) => {
  const focus = useRef<ScreenFocus>({last: null, visible, restoring: false}).current;
  focus.onFocus = onFocus;
  if (visible && !focus.visible) {
    focus.restoring = true;
  }
  focus.visible = visible;
  useEffect(() => {
    if (visible && focusRef) {
      focusRef.current = () => focus.last?.requestTVFocus?.();
    }
  }, [focus, focusRef, visible]);
  useEffect(() => {
    if (!visible || !focus.restoring) {
      return;
    }
    // An element can only take the focus once the screen is laid out again.
    const timer = setTimeout(() => {
      focus.restoring = false;
      focus.last?.requestTVFocus?.();
    }, RESTORE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [focus, visible]);
  return (
    <ScreenContext.Provider value={focus}>
      <VisibleContext.Provider value={visible}>
        <View style={visible ? styles.visible : styles.hidden}>
          {/* Only Left enters the menu, not Up or Down past the edge of the screen. This view sets its own `display`, so it
              cannot be the one that hides. */}
          <TVFocusGuideView style={styles.visible} trapFocusDown trapFocusUp>
            {children}
          </TVFocusGuideView>
        </View>
      </VisibleContext.Provider>
    </ScreenContext.Provider>
  );
};

interface FocusableProps extends Omit<PressableProps, 'style' | 'children'> {
  /** Takes the focus when it appears, unless the user already focused something on this screen. */
  autoFocus?: boolean;
  /** Receives the element, to move the focus to it. */
  targetRef?: React.RefObject<Target | null>;
  style?: StyleProp<ViewStyle> | ((focused: boolean) => StyleProp<ViewStyle>);
  children: React.ReactNode | ((focused: boolean) => React.ReactNode);
}

/** An element reached with the remote. Its screen remembers it, to give it the focus back. */
export const Focusable = ({autoFocus, targetRef, style, children, onFocus, onBlur, ...props}: FocusableProps) => {
  const [focused, setFocused] = useState(false);
  const own = useRef<Target>(null);
  const target = targetRef ?? own;
  const screen = useContext(ScreenContext);
  useEffect(() => {
    if (autoFocus && screen?.visible && !screen.last) {
      target.current?.requestTVFocus?.();
    }
  }, [autoFocus, screen, target]);
  useEffect(() => {
    // React clears the reference before this runs.
    const element = target.current;
    return () => {
      if (screen && element && screen.last === element) {
        screen.last = null;
      }
    };
  }, [screen, target]);
  const focus = useCallback<NonNullable<PressableProps['onFocus']>>(
    (event) => {
      setFocused(true);
      screen?.onFocus?.();
      if (screen && !screen.restoring) {
        screen.last = target.current;
      }
      onFocus?.(event);
    },
    [screen, target, onFocus],
  );
  const blur = useCallback<NonNullable<PressableProps['onBlur']>>(
    (event) => {
      setFocused(false);
      onBlur?.(event);
    },
    [onBlur],
  );
  const resolved = useMemo(() => (typeof style === 'function' ? style(focused) : style), [style, focused]);
  return (
    <Pressable
      {...props}
      hasTVPreferredFocus={autoFocus && !screen?.last}
      onBlur={blur}
      onFocus={focus}
      ref={target}
      style={resolved}>
      {typeof children === 'function' ? children(focused) : children}
    </Pressable>
  );
};

const styles = StyleSheet.create({
  visible: {flex: 1},
  hidden: {display: 'none'},
});
