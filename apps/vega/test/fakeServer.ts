import type {SavedAccounts, SessionStore} from '../src/data/sessionStore';

export interface Call {
  method: string;
  url: string;
  headers: Record<string, string>;
  body: any;
}

type Answer = {status?: number; json?: unknown; text?: string; url?: string};
export type Handler = (call: Call) => Answer | Promise<Answer>;

export const SERVER = 'https://plys.example';

export const session = (n: number, id = 'u1') => ({
  accessToken: `access-${n}`,
  refreshToken: `refresh-${n}`,
  user: {id, username: 'ana', displayName: 'Ana', locale: 'fr'},
});

/** What a version that only kept one session has saved. */
export const oneSession = (refreshToken: string, server = SERVER): SavedAccounts => ({
  sessions: [{server, refreshToken}],
  current: 0,
});

export const savedTokens = async (store: SessionStore) =>
  (await store.read()).sessions.map((saved) => saved.refreshToken);

/** A `fetch` answered by `routes`, keyed by `METHOD path`; anything else fails like a dropped connection. */
export function fakeServer(routes: Record<string, Handler>) {
  const calls: Call[] = [];
  const all: Record<string, Handler> = {
    'GET setup/status': () => ({json: {needsSetup: false}}),
    'POST auth/login': () => ({json: session(1)}),
    'POST auth/logout': () => ({status: 204, text: ''}),
    'GET server': () => ({json: {id: 'local'}}),
    'GET me/home': () => ({json: {continueWatching: [], nextUp: []}}),
    ...routes,
  };
  const http = (async (input: string, init: any = {}) => {
    const call: Call = {
      method: init.method,
      url: input,
      headers: init.headers,
      body: init.body && JSON.parse(init.body),
    };
    calls.push(call);
    const path = input.replace(/^.*\/api\/v1\//, '');
    const handler = all[`${call.method} ${path}`] ?? all[`${call.method} ${path.split('?')[0]}`];
    if (!handler) {
      throw new TypeError('Network request failed');
    }
    const {status = 200, json, text, url = input} = await handler(call);
    return {status, url, text: async () => text ?? JSON.stringify(json)};
  }) as unknown as typeof fetch;
  const count = (path: string) => calls.filter((call) => call.url.endsWith(`/${path}`)).length;
  return {http, calls, count};
}
