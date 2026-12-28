import {useEffect} from 'react';

type Handler = (event: {eventType: string; eventKeyAction: number}) => void;
let current: Handler | null = null;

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
