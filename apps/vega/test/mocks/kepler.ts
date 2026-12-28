import {useEffect} from 'react';
import {View} from 'react-native';

type Handler = (event: {eventType: string; eventKeyAction: number}) => void;
export const usePreventHideSplashScreen = () => {};
export const useHideSplashScreenCallback = () => () => {};

const handlers = new Set<Handler>();

/** The simulator alone tells where the focus goes. */
export const TVFocusGuideView = View;

export const useTVEventHandler = (handler: Handler) =>
  useEffect(() => {
    handlers.add(handler);
    return () => {
      handlers.delete(handler);
    };
  });

/** Presses then releases a key of the remote. */
export function pressKey(eventType: string) {
  [0, 1].forEach((eventKeyAction) => [...handlers].forEach((handler) => handler({eventType, eventKeyAction})));
}
