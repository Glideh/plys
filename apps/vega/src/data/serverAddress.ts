import {ClientError} from './errors';

export type Scheme = 'https://' | 'http://';

/** A server address as the sign-in screen shows it: a scheme picker and the rest of the URL. */
export interface ServerAddress {
  scheme: Scheme;
  address: string;
}

/** The field changed to `value`: a scheme typed in it moves to the picker. */
export function editAddress(current: ServerAddress, value: string): ServerAddress {
  const match = /^\s*(https?:\/\/)(.*)$/i.exec(value);
  return match ? {scheme: match[1].toLowerCase() as Scheme, address: match[2]} : {...current, address: value};
}

export function addressUrl({scheme, address}: ServerAddress): string {
  const trimmed = address.trim();
  return trimmed ? scheme + trimmed : '';
}

/**
 * The origin of a server typed by the user, without a trailing slash. Parsed by hand: React Native's `URL` does not
 * validate anything.
 */
export function serverOrigin(value: string): string {
  const match = /^(https?):\/\/(\[[0-9a-f:.]+\]|[^\s/?#@:\\[\]]+)(?::(\d{1,5}))?(\/[^\s?#\\]*)?$/i.exec(value.trim());
  if (!match) {
    throw new ClientError('url');
  }
  const [, scheme, host, port, path = ''] = match;
  if (Number(port ?? 1) < 1 || Number(port ?? 1) > 65535) {
    throw new ClientError('url');
  }
  if (!['', '/api/v1'].includes(path.replace(/\/+$/, ''))) {
    throw new ClientError('url');
  }
  return `${scheme.toLowerCase()}://${host.toLowerCase()}${port ? `:${port}` : ''}`;
}
