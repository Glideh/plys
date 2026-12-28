import type {Vault} from 'plys-vault';

export interface StoredSession {
  server: string;
  refreshToken: string;
}

export interface SessionStore {
  read(): Promise<StoredSession | null>;
  save(session: StoredSession): Promise<void>;
  clear(): Promise<void>;
}

/**
 * Keeps the session in the storage of the app, encrypted by the KeyVault of the device. When the KeyVault does not work,
 * the session only lasts until the app closes: it is never written unencrypted.
 */
export class VaultSessionStore implements SessionStore {
  private unsaved: StoredSession | null = null;

  constructor(private readonly vault: Pick<Vault, 'read' | 'save' | 'clear'>) {}

  async read() {
    if (this.unsaved) {
      return this.unsaved;
    }
    const {value} = await this.vault.read();
    return value ? (JSON.parse(value) as StoredSession) : null;
  }

  async save({server, refreshToken}: StoredSession) {
    try {
      await this.vault.save(JSON.stringify({server, refreshToken}));
      this.unsaved = null;
    } catch (error) {
      // The message only names the step that failed.
      console.warn('The session is not saved:', error instanceof Error ? error.message : 'unknown error');
      // An older session must not come back at the next start: the server revokes a session whose old token is reused.
      await this.vault.clear();
      this.unsaved = {server, refreshToken};
    }
  }

  async clear() {
    this.unsaved = null;
    await this.vault.clear();
  }
}

/** Forgets the session when the app closes: for the tests. */
export class MemorySessionStore implements SessionStore {
  private session: StoredSession | null = null;

  async read() {
    return this.session;
  }

  async save(session: StoredSession) {
    this.session = session;
  }

  async clear() {
    this.session = null;
  }
}
