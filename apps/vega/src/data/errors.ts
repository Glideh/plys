export type Failure =
  | 'url'
  | 'network'
  | 'credentials'
  | 'session'
  | 'setup'
  | 'deviceLogin'
  | 'busy'
  | 'rateLimited'
  | 'notFound'
  | 'storage'
  | 'response'
  | 'server'
  | 'playback'
  | 'notPlys';

/** A failure the app can explain. It never carries a URL, a token or a response body. */
export class ClientError extends Error {
  constructor(readonly failure: Failure, readonly status = 0) {
    super(failure);
    this.name = 'ClientError';
  }
}

export const toClientError = (error: unknown): ClientError =>
  error instanceof ClientError ? error : new ClientError('response');
