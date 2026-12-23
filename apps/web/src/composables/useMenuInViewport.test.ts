import { describe, expect, it } from 'vitest'
import { menuMaxWidth, viewportShift } from './useMenuInViewport'

describe('viewportShift', () => {
  it('leaves a box that already fits untouched', () => {
    expect(viewportShift(100, 356, 1024)).toBe(0)
  })

  it('pulls back a box that overflows on the right', () => {
    // 256px menu opening at x=200 on a 360px wide phone: right edge must stop at 352.
    expect(viewportShift(200, 456, 360)).toBe(-104)
  })

  it('pushes a box that overflows on the left', () => {
    expect(viewportShift(-50, 206, 360)).toBe(58)
  })

  it('keeps the left edge visible when the box is wider than the viewport', () => {
    expect(viewportShift(100, 500, 300)).toBe(-92)
  })

  it('honours a custom margin', () => {
    expect(viewportShift(200, 456, 360, 0)).toBe(-96)
  })
})

describe('menuMaxWidth', () => {
  it('leaves the margin on both sides of the width that excludes the scrollbar', () => {
    // 320px window with a 15px classic scrollbar: clientWidth is 305, not the 320 of 100vw.
    expect(menuMaxWidth(305)).toBe(289)
    expect(viewportShift(8, 8 + menuMaxWidth(305), 305)).toBe(0)
  })

  it('never goes negative', () => {
    expect(menuMaxWidth(10)).toBe(0)
  })
})
