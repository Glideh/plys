import {VaultSessionStore} from '../../src/data/sessionStore';

it('keeps the session as one secret of the vault', async () => {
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
  expect(await store.read()).toBeNull();
  await store.save({server: 'https://plys.example', refreshToken: 'refresh-1'});
  expect(await store.read()).toEqual({server: 'https://plys.example', refreshToken: 'refresh-1'});
  await store.clear();
  expect(await store.read()).toBeNull();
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
  await store.save({server: 'https://plys.example', refreshToken: 'new'});
  expect((await store.read())?.refreshToken).toBe('new');
  expect(JSON.stringify(warn.mock.calls)).not.toContain('new');
  expect(await new VaultSessionStore(vault).read()).toBeNull();
  await store.clear();
  expect(await store.read()).toBeNull();
  warn.mockRestore();
});
