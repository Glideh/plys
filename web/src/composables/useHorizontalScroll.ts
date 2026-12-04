import { onScopeDispose, ref, watch, type Ref } from 'vue'

export function useHorizontalScroll(target: Ref<HTMLElement | null>) {
  const canPrevious = ref(false)
  const canNext = ref(false)

  function update() {
    const el = target.value
    canPrevious.value = !!el && el.scrollLeft > 1
    canNext.value = !!el && el.scrollWidth - el.clientWidth - el.scrollLeft > 1
  }

  function scroll(direction: -1 | 1) {
    const el = target.value
    if (!el || !el.children.length) return
    const style = getComputedStyle(el)
    const paddingLeft = parseFloat(style.paddingLeft) || 0
    const paddingRight = parseFloat(style.paddingRight) || 0
    const children = Array.from(el.children)
    const first = children[0]!.getBoundingClientRect()
    const stride = children[1]
      ? children[1].getBoundingClientRect().left - first.left
      : first.width
    if (stride <= 0) return
    const count = Math.max(1, Math.floor((el.clientWidth - paddingLeft - paddingRight + stride - first.width) / stride))
    const index = Math.round(el.scrollLeft / stride) + direction * count
    el.scrollTo({
      left: Math.max(0, Math.min(index * stride, el.scrollWidth - el.clientWidth)),
      behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth',
    })
  }

  const stop = watch(target, (el, _, onCleanup) => {
    if (!el) return
    const resize = new ResizeObserver(update)
    const observe = () => {
      resize.disconnect()
      resize.observe(el)
      for (const child of el.children) resize.observe(child)
      update()
    }
    const mutation = new MutationObserver(observe)
    mutation.observe(el, { childList: true })
    el.addEventListener('scroll', update, { passive: true })
    observe()
    onCleanup(() => {
      resize.disconnect()
      mutation.disconnect()
      el.removeEventListener('scroll', update)
    })
  }, { flush: 'post', immediate: true })
  onScopeDispose(stop)

  return { canPrevious, canNext, scroll }
}
