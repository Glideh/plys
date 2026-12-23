import { describe, expect, it } from 'vitest'
import { DEFAULT_SUBTITLE_STYLE, loadSubtitleStyle, parseSubtitleStyle, saveSubtitleStyle, subtitleClasses } from './subtitleStyle'

describe('parseSubtitleStyle', () => {
  it('reads a stored style', () => {
    expect(parseSubtitleStyle('{"size":"xlarge","weight":"bold","background":"outline-thick"}')).toEqual({
      size: 'xlarge',
      weight: 'bold',
      background: 'outline-thick',
    })
  })
  it('migrates the styles of older versions', () => {
    // Before the weights and the outline thicknesses: extra bold, the outline becomes the thin one, the box stays.
    expect(parseSubtitleStyle('{"size":"large","background":"outline"}')).toEqual({ size: 'large', weight: 'extrabold', background: 'outline-thin' })
    expect(parseSubtitleStyle('{"size":"small","background":"box"}')).toEqual({ size: 'small', weight: 'extrabold', background: 'box' })
  })
  it('falls back to the default for missing, unknown or unreadable values', () => {
    expect(DEFAULT_SUBTITLE_STYLE).toEqual({ size: 'medium', weight: 'extrabold', background: 'outline-thin' })
    expect(parseSubtitleStyle(null)).toEqual(DEFAULT_SUBTITLE_STYLE)
    expect(parseSubtitleStyle('not json')).toEqual(DEFAULT_SUBTITLE_STYLE)
    expect(parseSubtitleStyle('{"size":"huge","weight":"black","background":"blur"}')).toEqual(DEFAULT_SUBTITLE_STYLE)
    expect(parseSubtitleStyle('{"size":"small","background":42}')).toEqual({ size: 'small', weight: 'extrabold', background: 'outline-thin' })
  })
})

describe('subtitle style storage', () => {
  it('uses the default and saves nothing when storage is unavailable', () => {
    // The tests run without a localStorage, like a browser that blocks it.
    expect(() => saveSubtitleStyle({ size: 'large', weight: 'regular', background: 'box' })).not.toThrow()
    expect(loadSubtitleStyle()).toEqual(DEFAULT_SUBTITLE_STYLE)
  })
})

describe('subtitleClasses', () => {
  it('names the size, the weight and the background', () => {
    expect(subtitleClasses({ size: 'small', weight: 'semibold', background: 'outline-medium' })).toEqual([
      'subs-small',
      'subs-semibold',
      'subs-outline-medium',
    ])
  })
})
