import {ClientError} from '../src/data/errors';
import {errorMessage, messagesFor} from '../src/i18n';

it('picks the language of the system', () => {
  expect(messagesFor('fr-CA').signIn).toBe('Connexion');
  expect(messagesFor('pt-PT').signIn).toBe('Entrar');
  expect(messagesFor('de-DE')).toBe(messagesFor('en-US'));
  expect(messagesFor(undefined)).toBe(messagesFor('en-US'));
});

it('leaves no placeholder of the Android texts', () => {
  for (const locale of ['en', 'fr', 'pt-BR']) {
    expect(JSON.stringify(messagesFor(locale))).not.toMatch(/%\d|\\\\/);
    expect(errorMessage(new ClientError('server', 500), messagesFor(locale))).toContain('500');
  }
});
