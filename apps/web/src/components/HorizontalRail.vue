<script setup lang="ts">
import { useId, useTemplateRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import { useHorizontalScroll } from '@/composables/useHorizontalScroll'

defineProps<{ label: string; listClass?: string }>()
const { t } = useI18n()
const id = useId()
const list = useTemplateRef<HTMLUListElement>('list')
const previous = useTemplateRef<HTMLButtonElement>('previous')
const next = useTemplateRef<HTMLButtonElement>('next')
const { canPrevious, canNext, scroll } = useHorizontalScroll(list)

// An arrow goes away at its end of the rail: the keyboard focus it held moves to the list.
watch([canPrevious, canNext], ([back, forward]) => {
  const focused = document.activeElement
  if (!focused) return
  if ((focused === previous.value && !back) || (focused === next.value && !forward)) list.value?.focus({ preventScroll: true })
})

const buttonClass = 'pointer-events-auto flex size-10 shrink-0 items-center justify-center rounded-full border border-white/20 bg-surface-900/95 p-0 leading-none text-slate-100 shadow-lg shadow-black/50 transition hover:bg-surface-700'
</script>

<template>
  <div class="relative min-w-0">
    <!-- Touch screens swipe the rail: arrows would only cover the posters. -->
    <div v-if="canPrevious || canNext" class="pointer-events-none absolute inset-0 z-10 flex items-center justify-between pointer-coarse:hidden" role="group" :aria-label="label">
      <button v-if="canPrevious" ref="previous" type="button" :class="buttonClass" :aria-label="t('common.previousItems')" :title="t('common.previousItems')" :aria-controls="id" @click="scroll(-1)">
        <ChevronLeft class="block size-5 shrink-0" aria-hidden="true" />
      </button>
      <button v-if="canNext" ref="next" type="button" :class="buttonClass" class="ml-auto" :aria-label="t('common.nextItems')" :title="t('common.nextItems')" :aria-controls="id" @click="scroll(1)">
        <ChevronRight class="block size-5 shrink-0" aria-hidden="true" />
      </button>
    </div>
    <ul :id="id" ref="list" :aria-label="label" tabindex="0" class="horizontal-rail flex gap-4 overflow-x-auto" :class="listClass">
      <slot />
    </ul>
  </div>
</template>
