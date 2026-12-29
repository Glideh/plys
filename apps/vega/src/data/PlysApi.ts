import {version} from '../../package.json';
import {ClientError} from './errors';
import type {DeviceLogin, ServerRef, Session, TrackRules, User} from './models';
import {serverOrigin} from './serverAddress';
import {NO_ACCOUNTS, withOpened, withoutToken, type SessionStore, type StoredSession} from './sessionStore';

/** Sent with every API request; the server names the platform of playback sessions from it. */
export const USER_AGENT = `Plys-Vega/${version}`;

const DEVICE_NAME = 'Fire TV';
const REQUEST_TIMEOUT_MS = 60_000;
/** An address that never answers must fail quickly on the sign-in screen. */
const PROBE_TIMEOUT_MS = 10_000;

interface Reply {
  status: number;
  body: string;
  /** Final URL after redirects, or an empty string when the platform does not tell. */
  url: string;
}

interface OpenSession extends Session {
  server: string;
}

type Json = Record<string, unknown>;

/** An account as the screens show it. */
export interface Account {
  key: string;
  server: string;
  name: string;
  avatar: string | null;
  /** The account in use. */
  current: boolean;
}

const keyOf = ({server, user}: StoredSession) => `${server} ${user?.id ?? ''}`;

/** The avatar is public, like posters; its date changes the address when the user picks another one. */
const avatarOf = ({server, user}: StoredSession) =>
  user?.avatarUpdatedAt
    ? `${server}/api/v1/images/avatars/${user.id}?v=${encodeURIComponent(user.avatarUpdatedAt)}`
    : null;

export class PlysApi {
  private session: OpenSession | null = null;
  private lastServer = '';
  /** Tokens for the paired servers, by server id. */
  private peerTokens = new Map<string, {token: string; expiresAt: number}>();
  private rotation: Promise<void> | null = null;
  /** The accounts of this device, the source of what `store` keeps. */
  private saved = NO_ACCOUNTS;
  private writing: Promise<void> = Promise.resolve();

  constructor(
    private readonly store: SessionStore,
    private readonly http: typeof fetch = (input, init) => fetch(input, init),
  ) {}

  get user(): User | null {
    return this.session?.user ?? null;
  }

  /** The server of the session, kept when the session ends so that the user does not type it again. */
  get server(): string {
    return this.lastServer;
  }

  /** The accounts signed in on this device, in the order they were added. */
  get accounts(): Account[] {
    return this.saved.sessions.map((stored, index) => ({
      key: keyOf(stored),
      server: stored.server,
      name: stored.user?.name ?? stored.server.replace(/^https?:\/\//, ''),
      avatar: avatarOf(stored),
      current: !!this.session && index === this.saved.current,
    }));
  }

  /** Reopens the session in use; false without one. A network failure keeps it for another try. */
  async restore(): Promise<boolean> {
    this.saved = await this.storage(() => this.store.read());
    const stored = this.storedInUse;
    if (!stored) {
      return false;
    }
    const server = serverOrigin(stored.server);
    this.lastServer = server;
    await this.open(server, await this.refresh(server, stored.refreshToken));
    return true;
  }

  /** Uses another account of this device. The one in use stays open when the other one cannot be. */
  async switchAccount({key}: Account): Promise<void> {
    // The token of the account may be the one being renewed, when the user has just left it.
    await this.rotation?.catch(() => {});
    const stored = this.saved.sessions.find((session) => keyOf(session) === key);
    if (!stored) {
      throw new ClientError('session');
    }
    const session = await this.refresh(stored.server, stored.refreshToken);
    await this.open(stored.server, session);
  }

  private get storedInUse(): StoredSession | undefined {
    return this.saved.current === null ? undefined : this.saved.sessions[this.saved.current];
  }

  async login(server: string, username: string, password: string): Promise<void> {
    const origin = await this.connect(server);
    const session = await this.publicRequest(origin, 'auth/login', {
      username,
      password,
      deviceName: DEVICE_NAME,
      tokenDelivery: 'body',
    });
    await this.open(origin, asSession(session));
  }

  /** Starts a sign-in approved from a phone; `pollDeviceLogin` then asks for the approval. */
  async startDeviceLogin(server: string): Promise<DeviceLogin & {server: string}> {
    const origin = await this.connect(server);
    const start = await this.publicRequest(origin, 'auth/device', {deviceName: DEVICE_NAME});
    const {deviceCode, userCode, verificationUrl, interval} = start;
    if (typeof deviceCode !== 'string' || typeof userCode !== 'string') {
      throw new ClientError('response');
    }
    // Without a public URL the phone opens the address the TV uses, which reaches the same server.
    const url =
      typeof verificationUrl === 'string' && /^https?:\/\//i.test(verificationUrl)
        ? verificationUrl
        : `${origin}/link?code=${encodeURIComponent(userCode)}`;
    const seconds = typeof interval === 'number' ? Math.min(60, Math.max(1, interval)) : 5;
    return {
      server: origin,
      deviceCode,
      userCode,
      verificationUrl: url,
      manualUrl: url.split('?')[0],
      intervalMs: seconds * 1000,
    };
  }

  /**
   * Asks once whether the phone approved the sign-in: false while waiting. `isCurrent` tells whether the user still
   * waits: a session approved after they left is closed instead of being opened behind their back.
   */
  async pollDeviceLogin(
    login: {server: string; deviceCode: string},
    isCurrent: () => boolean = () => true,
  ): Promise<boolean> {
    let session: Session;
    try {
      session = asSession(await this.publicRequest(login.server, 'auth/device/token', {deviceCode: login.deviceCode}));
    } catch (error) {
      if (error instanceof ClientError && error.status === 409) {
        return false;
      }
      if (error instanceof ClientError && error.status === 404) {
        throw new ClientError('deviceLogin', 404);
      }
      throw error;
    }
    if (!isCurrent()) {
      await this.revoke(login.server, session.refreshToken).catch(() => {});
      return false;
    }
    await this.open(login.server, session);
    return true;
  }

  /**
   * Forgets the session of `account`, or of the one in use, even when the server cannot be told to revoke it. The other
   * accounts stay signed in, and none of them is opened.
   */
  async logout(account?: Account): Promise<void> {
    // A rotation under way would leave a newer token alive on the server.
    await this.rotation?.catch(() => {});
    const inUse = this.storedInUse;
    const stored = account ? this.saved.sessions.find((session) => keyOf(session) === account.key) : inUse;
    const open = !!this.session && stored === inUse;
    if (!account || stored === inUse) {
      this.session = null;
    }
    try {
      if (stored) {
        this.saved = withoutToken(this.saved, stored.refreshToken);
      }
      await this.write();
    } finally {
      if (stored) {
        const revoked = this.revoke(stored.server, stored.refreshToken).catch(() => {});
        // The server of a session that is not open may be gone: do not make the user wait for it.
        if (open) {
          await revoked;
        }
      }
    }
  }

  /** Applies the rules at once, for the next title to open, even when the server cannot be told. */
  async learnTracks(rules: TrackRules): Promise<void> {
    if (!this.session) {
      return;
    }
    const {user} = this.session;
    const trackPreferences = {
      audio: {...user.trackPreferences?.audio, ...rules.audio},
      subtitles: {...user.trackPreferences?.subtitles, ...rules.subtitles},
    };
    this.session = {...this.session, user: {...user, trackPreferences}};
    // Servers up to 1.0.0 lose the rules of a user when one of the two sets is missing.
    await this.request('me', 'PATCH', {trackPreferences: {audio: {}, subtitles: {}, ...rules}});
  }

  async setAutoplayNext(autoplayNext: boolean): Promise<void> {
    await this.request('me', 'PATCH', {autoplayNext});
    if (this.session) {
      this.session = {...this.session, user: {...this.session.user, autoplayNext}};
    }
  }

  /** An authenticated request, sent again once after a refresh when the access token has expired. */
  async request(path: string, method = 'GET', body?: Json): Promise<Json> {
    const before = this.session;
    if (!before) {
      throw new ClientError('session');
    }
    const send = (accessToken: string) => this.send(before.server, path, method, body, accessToken);
    let reply = await send(before.accessToken);
    if (reply.status === 401) {
      // Another request may have refreshed the session while this one was in flight.
      if (this.session?.accessToken === before.accessToken) {
        await this.rotate();
      }
      const after = this.session;
      if (!after || after.server !== before.server || after.user.id !== before.user.id) {
        throw new ClientError('session', 401);
      }
      reply = await send(after.accessToken);
      if (reply.status === 401) {
        if (this.session === after) {
          await this.forget(after.refreshToken);
        }
        throw new ClientError('session', 401);
      }
    }
    return parse(reply, 'session');
  }

  /** Like `request`, but asks the paired server that holds the item, when there is one. */
  async requestFrom(source: ServerRef | undefined, path: string, method = 'GET', body?: Json): Promise<Json> {
    if (!source?.serverUrl) {
      return this.request(path, method, body);
    }
    const peer = serverOrigin(source.serverUrl);
    let reply = await this.send(peer, path, method, body, await this.peerToken(source.serverId));
    if (reply.status === 401) {
      this.peerTokens.delete(source.serverId);
      reply = await this.send(peer, path, method, body, await this.peerToken(source.serverId));
    }
    // A refusal by a paired server does not end the session on the user's own server.
    return parse(reply, 'server');
  }

  private async peerToken(serverId: string): Promise<string> {
    const known = this.peerTokens.get(serverId);
    if (known && known.expiresAt - Date.now() > 30_000) {
      return known.token;
    }
    const {token, expiresAt} = await this.request('me/federation-token', 'POST', {audience: serverId});
    if (typeof token !== 'string' || typeof expiresAt !== 'string') {
      throw new ClientError('response');
    }
    // An unreadable date gives NaN: the token is then used once.
    this.peerTokens.set(serverId, {token, expiresAt: Date.parse(expiresAt)});
    return token;
  }

  /**
   * Refreshes the session once for every request that needs it: the server revokes the whole session when a refresh
   * token is submitted twice.
   */
  private rotate(): Promise<void> {
    this.rotation ??= this.rotateNow().finally(() => {
      this.rotation = null;
    });
    return this.rotation;
  }

  private async rotateNow(): Promise<void> {
    const current = this.session;
    if (!current) {
      throw new ClientError('session');
    }
    const next = await this.refresh(current.server, current.refreshToken);
    // Not compared as objects: learning track rules replaces the session.
    if (this.session?.refreshToken === current.refreshToken) {
      await this.open(current.server, next);
      return;
    }
    // Another account was opened meanwhile: it stays in use, but this one must not keep a token already used.
    this.saved = {
      ...this.saved,
      sessions: this.saved.sessions.map((stored) =>
        stored.refreshToken === current.refreshToken ? {...stored, refreshToken: next.refreshToken} : stored,
      ),
    };
    await this.write();
  }

  private async refresh(server: string, refreshToken: string): Promise<Session> {
    try {
      return asSession(await this.publicRequest(server, 'auth/refresh', {refreshToken}));
    } catch (error) {
      if (error instanceof ClientError && error.status === 401) {
        await this.forget(refreshToken);
        throw new ClientError('session', 401);
      }
      throw error;
    }
  }

  private async open(server: string, session: Session): Promise<void> {
    if (this.session?.user.id !== session.user.id || this.session.server !== server) {
      this.peerTokens.clear();
    }
    const {id, displayName, username, avatarUpdatedAt} = session.user;
    this.session = {...session, server};
    this.lastServer = server;
    this.saved = withOpened(this.saved, {
      server,
      refreshToken: session.refreshToken,
      user: {id, name: displayName || username, avatarUpdatedAt},
    });
    try {
      await this.write();
    } catch (error) {
      await this.forget(session.refreshToken);
      throw error;
    }
  }

  /** Drops the account that holds a token no longer valid, and closes it when it is in use. */
  private async forget(refreshToken: string): Promise<void> {
    if (this.session?.refreshToken === refreshToken) {
      this.session = null;
    }
    this.saved = withoutToken(this.saved, refreshToken);
    await this.write();
  }

  /** Writes the accounts one after the other: an older list must not replace a newer one. */
  private write(): Promise<void> {
    const result = this.writing.then(() =>
      this.storage(() => (this.saved.sessions.length ? this.store.save(this.saved) : this.store.clear())),
    );
    this.writing = result.catch(() => {});
    return result;
  }

  private async storage<T>(action: () => Promise<T>): Promise<T> {
    try {
      return await action();
    } catch (error) {
      // The native module only names the step that failed, never the session.
      console.warn('Session storage failed:', error instanceof Error ? error.message : 'unknown error');
      throw new ClientError('storage');
    }
  }

  /** Checks that a Plys server, already set up, answers at this address before any credential is sent to it. */
  private async connect(server: string): Promise<string> {
    const origin = serverOrigin(server);
    const reply = await this.send(origin, 'setup/status', 'GET', undefined, undefined, PROBE_TIMEOUT_MS);
    if (reply.status === 429) {
      throw new ClientError('rateLimited', 429);
    }
    // A proxy in front of a stopped server answers 502, 503 or 504.
    if (reply.status >= 502 && reply.status <= 504) {
      throw new ClientError('network', reply.status);
    }
    // `fetch` follows redirects: the password would then go to an address the user did not type.
    const redirected = reply.url !== '' && !reply.url.toLowerCase().startsWith(`${origin}/`);
    let status: Json = {};
    try {
      status = parse(reply, 'notPlys');
    } catch {
      // Not the JSON of a Plys server: `needsSetup` is missing below.
    }
    if (redirected || typeof status.needsSetup !== 'boolean') {
      throw new ClientError('notPlys', reply.status);
    }
    if (status.needsSetup) {
      throw new ClientError('setup');
    }
    return origin;
  }

  private async revoke(server: string, refreshToken: string): Promise<void> {
    await this.send(server, 'auth/logout', 'POST', {refreshToken}, undefined, PROBE_TIMEOUT_MS);
  }

  private async publicRequest(server: string, path: string, body: Json): Promise<Json> {
    return parse(await this.send(server, path, 'POST', body), 'credentials');
  }

  private async send(
    server: string,
    path: string,
    method: string,
    body?: Json,
    accessToken?: string,
    timeoutMs = REQUEST_TIMEOUT_MS,
  ): Promise<Reply> {
    const headers: Record<string, string> = {Accept: 'application/json', 'User-Agent': USER_AGENT};
    if (body) {
      headers['Content-Type'] = 'application/json';
    }
    if (accessToken) {
      headers.Authorization = `Bearer ${accessToken}`;
    }
    const abort = new AbortController();
    const timer = setTimeout(() => abort.abort(), timeoutMs);
    try {
      const response = await this.http(`${server}/api/v1/${path}`, {
        method,
        headers,
        body: body && JSON.stringify(body),
        signal: abort.signal,
      });
      return {status: response.status, body: await response.text(), url: response.url ?? ''};
    } catch {
      throw new ClientError('network');
    } finally {
      clearTimeout(timer);
    }
  }
}

function parse({status, body}: Reply, unauthorized: 'credentials' | 'session' | 'notPlys' | 'server'): Json {
  if (status < 200 || status > 299) {
    switch (status) {
      case 401:
        throw new ClientError(unauthorized, status);
      case 404:
        throw new ClientError('notFound', status);
      case 429:
        throw new ClientError('rateLimited', status);
      case 503:
        throw new ClientError('busy', status);
      default:
        throw new ClientError('server', status);
    }
  }
  if (!body) {
    return {};
  }
  try {
    const value = JSON.parse(body);
    if (value && typeof value === 'object') {
      return value;
    }
  } catch {
    // Reported below, like a value that is not an object.
  }
  throw new ClientError('response', status);
}

function asSession(value: Json): Session {
  const {accessToken, refreshToken, user} = value as Partial<Session>;
  if (!accessToken || !refreshToken || !user?.id) {
    throw new ClientError('response');
  }
  return {accessToken, refreshToken, user};
}
