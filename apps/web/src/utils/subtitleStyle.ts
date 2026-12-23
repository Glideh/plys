/** Subtitle rendering chosen in the player, kept in this browser only. The keys match the Android and iOS clients. */
export const SUBTITLE_SIZES = ['small', 'medium', 'large', 'xlarge'] as const
/** Nunito weights, from its variable weight axis. */
export const SUBTITLE_WEIGHTS = ['regular', 'semibold', 'bold', 'extrabold'] as const
/** A dark box behind the text, or a black outline around the letters, its thickness proportional to the text size. */
export const SUBTITLE_BACKGROUNDS = ['box', 'outline-thin', 'outline-medium', 'outline-thick'] as const

export type SubtitleSize = (typeof SUBTITLE_SIZES)[number]
export type SubtitleWeight = (typeof SUBTITLE_WEIGHTS)[number]
export type SubtitleBackground = (typeof SUBTITLE_BACKGROUNDS)[number]
export interface SubtitleStyle {
  size: SubtitleSize
  weight: SubtitleWeight
  background: SubtitleBackground
}

export const SUBTITLE_STYLE_KEY = 'plys.subtitleStyle'
export const DEFAULT_SUBTITLE_STYLE: SubtitleStyle = { size: 'medium', weight: 'extrabold', background: 'outline-thin' }

/** Stored values of older versions: their single outline is the thin one. */
const LEGACY_BACKGROUNDS: Record<string, SubtitleBackground> = { outline: 'outline-thin' }

/** Reads a stored style; an unknown or missing field falls back to the default. */
export function parseSubtitleStyle(raw: string | null): SubtitleStyle {
  let value: Partial<Record<keyof SubtitleStyle, unknown>> = {}
  try {
    const parsed: unknown = JSON.parse(raw ?? 'null')
    if (parsed && typeof parsed === 'object') value = parsed
  } catch {
    // Unreadable preference: use the defaults.
  }
  const background = typeof value.background === 'string' ? (LEGACY_BACKGROUNDS[value.background] ?? value.background) : undefined
  return {
    size: SUBTITLE_SIZES.find((s) => s === value.size) ?? DEFAULT_SUBTITLE_STYLE.size,
    weight: SUBTITLE_WEIGHTS.find((w) => w === value.weight) ?? DEFAULT_SUBTITLE_STYLE.weight,
    background: SUBTITLE_BACKGROUNDS.find((b) => b === background) ?? DEFAULT_SUBTITLE_STYLE.background,
  }
}

export function loadSubtitleStyle(): SubtitleStyle {
  try {
    return parseSubtitleStyle(localStorage.getItem(SUBTITLE_STYLE_KEY))
  } catch {
    return { ...DEFAULT_SUBTITLE_STYLE }
  }
}

export function saveSubtitleStyle(style: SubtitleStyle) {
  try {
    localStorage.setItem(SUBTITLE_STYLE_KEY, JSON.stringify(style))
  } catch {
    // Storage unavailable: the choice lasts until the page is left.
  }
}

/** Classes on the video element that the `::cue` rules of style.css read. */
export function subtitleClasses(style: SubtitleStyle): string[] {
  return [`subs-${style.size}`, `subs-${style.weight}`, `subs-${style.background}`]
}
