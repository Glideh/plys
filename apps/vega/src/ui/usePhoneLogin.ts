import {useEffect} from 'react';
import {toClientError, type ClientError, type Failure} from '../data/errors';
import type {DeviceLogin} from '../data/models';
import type {PlysApi} from '../data/PlysApi';

/** A dropped connection is retried at the next poll: only the server ends the request. */
const RETRIED: Failure[] = ['network', 'busy', 'rateLimited'];

/** Polls until the phone approves `login`, the server ends it, or the screen goes away. */
export function usePhoneLogin(
  api: PlysApi,
  login: (DeviceLogin & {server: string}) | null,
  onSignedIn: () => void,
  onFailed: (error: ClientError) => void,
) {
  useEffect(() => {
    if (!login) {
      return;
    }
    let current = true;
    let timer: ReturnType<typeof setTimeout>;
    const poll = async () => {
      try {
        if (await api.pollDeviceLogin(login, () => current)) {
          onSignedIn();
          return;
        }
      } catch (caught) {
        const error = toClientError(caught);
        if (current && !RETRIED.includes(error.failure)) {
          onFailed(error);
          return;
        }
      }
      if (current) {
        timer = setTimeout(poll, login.intervalMs);
      }
    };
    timer = setTimeout(poll, login.intervalMs);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [api, login, onSignedIn, onFailed]);
}
