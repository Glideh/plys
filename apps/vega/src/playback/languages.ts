/** ISO 639-1 code: the ISO 639-2 codes found in files, then the name in English, French and Brazilian Portuguese. */
const LANGUAGES: Record<string, [codes: string, en: string, fr: string, pt: string]> = {
  fr: ['fre fra', 'French', 'Français', 'Francês'],
  en: ['eng', 'English', 'Anglais', 'Inglês'],
  de: ['ger deu', 'German', 'Allemand', 'Alemão'],
  es: ['spa', 'Spanish', 'Espagnol', 'Espanhol'],
  it: ['ita', 'Italian', 'Italien', 'Italiano'],
  ja: ['jpn', 'Japanese', 'Japonais', 'Japonês'],
  ko: ['kor', 'Korean', 'Coréen', 'Coreano'],
  zh: ['chi zho', 'Chinese', 'Chinois', 'Chinês'],
  pt: ['por', 'Portuguese', 'Portugais', 'Português'],
  ru: ['rus', 'Russian', 'Russe', 'Russo'],
  ar: ['ara', 'Arabic', 'Arabe', 'Árabe'],
  hi: ['hin', 'Hindi', 'Hindi', 'Hindi'],
  nl: ['dut nld', 'Dutch', 'Néerlandais', 'Holandês'],
  sv: ['swe', 'Swedish', 'Suédois', 'Sueco'],
  da: ['dan', 'Danish', 'Danois', 'Dinamarquês'],
  no: ['nor', 'Norwegian', 'Norvégien', 'Norueguês'],
  fi: ['fin', 'Finnish', 'Finnois', 'Finlandês'],
  pl: ['pol', 'Polish', 'Polonais', 'Polonês'],
  tr: ['tur', 'Turkish', 'Turc', 'Turco'],
  el: ['gre ell', 'Greek', 'Grec', 'Grego'],
  he: ['heb', 'Hebrew', 'Hébreu', 'Hebraico'],
  th: ['tha', 'Thai', 'Thaï', 'Tailandês'],
  cs: ['cze ces', 'Czech', 'Tchèque', 'Tcheco'],
  hu: ['hun', 'Hungarian', 'Hongrois', 'Húngaro'],
  ro: ['rum ron', 'Romanian', 'Roumain', 'Romeno'],
  uk: ['ukr', 'Ukrainian', 'Ukrainien', 'Ucraniano'],
  vi: ['vie', 'Vietnamese', 'Vietnamien', 'Vietnamita'],
  id: ['ind', 'Indonesian', 'Indonésien', 'Indonésio'],
  fa: ['per fas', 'Persian', 'Persan', 'Persa'],
  bg: ['bul', 'Bulgarian', 'Bulgare', 'Búlgaro'],
  hr: ['hrv', 'Croatian', 'Croate', 'Croata'],
  sr: ['srp', 'Serbian', 'Serbe', 'Sérvio'],
  sk: ['slo slk', 'Slovak', 'Slovaque', 'Eslovaco'],
  sl: ['slv', 'Slovenian', 'Slovène', 'Esloveno'],
  et: ['est', 'Estonian', 'Estonien', 'Estoniano'],
  lv: ['lav', 'Latvian', 'Letton', 'Letão'],
  lt: ['lit', 'Lithuanian', 'Lituanien', 'Lituano'],
  is: ['ice isl', 'Icelandic', 'Islandais', 'Islandês'],
  ca: ['cat', 'Catalan', 'Catalan', 'Catalão'],
  ms: ['may msa', 'Malay', 'Malais', 'Malaio'],
  ta: ['tam', 'Tamil', 'Tamoul', 'Tâmil'],
  te: ['tel', 'Telugu', 'Télougou', 'Télugo'],
};

const TWO_LETTERS = new Map(
  Object.entries(LANGUAGES).flatMap(([key, [codes]]) => codes.split(' ').map((code) => [code, key] as const)),
);

/**
 * A language code reduced to what two tracks in the same language share: "fre", "fra", "fr" and "fr-CA" all give "fr".
 * Null when the language is blank or undetermined.
 */
export function languageKey(code: string | null | undefined): string | null {
  const base = code?.trim().split(/[-_]/)[0]?.toLowerCase();
  if (!base || base === 'und') {
    return null;
  }
  return TWO_LETTERS.get(base) ?? base;
}

/** The name of a language in the one of the app; the JavaScript engine of Vega has no `Intl.DisplayNames`. */
export function languageName(code: string | null | undefined, ui: string): string | null {
  const key = languageKey(code);
  if (!key) {
    return null;
  }
  const names = LANGUAGES[key];
  if (!names) {
    return key.toUpperCase();
  }
  const name = names[{fr: 2, pt: 3}[ui] ?? 1];
  const region = code!.trim().split(/[-_]/)[1];
  return region ? `${name} (${region.toUpperCase()})` : name;
}
