import type {Vault} from 'plys-vault';

/** What the account list shows of a user, kept on the device: the list must not wait for the servers. */
export interface AccountUser {
  id: string;
  name: string;
  avatarUpdatedAt?: string;
}

/** The session of one account. Without `user`, it was saved by a version that only kept one session. */
export interface StoredSession {
  server: string;
  refreshToken: string;
  user?: AccountUser;
}

/** Every account signed in on this device, in the order they were added. */
export interface SavedAccounts {
  sessions: StoredSession[];
  /** Index of the one in use, or `null` once signed out of it. */
  current: number | null;
}

export const NO_ACCOUNTS: SavedAccounts = {sessions: [], current: null};

export interface SessionStore {
  read(): Promise<SavedAccounts>;
  save(accounts: SavedAccounts): Promise<void>;
  clear(): Promise<void>;
}

/** A session whose user is unknown stands for any account of its server: signing in there again replaces it. */
const isSameAccount = (a: StoredSession, b: StoredSession) =>
  a.server === b.server && (!a.user || !b.user || a.user.id === b.user.id);

/** Makes `session` the one in use, in place of the previous session of the same account. */
export function withOpened({sessions}: SavedAccounts, session: StoredSession): SavedAccounts {
  const known = sessions.findIndex((other) => isSameAccount(other, session));
  return known < 0
    ? {sessions: [...sessions, session], current: sessions.length}
    : {sessions: sessions.map((other, index) => (index === known ? session : other)), current: known};
}

/** Without the session that holds `refreshToken`. */
export function withoutToken({sessions, current}: SavedAccounts, refreshToken: string): SavedAccounts {
  const inUse = current === null ? undefined : sessions[current];
  const left = sessions.filter((session) => session.refreshToken !== refreshToken);
  const index = inUse ? left.indexOf(inUse) : -1;
  return {sessions: left, current: index < 0 ? null : index};
}

/**
 * Keeps the sessions in the storage of the app, encrypted by the KeyVault of the device. When the KeyVault does not work,
 * they only last until the app closes: they are never written unencrypted.
 */
export class VaultSessionStore implements SessionStore {
  private unsaved: SavedAccounts | null = null;

  constructor(private readonly vault: Pick<Vault, 'read' | 'save' | 'clear'>) {}

  async read() {
    if (this.unsaved) {
      return this.unsaved;
    }
    const {value} = await this.vault.read();
    if (!value) {
      return NO_ACCOUNTS;
    }
    const saved = JSON.parse(value) as SavedAccounts | StoredSession;
    // Versions up to 1.0.0 kept a single session.
    return 'sessions' in saved ? saved : {sessions: [saved], current: 0};
  }

  async save(accounts: SavedAccounts) {
    try {
      await this.vault.save(JSON.stringify(accounts));
      this.unsaved = null;
    } catch (error) {
      // The message only names the step that failed.
      console.warn('The session is not saved:', error instanceof Error ? error.message : 'unknown error');
      // An older session must not come back at the next start: the server revokes a session whose old token is reused.
      await this.vault.clear();
      this.unsaved = accounts;
    }
  }

  async clear() {
    this.unsaved = null;
    await this.vault.clear();
  }
}

/** Forgets the sessions when the app closes: for the tests. */
export class MemorySessionStore implements SessionStore {
  private accounts = NO_ACCOUNTS;

  async read() {
    return this.accounts;
  }

  async save(accounts: SavedAccounts) {
    this.accounts = accounts;
  }

  async clear() {
    this.accounts = NO_ACCOUNTS;
  }
}
