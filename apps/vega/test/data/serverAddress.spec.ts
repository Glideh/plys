import {addressUrl, editAddress, serverOrigin} from '../../src/data/serverAddress';

describe('serverOrigin', () => {
  it.each([
    ['https://plys.example', 'https://plys.example'],
    [' HTTPS://Plys.Example/ ', 'https://plys.example'],
    ['http://192.168.1.10:8080/api/v1/', 'http://192.168.1.10:8080'],
    ['http://[fd00::1]:8080', 'http://[fd00::1]:8080'],
  ])('normalizes %s', (value, origin) => expect(serverOrigin(value)).toBe(origin));

  it.each([
    '',
    'plys.example',
    'ftp://plys.example',
    'https://',
    'https://ana:secret@plys.example',
    'https://plys.example/other',
    'https://plys.example/?a=1',
    'https://plys.example/#a',
    'https://plys.example:0',
    'https://plys.example:70000',
    'https://plys .example',
    'https://plys.example\\@evil.example',
  ])('rejects "%s"', (value) => expect(() => serverOrigin(value)).toThrow('url'));
});

it('moves a typed scheme to the picker', () => {
  const server = editAddress({scheme: 'https://', address: ''}, 'HTTP://192.168.1.10:8080');
  expect(server).toEqual({scheme: 'http://', address: '192.168.1.10:8080'});
  expect(editAddress(server, 'plys.example')).toEqual({scheme: 'http://', address: 'plys.example'});
  expect(addressUrl(server)).toBe('http://192.168.1.10:8080');
  expect(addressUrl({scheme: 'https://', address: '  '})).toBe('');
});
