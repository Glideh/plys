import { nextTick, onUnmounted, ref, watch, type Ref } from 'vue'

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

/**
 * Keeps a dropdown menu inside the viewport horizontally while it is open: it returns a
 * translateX style to bind on the menu, recomputed when it opens and when the window resizes.
 */
export function useMenuInViewport(menu: Ref<HTMLElement | null>, open: Ref<boolean>) {
  const style = ref<Record<string, string>>({})
  let shift = 0

  function place() {
    const el = menu.value
    if (!el) return
    const rect = el.getBoundingClientRect()
    // The measured box already includes the current shift: remove it to get the natural position.
    const left = rect.left - shift
    shift = viewportShift(left, left + rect.width, document.documentElement.clientWidth)
    style.value = shift ? { transform: `translateX(${shift}px)` } : {}
  }

  function onResize() {
    if (open.value) place()
  }

  watch(open, async (isOpen) => {
    if (isOpen) {
      shift = 0
      style.value = {}
      await nextTick()
      place()
      window.addEventListener('resize', onResize)
    } else {
      window.removeEventListener('resize', onResize)
    }
  })
  onUnmounted(() => window.removeEventListener('resize', onResize))

  return style
}
