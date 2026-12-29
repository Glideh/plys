import {NO_ACCOUNTS, VaultSessionStore} from '../../src/data/sessionStore';
import {oneSession, savedTokens} from '../fakeServer';

it('keeps the accounts as one secret of the vault', async () => {
  let secret: string | undefined;
  const store = new VaultSessionStore({
    read: async () => (secret === undefined ? {} : {value: secret}),
    save: async (value) => {
      secret = value;
    },
    clear: async () => {
      secret = undefined;
    },
  });
  expect(await store.read()).toEqual(NO_ACCOUNTS);
  await store.save(oneSession('refresh-1'));
  expect(await store.read()).toEqual(oneSession('refresh-1'));
  await store.clear();
  expect(await store.read()).toEqual(NO_ACCOUNTS);
});

it('reads the single session of an older version', async () => {
  const value = '{"server":"https://plys.example","refreshToken":"old"}';
  const store = new VaultSessionStore({read: async () => ({value}), save: async () => {}, clear: async () => {}});
  expect(await store.read()).toEqual(oneSession('old'));
});

it('keeps the session in memory, and forgets the saved one, when the vault fails', async () => {
  const warn = jest.spyOn(console, 'warn').mockImplementation(() => {});
  let secret: string | undefined = '{"server":"https://plys.example","refreshToken":"old"}';
  const vault = {
    read: async () => (secret === undefined ? {} : {value: secret}),
    save: async () => {
      throw new Error('no key');
    },
    clear: async () => {
      secret = undefined;
    },
  };
  const store = new VaultSessionStore(vault);
  await store.save(oneSession('new'));
  expect(await savedTokens(store)).toEqual(['new']);
  expect(JSON.stringify(warn.mock.calls)).not.toContain('new');
  expect(await new VaultSessionStore(vault).read()).toEqual(NO_ACCOUNTS);
  await store.clear();
  expect(await store.read()).toEqual(NO_ACCOUNTS);
  warn.mockRestore();
});
