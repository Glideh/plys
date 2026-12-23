<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, useId, useTemplateRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'

/**
 * Long text (a synopsis) shown as a few lines with a "Show more" toggle. The toggle only appears
 * when the text is actually cut at the current width, and follows resizes.
 */
const props = withDefaults(defineProps<{ text: string; lines?: number }>(), { lines: 4 })
const { t } = useI18n()
const id = useId()
const el = useTemplateRef<HTMLElement>('el')
const expanded = ref(false)
const truncated = ref(false)

function measure() {
  if (!el.value || expanded.value) return
  truncated.value = el.value.scrollHeight > el.value.clientHeight + 1
}

let observer: ResizeObserver | undefined
onMounted(() => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && el.value) {
    observer = new ResizeObserver(measure)
    observer.observe(el.value)
  }
})
onUnmounted(() => observer?.disconnect())

watch(
  () => props.text,
  async () => {
    expanded.value = false
    await nextTick()
    measure()
  },
)

async function toggle() {
  expanded.value = !expanded.value
  if (!expanded.value) {
    await nextTick()
    measure()
  }
}
</script>

<template>
  <div>
    <p
      :id="id"
      ref="el"
      :class="expanded ? '' : 'overflow-hidden [display:-webkit-box] [-webkit-box-orient:vertical]'"
      :style="expanded ? undefined : { WebkitLineClamp: lines }"
      data-testid="collapsible-text"
    >{{ text }}</p>
    <button
      v-if="truncated || expanded"
      type="button"
      class="mt-1 rounded text-sm font-semibold text-accent-300 transition hover:text-accent-200 focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none"
      :aria-expanded="expanded"
      :aria-controls="id"
      @click="toggle"
    >
      {{ expanded ? t('common.showLess') : t('common.showMore') }}
    </button>
  </div>
</template>
