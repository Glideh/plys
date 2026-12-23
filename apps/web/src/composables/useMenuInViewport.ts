import { nextTick, onUnmounted, watch, type Ref } from 'vue'

/** Gap kept between a menu and the viewport edges, in pixels. */
export const VIEWPORT_MARGIN = 8

/**
 * Horizontal shift that brings the box [left, right] inside [margin, viewportWidth - margin].
 * When the box is wider than the available space, its left edge is kept visible.
 */
export function viewportShift(left: number, right: number, viewportWidth: number, margin = VIEWPORT_MARGIN): number {
  const minLeft = margin
  const maxRight = viewportWidth - margin
  if (right - left > maxRight - minLeft) return minLeft - left
  if (right > maxRight) return maxRight - right
  if (left < minLeft) return minLeft - left
  return 0
}

/** Widest a menu may be so that it fits between the viewport margins. */
export function menuMaxWidth(viewportWidth: number, margin = VIEWPORT_MARGIN): number {
  return Math.max(0, viewportWidth - 2 * margin)
}

/**
 * Keeps a dropdown menu inside the viewport horizontally while it is open, placing it again when
 * it opens and when the window resizes.
 *
 * The width available is the root element's clientWidth, which excludes the vertical scrollbar
 * (100vw includes it, so a menu capped at 100vw could still end under the scrollbar and make the
 * page scroll sideways). The menu is moved with its margins rather than a transform, so its layout
 * box itself sits inside the viewport and nothing outside it adds to the page's scrollable width.
 */
export function useMenuInViewport(menu: Ref<HTMLElement | null>, open: Ref<boolean>) {
  function place() {
    const el = menu.value
    if (!el) return
    const viewportWidth = document.documentElement.clientWidth
    el.style.marginLeft = ''
    el.style.marginRight = ''
    el.style.maxWidth = `${menuMaxWidth(viewportWidth)}px`
    const rect = el.getBoundingClientRect()
    const shift = viewportShift(rect.left, rect.right, viewportWidth)
    if (!shift) return
    // Only the margin on the anchored side moves an absolutely positioned box: setting both
    // works for menus anchored to the left (left-0) as well as to the right (right-0).
    el.style.marginLeft = `${shift}px`
    el.style.marginRight = `${-shift}px`
  }

  function onResize() {
    if (open.value) place()
  }

  watch(open, async (isOpen) => {
    if (isOpen) {
      await nextTick()
      place()
      window.addEventListener('resize', onResize)
    } else {
      window.removeEventListener('resize', onResize)
    }
  })
  onUnmounted(() => window.removeEventListener('resize', onResize))
}
