<script setup lang="ts">
import { ref, watch } from 'vue'

/**
 * Frames are 2:3, or 16:9 when `landscape`. An image clearly wider than a poster frame, or narrower than a landscape
 * one, is shown whole over a blurred copy of itself instead of being cropped.
 */
const MAX_POSTER_RATIO = 0.72
const MIN_LANDSCAPE_RATIO = 1.2

const props = defineProps<{ src: string; alt: string; landscape?: boolean }>()
const whole = ref(false)
watch(() => props.src, () => (whole.value = false))

function onLoad(event: Event) {
  const { naturalWidth, naturalHeight } = event.target as HTMLImageElement
  if (!naturalHeight) return
  const ratio = naturalWidth / naturalHeight
  whole.value = props.landscape ? ratio < MIN_LANDSCAPE_RATIO : ratio > MAX_POSTER_RATIO
}
</script>

<template>
  <div class="relative size-full overflow-hidden">
    <img v-if="whole" :src="src" alt="" aria-hidden="true" class="absolute inset-0 size-full scale-125 object-cover blur-xl brightness-50" />
    <img
      :src="src"
      :alt="alt"
      loading="lazy"
      decoding="async"
      :class="whole ? 'object-contain' : 'object-cover'"
      class="relative size-full"
      @load="onLoad"
    />
  </div>
</template>
