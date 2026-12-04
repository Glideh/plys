import { afterEach, describe, expect, it, vi } from 'vitest'
import { effectScope, ref } from 'vue'
import { useHorizontalScroll } from './useHorizontalScroll'

describe('useHorizontalScroll', () => {
  let scope = effectScope()

  afterEach(() => {
    scope.stop()
    vi.unstubAllGlobals()
  })

  function setup(width = 600, contentWidth = 1600) {
    let resize = () => {}
    let mutate = () => {}
    vi.stubGlobal('ResizeObserver', class {
      constructor(callback: () => void) { resize = callback }
      observe() {}
      disconnect() {}
    })
    vi.stubGlobal('MutationObserver', class {
      constructor(callback: () => void) { mutate = callback }
      observe() {}
      disconnect() {}
    })
    vi.stubGlobal('getComputedStyle', () => ({ paddingLeft: '32px', paddingRight: '32px' }))
    vi.stubGlobal('matchMedia', () => ({ matches: false }))
    const scrollTo = vi.fn()
    const listeners = new Map<string, () => void>()
    const el = {
      clientWidth: width,
      scrollWidth: contentWidth,
      scrollLeft: 0,
      children: [0, 180].map((left) => ({ getBoundingClientRect: () => ({ left, width: 160 }) })),
      scrollTo,
      addEventListener: (event: string, callback: () => void) => listeners.set(event, callback),
      removeEventListener: (event: string) => listeners.delete(event),
    }
    const target = new EventTarget() as HTMLElement
    for (const key of ['clientWidth', 'scrollWidth', 'scrollLeft'] as const) {
      Object.defineProperty(target, key, { get: () => el[key] })
    }
    Object.defineProperties(target, {
      children: { value: el.children },
      scrollTo: { value: scrollTo },
      addEventListener: { value: el.addEventListener },
      removeEventListener: { value: el.removeEventListener },
    })
    scope = effectScope()
    const scroll = scope.run(() => useHorizontalScroll(ref(target)))!
    return { el, scrollTo, scroll, resize: () => resize(), mutate: () => mutate(), nativeScroll: () => listeners.get('scroll')!(), stop: () => scope.stop(), listeners }
  }

  it('moves by whole visible cards, excluding padding and including gaps', () => {
    const { scroll, scrollTo, el, stop } = setup()
    scroll.scroll(1)
    expect(scrollTo).toHaveBeenLastCalledWith({ left: 540, behavior: 'smooth' })
    el.scrollLeft = 540
    scroll.scroll(-1)
    expect(scrollTo).toHaveBeenLastCalledWith({ left: 0, behavior: 'smooth' })
    stop()
  })

  it('clamps both ends, advances on narrow screens and respects reduced motion', () => {
    const { scroll, scrollTo, el, stop } = setup(200, 500)
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    scroll.scroll(-1)
    expect(scrollTo).toHaveBeenLastCalledWith({ left: 0, behavior: 'instant' })
    scroll.scroll(1)
    expect(scrollTo).toHaveBeenLastCalledWith({ left: 180, behavior: 'instant' })
    el.scrollLeft = 180
    scroll.scroll(1)
    expect(scrollTo).toHaveBeenLastCalledWith({ left: 300, behavior: 'instant' })
    stop()
  })

  it('updates controls after native scrolling, resizing and content changes, and cleans up', () => {
    const { scroll, el, nativeScroll, resize, mutate, stop, listeners } = setup()
    expect([scroll.canPrevious.value, scroll.canNext.value]).toEqual([false, true])
    el.scrollLeft = 1000
    nativeScroll()
    expect([scroll.canPrevious.value, scroll.canNext.value]).toEqual([true, false])
    el.clientWidth = 400
    resize()
    expect(scroll.canNext.value).toBe(true)
    el.scrollLeft = 0
    el.scrollWidth = 350
    mutate()
    expect([scroll.canPrevious.value, scroll.canNext.value]).toEqual([false, false])
    stop()
    expect(listeners.size).toBe(0)
  })
})
