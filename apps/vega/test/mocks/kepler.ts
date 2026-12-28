import {useEffect} from 'react';
import {View} from 'react-native';

type Handler = (event: {eventType: string; eventKeyAction: number}) => void;
let current: Handler | null = null;

/** The simulator alone tells where the focus goes. */
export const TVFocusGuideView = View;

export const useTVEventHandler = (handler: Handler) =>
  useEffect(() => {
    current = handler;
    return () => {
      current = null;
    };
  });

/** Presses then releases a key of the remote. */
export function pressKey(eventType: string) {
  current?.({eventType, eventKeyAction: 0});
  current?.({eventType, eventKeyAction: 1});
}
