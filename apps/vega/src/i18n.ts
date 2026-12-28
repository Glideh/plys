import type {ClientError, Failure} from './data/errors';

interface Messages {
  server: string;
  scheme: string;
  username: string;
  password: string;
  signIn: string;
  signOut: string;
  retry: string;
  loading: string;
  signInTitle: string;
  httpWarning: string;
  phone: string;
  phoneTitle: string;
  phoneScan: string;
  phoneManual: string;
  phoneWaiting: string;
  phoneBack: string;
  phoneQr: string;
  signedIn: string;
  errors: Record<Failure, string>;
}

// Same texts as the Android TV app.
const messages: Record<'en' | 'fr' | 'pt-BR', Messages> = {
  en: {
    server: 'Server address',
    scheme: 'Server protocol (tap to switch between HTTPS and HTTP)',
    username: 'Username',
    password: 'Password',
    signIn: 'Sign in',
    signOut: 'Sign out',
    retry: 'Retry',
    loading: 'Loading…',
    signInTitle: 'Sign in to your media server',
    httpWarning: 'HTTP is unencrypted: trusted local networks only. Prefer HTTPS.',
    phone: 'Phone',
    phoneTitle: 'Sign in with your phone',
    phoneScan: 'Scan this QR code with a phone signed in to Plys, then approve the sign-in.',
    phoneManual: 'Or open {url} and enter this code:',
    phoneWaiting: 'Waiting for approval…',
    phoneBack: 'Use a password instead',
    phoneQr: 'QR code to sign in from a phone',
    signedIn: 'Signed in as {name}',
    errors: {
      url: 'Enter the HTTP or HTTPS server root address, without credentials, query or fragment.',
      network: 'Cannot reach the server. Check its address and your connection.',
      credentials: 'Invalid username or password.',
      session: 'Session expired. Please sign in again.',
      setup: 'Initialize the server using the web client before signing in on your TV.',
      deviceLogin: 'The sign-in request expired or was declined. Start again.',
      busy: 'The transcoder is busy. Please try again later.',
      rateLimited: 'Too many attempts. Wait a moment and try again.',
      notFound: 'This content or playback session is no longer available.',
      storage: 'Cannot read or save the secure session on this device.',
      response: 'Unexpected server response.',
      server: 'Server error (HTTP {status}).',
      notPlys: 'No Plys server answers at this address. Check it, including HTTP or HTTPS.',
    },
  },
  fr: {
    server: 'Adresse du serveur',
    scheme: 'Protocole du serveur (appuyer pour basculer entre HTTPS et HTTP)',
    username: 'Identifiant',
    password: 'Mot de passe',
    signIn: 'Connexion',
    signOut: 'Déconnexion',
    retry: 'Réessayer',
    loading: 'Chargement…',
    signInTitle: 'Connectez-vous à votre serveur multimédia',
    httpWarning: 'HTTP non chiffré : réseau local sûr uniquement. Préférez HTTPS.',
    phone: 'Téléphone',
    phoneTitle: 'Connexion avec votre téléphone',
    phoneScan: 'Scannez ce QR code avec un téléphone connecté à Plys, puis autorisez la connexion.',
    phoneManual: 'Ou ouvrez {url} et saisissez ce code :',
    phoneWaiting: 'En attente d’autorisation…',
    phoneBack: 'Utiliser un mot de passe',
    phoneQr: 'QR code de connexion depuis un téléphone',
    signedIn: 'Connecté en tant que {name}',
    errors: {
      url: 'Saisissez l’adresse racine du serveur HTTP ou HTTPS, sans identifiants, paramètres ni fragment.',
      network: 'Serveur inaccessible. Vérifiez son adresse et votre connexion.',
      credentials: 'Identifiant ou mot de passe incorrect.',
      session: 'Session expirée. Veuillez vous reconnecter.',
      setup: 'Initialisez le serveur avec le client web avant la connexion sur votre TV.',
      deviceLogin: 'La demande de connexion a expiré ou a été refusée. Recommencez.',
      busy: 'Le transcodeur est occupé. Veuillez réessayer plus tard.',
      rateLimited: 'Trop de tentatives. Patientez un instant avant de réessayer.',
      notFound: 'Ce contenu ou cette session de lecture n’est plus disponible.',
      storage: 'Impossible de lire ou d’enregistrer la session sécurisée sur cet appareil.',
      response: 'Réponse inattendue du serveur.',
      server: 'Erreur du serveur (HTTP {status}).',
      notPlys: 'Aucun serveur Plys ne répond à cette adresse. Vérifiez-la, y compris HTTP ou HTTPS.',
    },
  },
  'pt-BR': {
    server: 'Endereço do servidor',
    scheme: 'Protocolo do servidor (toque para alternar entre HTTPS e HTTP)',
    username: 'Nome de usuário',
    password: 'Senha',
    signIn: 'Entrar',
    signOut: 'Sair',
    retry: 'Tentar novamente',
    loading: 'Carregando…',
    signInTitle: 'Entre no seu servidor de mídia',
    httpWarning: 'HTTP sem criptografia: só em rede local confiável. Prefira HTTPS.',
    phone: 'Celular',
    phoneTitle: 'Entrar com o seu celular',
    phoneScan: 'Escaneie este QR code com um celular conectado ao Plys e autorize a conexão.',
    phoneManual: 'Ou abra {url} e digite este código:',
    phoneWaiting: 'Aguardando autorização…',
    phoneBack: 'Usar uma senha',
    phoneQr: 'QR code para entrar pelo celular',
    signedIn: 'Conectado como {name}',
    errors: {
      url: 'Informe o endereço raiz HTTP ou HTTPS do servidor, sem credenciais, parâmetros ou fragmento.',
      network: 'Não foi possível acessar o servidor. Verifique o endereço e sua conexão.',
      credentials: 'Nome de usuário ou senha inválidos.',
      session: 'Sessão expirada. Entre novamente.',
      setup: 'Inicialize o servidor pelo cliente web antes de entrar na sua TV.',
      deviceLogin: 'A solicitação de conexão expirou ou foi recusada. Tente novamente.',
      busy: 'O transcodificador está ocupado. Tente novamente mais tarde.',
      rateLimited: 'Muitas tentativas. Tente novamente mais tarde.',
      notFound: 'Este conteúdo ou sessão de reprodução não está mais disponível.',
      storage: 'Não foi possível ler ou salvar a sessão segura neste dispositivo.',
      response: 'Resposta inesperada do servidor.',
      server: 'Erro do servidor (HTTP {status}).',
      notPlys: 'Nenhum servidor Plys responde neste endereço. Verifique-o, incluindo HTTP ou HTTPS.',
    },
  },
};

/** The messages of a BCP 47 locale such as `fr-CA`; English when the language is not translated. */
export function messagesFor(locale: string | undefined): Messages {
  const language = locale?.toLowerCase().split(/[-_]/)[0];
  if (language === 'fr') {
    return messages.fr;
  }
  return language === 'pt' ? messages['pt-BR'] : messages.en;
}

function systemLocale(): string | undefined {
  try {
    return Intl.DateTimeFormat().resolvedOptions().locale;
  } catch {
    return undefined;
  }
}

export const t = messagesFor(systemLocale());

export const fill = (text: string, values: Record<string, string | number>) =>
  text.replace(/\{(\w+)\}/g, (match, name) => String(values[name] ?? match));

export const errorMessage = (error: ClientError, texts = t) =>
  fill(texts.errors[error.failure], {status: error.status});
