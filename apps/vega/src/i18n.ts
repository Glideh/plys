import type {ClientError, Failure} from './data/errors';

interface Messages {
  server: string;
  scheme: string;
  username: string;
  password: string;
  signIn: string;
  signOut: string;
  signOutOf: string;
  accounts: string;
  accountMenu: string;
  addAccount: string;
  chooseAccount: string;
  currentAccount: string;
  retry: string;
  loading: string;
  tagline: string;
  signInTitle: string;
  httpWarning: string;
  phone: string;
  phoneTitle: string;
  phoneScan: string;
  phoneManual: string;
  phoneWaiting: string;
  phoneBack: string;
  phoneQr: string;
  home: string;
  search: string;
  searchLabel: string;
  searchHint: string;
  noMatch: string;
  seeAll: string;
  movies: string;
  series: string;
  other: string;
  continueWatching: string;
  nextUp: string;
  recentMovies: string;
  recentSeries: string;
  recentOther: string;
  timeLeft: string;
  partial: string;
  partialNamed: string;
  empty: string;
  sort: string;
  sortTitle: string;
  sortAdded: string;
  sortYear: string;
  sortRating: string;
  filters: string;
  filterValue: string;
  filtersTitle: string;
  invalidFilters: string;
  noResults: string;
  anyValue: string;
  apply: string;
  reset: string;
  genres: string;
  excludeGenres: string;
  actors: string;
  movieCreators: string;
  seriesCreators: string;
  languages: string;
  movieCountries: string;
  seriesCountries: string;
  year: string;
  yearMin: string;
  yearMax: string;
  runtime: string;
  runtimeMin: string;
  runtimeMax: string;
  votesMin: string;
  from: string;
  to: string;
  minimum: string;
  maximum: string;
  resolution: string;
  sound: string;
  dtsAll: string;
  pcm: string;
  watched: string;
  markWatched: string;
  markUnwatched: string;
  watchlist: string;
  watchlistEmpty: string;
  addToWatchlist: string;
  removeFromWatchlist: string;
  nextEpisode: string;
  version: string;
  megabytes: string;
  gigabytes: string;
  decimalMark: string;
  unavailable: string;
  play: string;
  resume: string;
  restart: string;
  back: string;
  tracks: string;
  autoplay: string;
  audio: string;
  subtitles: string;
  noSubtitles: string;
  subtitlesFailed: string;
  originalVersion: string;
  forced: string;
  hearingImpaired: string;
  unknownLanguage: string;
  channels: string;
  season: string;
  episode: string;
  seasons: string;
  episodes: string;
  cast: string;
  directors: string;
  creators: string;
  titleCountOne: string;
  titleCountOther: string;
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
    signOutOf: 'Sign out {name}',
    accounts: 'Accounts',
    accountMenu: '{name}, switch account',
    addAccount: 'Add an account',
    chooseAccount: 'Choose an account',
    currentAccount: 'Current account',
    retry: 'Retry',
    loading: 'Loading…',
    tagline: 'Your videos, simply',
    signInTitle: 'Sign in to your media server',
    httpWarning: 'HTTP is unencrypted: trusted local networks only. Prefer HTTPS.',
    phone: 'Phone',
    phoneTitle: 'Sign in with your phone',
    phoneScan: 'Scan this QR code with a phone signed in to Plys, then approve the sign-in.',
    phoneManual: 'Or open {url} and enter this code:',
    phoneWaiting: 'Waiting for approval…',
    phoneBack: 'Use a password instead',
    phoneQr: 'QR code to sign in from a phone',
    home: 'Home',
    search: 'Search',
    searchLabel: 'Search movies, TV shows and videos',
    searchHint: 'Type at least {count} characters to search.',
    noMatch: 'No title matches “{query}”.',
    seeAll: 'See all {count}',
    movies: 'Movies',
    series: 'Series',
    other: 'Other videos',
    continueWatching: 'Continue watching',
    nextUp: 'Next episodes',
    recentMovies: 'Recently added movies',
    recentSeries: 'Recently added series',
    recentOther: 'Recently added videos',
    timeLeft: '{time} left',
    partial: '{count} servers unavailable or incompatible.',
    partialNamed: 'Servers unavailable or incompatible: {names}.',
    empty: 'No content available.',
    sort: 'Sort',
    sortTitle: 'Title',
    sortAdded: 'Date added',
    sortYear: 'Year',
    sortRating: 'TMDB rating',
    filters: 'Filters ({count})',
    filterValue: '{name}: {value}',
    filtersTitle: 'Advanced filters',
    invalidFilters: 'Check the numeric bounds and genre selections.',
    noResults: 'No results.',
    anyValue: 'Any',
    apply: 'Apply',
    reset: 'Reset',
    genres: 'Included genres',
    excludeGenres: 'Excluded genres',
    actors: 'Actors',
    movieCreators: 'Directors',
    seriesCreators: 'Series creators',
    languages: 'Original language',
    movieCountries: 'Production countries',
    seriesCountries: 'Countries of origin',
    year: 'Release year',
    yearMin: 'Year from',
    yearMax: 'Year to',
    runtime: 'Runtime (minutes)',
    runtimeMin: 'Minimum runtime (minutes)',
    runtimeMax: 'Maximum runtime (minutes)',
    votesMin: 'Minimum vote count',
    from: 'From',
    to: 'To',
    minimum: 'Minimum',
    maximum: 'Maximum',
    resolution: 'Resolution',
    sound: 'Sound',
    dtsAll: 'DTS (all)',
    pcm: 'PCM (uncompressed)',
    watched: 'Watched',
    markWatched: 'Mark as watched',
    markUnwatched: 'Mark as unwatched',
    watchlist: 'Watchlist',
    watchlistEmpty: 'Your watchlist is empty. Add movies and series from their page.',
    addToWatchlist: 'Add to watchlist',
    removeFromWatchlist: 'Remove from watchlist',
    nextEpisode: 'Next episode',
    version: 'Version',
    megabytes: '{size} MB',
    gigabytes: '{size} GB',
    decimalMark: '.',
    unavailable: 'No playable version is available.',
    play: 'Play',
    resume: 'Resume at {time}',
    restart: 'Play from the beginning',
    back: 'Back',
    tracks: 'Audio and subtitles',
    autoplay: 'Autoplay',
    audio: 'Audio',
    subtitles: 'Subtitles',
    noSubtitles: 'Off',
    subtitlesFailed: 'The selected subtitles are unavailable. Select another track.',
    originalVersion: 'original',
    forced: 'forced',
    hearingImpaired: 'HI',
    unknownLanguage: 'Unknown language',
    channels: '{count} ch',
    season: 'Season {number}',
    episode: 'Episode {number}',
    seasons: 'Seasons',
    episodes: 'Episodes',
    cast: 'Cast',
    directors: 'Directed by',
    creators: 'Created by',
    titleCountOne: '{count} title',
    titleCountOther: '{count} titles',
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
      playback: 'Playback failed. Check the connection and try again.',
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
    signOutOf: 'Déconnecter {name}',
    accounts: 'Comptes',
    accountMenu: '{name}, changer de compte',
    addAccount: 'Ajouter un compte',
    chooseAccount: 'Choisissez un compte',
    currentAccount: 'Compte actuel',
    retry: 'Réessayer',
    loading: 'Chargement…',
    tagline: 'Vos vidéos, simplement',
    signInTitle: 'Connectez-vous à votre serveur multimédia',
    httpWarning: 'HTTP non chiffré : réseau local sûr uniquement. Préférez HTTPS.',
    phone: 'Téléphone',
    phoneTitle: 'Connexion avec votre téléphone',
    phoneScan: 'Scannez ce QR code avec un téléphone connecté à Plys, puis autorisez la connexion.',
    phoneManual: 'Ou ouvrez {url} et saisissez ce code :',
    phoneWaiting: 'En attente d’autorisation…',
    phoneBack: 'Utiliser un mot de passe',
    phoneQr: 'QR code de connexion depuis un téléphone',
    home: 'Accueil',
    search: 'Rechercher',
    searchLabel: 'Rechercher des films, séries et vidéos',
    searchHint: 'Saisissez au moins {count} caractères pour rechercher.',
    noMatch: 'Aucun titre ne correspond à « {query} ».',
    seeAll: 'Voir les {count}',
    movies: 'Films',
    series: 'Séries',
    other: 'Autres vidéos',
    continueWatching: 'Reprendre la lecture',
    nextUp: 'Épisodes suivants',
    recentMovies: 'Films ajoutés récemment',
    recentSeries: 'Séries ajoutées récemment',
    recentOther: 'Vidéos ajoutées récemment',
    timeLeft: '{time} restantes',
    partial: '{count} serveurs indisponibles ou incompatibles.',
    partialNamed: 'Serveurs indisponibles ou incompatibles : {names}.',
    empty: 'Aucun contenu disponible.',
    sort: 'Trier',
    sortTitle: 'Titre',
    sortAdded: 'Date d’ajout',
    sortYear: 'Année',
    sortRating: 'Note TMDB',
    filters: 'Filtres ({count})',
    filterValue: '{name} : {value}',
    filtersTitle: 'Filtres avancés',
    invalidFilters: 'Vérifiez les bornes numériques et les genres sélectionnés.',
    noResults: 'Aucun résultat.',
    anyValue: 'Indifférent',
    apply: 'Appliquer',
    reset: 'Réinitialiser',
    genres: 'Genres inclus',
    excludeGenres: 'Genres exclus',
    actors: 'Acteurs',
    movieCreators: 'Réalisateurs',
    seriesCreators: 'Créateurs des séries',
    languages: 'Langue originale',
    movieCountries: 'Pays de production',
    seriesCountries: 'Pays d’origine',
    year: 'Année de sortie',
    yearMin: 'Année à partir de',
    yearMax: 'Année jusqu’à',
    runtime: 'Durée (minutes)',
    runtimeMin: 'Durée minimale (minutes)',
    runtimeMax: 'Durée maximale (minutes)',
    votesMin: 'Nombre minimal de votes',
    from: 'À partir de',
    to: 'Jusqu’à',
    minimum: 'Minimum',
    maximum: 'Maximum',
    resolution: 'Résolution',
    sound: 'Son',
    dtsAll: 'DTS (tous)',
    pcm: 'PCM (non compressé)',
    watched: 'Vu',
    markWatched: 'Marquer comme vu',
    markUnwatched: 'Marquer comme non vu',
    watchlist: 'Ma liste',
    watchlistEmpty: 'Votre liste est vide. Ajoutez des films et des séries depuis leur fiche.',
    addToWatchlist: 'Ajouter à ma liste',
    removeFromWatchlist: 'Retirer de ma liste',
    nextEpisode: 'Épisode suivant',
    version: 'Version',
    megabytes: '{size} Mo',
    gigabytes: '{size} Go',
    decimalMark: ',',
    unavailable: 'Aucune version lisible disponible.',
    play: 'Lire',
    resume: 'Reprendre à {time}',
    restart: 'Lire depuis le début',
    back: 'Retour',
    tracks: 'Audio et sous-titres',
    autoplay: 'Enchaîner',
    audio: 'Audio',
    subtitles: 'Sous-titres',
    noSubtitles: 'Sans sous-titres',
    subtitlesFailed: 'Les sous-titres sélectionnés ne sont pas disponibles. Choisissez une autre piste.',
    originalVersion: 'VO',
    forced: 'forcés',
    hearingImpaired: 'SME',
    unknownLanguage: 'Langue inconnue',
    channels: '{count} canaux',
    season: 'Saison {number}',
    episode: 'Épisode {number}',
    seasons: 'Saisons',
    episodes: 'Épisodes',
    cast: 'Acteurs',
    directors: 'Réalisation',
    creators: 'Création',
    titleCountOne: '{count} titre',
    titleCountOther: '{count} titres',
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
      playback: 'Échec de lecture. Vérifiez la connexion et réessayez.',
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
    signOutOf: 'Desconectar {name}',
    accounts: 'Contas',
    accountMenu: '{name}, trocar de conta',
    addAccount: 'Adicionar uma conta',
    chooseAccount: 'Escolha uma conta',
    currentAccount: 'Conta atual',
    retry: 'Tentar novamente',
    loading: 'Carregando…',
    tagline: 'Seus vídeos, simplesmente',
    signInTitle: 'Entre no seu servidor de mídia',
    httpWarning: 'HTTP sem criptografia: só em rede local confiável. Prefira HTTPS.',
    phone: 'Celular',
    phoneTitle: 'Entrar com o seu celular',
    phoneScan: 'Escaneie este QR code com um celular conectado ao Plys e autorize a conexão.',
    phoneManual: 'Ou abra {url} e digite este código:',
    phoneWaiting: 'Aguardando autorização…',
    phoneBack: 'Usar uma senha',
    phoneQr: 'QR code para entrar pelo celular',
    home: 'Início',
    search: 'Buscar',
    searchLabel: 'Buscar filmes, séries e vídeos',
    searchHint: 'Digite pelo menos {count} caracteres para buscar.',
    noMatch: 'Nenhum título corresponde a “{query}”.',
    seeAll: 'Ver todos os {count}',
    movies: 'Filmes',
    series: 'Séries',
    other: 'Outros vídeos',
    continueWatching: 'Continuar assistindo',
    nextUp: 'Próximos episódios',
    recentMovies: 'Filmes adicionados recentemente',
    recentSeries: 'Séries adicionadas recentemente',
    recentOther: 'Vídeos adicionados recentemente',
    timeLeft: 'Faltam {time}',
    partial: '{count} servidores indisponíveis ou incompatíveis.',
    partialNamed: 'Servidores indisponíveis ou incompatíveis: {names}.',
    empty: 'Nenhum conteúdo disponível.',
    sort: 'Ordenar',
    sortTitle: 'Título',
    sortAdded: 'Data de adição',
    sortYear: 'Ano',
    sortRating: 'Nota no TMDB',
    filters: 'Filtros ({count})',
    filterValue: '{name}: {value}',
    filtersTitle: 'Filtros avançados',
    invalidFilters: 'Verifique os limites numéricos e a seleção de gêneros.',
    noResults: 'Nenhum resultado.',
    anyValue: 'Qualquer',
    apply: 'Aplicar',
    reset: 'Redefinir',
    genres: 'Gêneros incluídos',
    excludeGenres: 'Gêneros excluídos',
    actors: 'Atores',
    movieCreators: 'Diretores',
    seriesCreators: 'Criadores da série',
    languages: 'Idioma original',
    movieCountries: 'Países de produção',
    seriesCountries: 'Países de origem',
    year: 'Ano de lançamento',
    yearMin: 'Ano a partir de',
    yearMax: 'Ano até',
    runtime: 'Duração (minutos)',
    runtimeMin: 'Duração mínima (minutos)',
    runtimeMax: 'Duração máxima (minutos)',
    votesMin: 'Número mínimo de votos',
    from: 'A partir de',
    to: 'Até',
    minimum: 'Mínimo',
    maximum: 'Máximo',
    resolution: 'Resolução',
    sound: 'Áudio',
    dtsAll: 'DTS (todos)',
    pcm: 'PCM (sem compressão)',
    watched: 'Assistido',
    markWatched: 'Marcar como assistido',
    markUnwatched: 'Marcar como não assistido',
    watchlist: 'Minha lista',
    watchlistEmpty: 'Sua lista está vazia. Adicione filmes e séries a partir da página deles.',
    addToWatchlist: 'Adicionar à minha lista',
    removeFromWatchlist: 'Remover da minha lista',
    nextEpisode: 'Próximo episódio',
    version: 'Versão',
    megabytes: '{size} MB',
    gigabytes: '{size} GB',
    decimalMark: ',',
    unavailable: 'Nenhuma versão reproduzível está disponível.',
    play: 'Reproduzir',
    resume: 'Retomar em {time}',
    restart: 'Reproduzir do início',
    back: 'Voltar',
    tracks: 'Áudio e legendas',
    autoplay: 'Reprodução automática',
    audio: 'Áudio',
    subtitles: 'Legendas',
    noSubtitles: 'Desativadas',
    subtitlesFailed: 'As legendas selecionadas não estão disponíveis. Escolha outra faixa.',
    originalVersion: 'original',
    forced: 'forçada',
    hearingImpaired: 'SDH',
    unknownLanguage: 'Idioma desconhecido',
    channels: '{count} canais',
    season: 'Temporada {number}',
    episode: 'Episódio {number}',
    seasons: 'Temporadas',
    episodes: 'Episódios',
    cast: 'Elenco',
    directors: 'Direção de',
    creators: 'Criado por',
    titleCountOne: '{count} título',
    titleCountOther: '{count} títulos',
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
      playback: 'Falha na reprodução. Verifique a conexão e tente novamente.',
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

/** The language of the texts, which the tracks follow by default. */
export const uiLanguage = t === messages.fr ? 'fr' : t === messages.en ? 'en' : 'pt';

export const fill = (text: string, values: Record<string, string | number>) =>
  text.replace(/\{(\w+)\}/g, (match, name) => String(values[name] ?? match));

/** "1 title", "12 titles". French and Portuguese also use the singular for zero. */
export function titleCount(count: number, texts = t): string {
  const one = count === 1 || (count === 0 && texts !== messages.en);
  return fill(one ? texts.titleCountOne : texts.titleCountOther, {count});
}

export const errorMessage = (error: ClientError, texts = t) =>
  fill(texts.errors[error.failure], {status: error.status});
