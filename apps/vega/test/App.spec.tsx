import {act, fireEvent, render, screen} from '@testing-library/react-native';
import React from 'react';
import {App} from '../src/App';
import {PlysApi} from '../src/data/PlysApi';
import {MemorySessionStore} from '../src/data/sessionStore';
import {t} from '../src/i18n';
import {qrRuns} from '../src/ui/QrCode';
import {fakeServer, session, type Handler} from './fakeServer';

async function start(routes: Record<string, Handler>, store = new MemorySessionStore()) {
  const server = fakeServer(routes);
  render(<App api={new PlysApi(store, server.http)} />);
  await act(async () => {});
  return {...server, store};
}

async function open(routes: Record<string, Handler> = {}) {
  const server = await start(routes);
  fireEvent.changeText(screen.getByTestId('server'), 'http://192.168.1.10:8080');
  return server;
}

const press = (id: string) => act(async () => fireEvent.press(screen.getByTestId(id)));

beforeEach(() => jest.useFakeTimers());
afterEach(() => jest.useRealTimers());

it('signs in with a password, then out', async () => {
  const {calls, count} = await open();
  await press('sign-in');
  expect(calls).toEqual([]);
  fireEvent.changeText(screen.getByTestId('username'), ' ana ');
  fireEvent.changeText(screen.getByTestId('password'), 'secret');
  await press('sign-in');
  expect(calls[1].url).toBe('http://192.168.1.10:8080/api/v1/auth/login');
  expect(calls[1].body.username).toBe('ana');
  expect(screen.getByTestId('menu-home')).toBeTruthy();
  await press('sign-out');
  expect(count('auth/logout')).toBe(1);
  expect(screen.getByTestId('server')).toBeTruthy();
});

it('explains a refused password and clears it', async () => {
  await open({'POST auth/login': () => ({status: 401, text: ''})});
  fireEvent.changeText(screen.getByTestId('username'), 'ana');
  fireEvent.changeText(screen.getByTestId('password'), 'wrong');
  await press('sign-in');
  expect(screen.getByText(t.errors.credentials)).toBeTruthy();
  expect(screen.getByTestId('password').props.value).toBe('');
});

describe('with a phone', () => {
  const device: Record<string, Handler> = {
    'POST auth/device': () => ({json: {deviceCode: 'd', userCode: 'ABCD-EFGH', verificationUrl: '', interval: 5}}),
  };

  it('waits through a dropped connection until the approval', async () => {
    const answers = [
      () => ({status: 409, text: ''}),
      () => {
        throw new TypeError('Network request failed');
      },
      () => ({json: session(1)}),
    ];
    await open({...device, 'POST auth/device/token': () => answers.shift()!()});
    await press('phone');
    expect(screen.getByText('ABCD-EFGH')).toBeTruthy();
    await act(() => jest.advanceTimersByTimeAsync(10_000));
    expect(screen.getByText('ABCD-EFGH')).toBeTruthy();
    await act(() => jest.advanceTimersByTimeAsync(5_000));
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });

  it('stops asking after Back, and explains an ended request', async () => {
    const {count} = await open({...device, 'POST auth/device/token': () => ({status: 404, text: ''})});
    await press('phone');
    await press('phone-back');
    await act(() => jest.advanceTimersByTimeAsync(20_000));
    expect(count('auth/device/token')).toBe(0);
    await press('phone');
    await act(() => jest.advanceTimersByTimeAsync(5_000));
    expect(screen.getByText(t.errors.deviceLogin)).toBeTruthy();
  });
});

describe('with a saved session', () => {
  const saved = async () => {
    const store = new MemorySessionStore();
    await store.save({server: 'http://192.168.1.10:8080', refreshToken: 'refresh-1'});
    return store;
  };

  it('opens without signing in', async () => {
    const {store} = await start({'POST auth/refresh': () => ({json: session(2)})}, await saved());
    expect(screen.getByTestId('menu-home')).toBeTruthy();
    expect((await store.read())?.refreshToken).toBe('refresh-2');
  });

  it('can retry when the server is unreachable', async () => {
    const answers = [
      () => {
        throw new TypeError('Network request failed');
      },
      () => ({json: session(2)}),
    ];
    const {store} = await start({'POST auth/refresh': () => answers.shift()!()}, await saved());
    expect(screen.getByText(t.errors.network)).toBeTruthy();
    expect(await store.read()).not.toBeNull();
    await press('retry');
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });

  it('asks to sign in again, at the same server, when the session has ended', async () => {
    await start({'POST auth/refresh': () => ({status: 401, text: ''})}, await saved());
    expect(screen.getByText(t.errors.session)).toBeTruthy();
    expect(screen.getByTestId('server').props.value).toBe('192.168.1.10:8080');
  });

  it('asks to sign in when the saved session cannot be read', async () => {
    const store = await saved();
    store.read = async () => {
      throw new Error('vault');
    };
    await start({}, store);
    expect(screen.getByText(t.errors.storage)).toBeTruthy();
    expect(screen.getByTestId('server')).toBeTruthy();
  });
});

it('draws the finder patterns of the QR code', () => {
  const {size, runs} = qrRuns('https://plys.example/link?code=ABCD-EFGH');
  expect(runs).toContainEqual([0, 0, 7]);
  expect(runs).toContainEqual([0, size - 7, 7]);
  expect(runs).toContainEqual([size - 1, 0, 7]);
});
