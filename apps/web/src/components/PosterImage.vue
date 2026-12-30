<script setup lang="ts">
import { ref, watch } from 'vue'

/** Posters are 2:3. An image clearly wider than that is shown whole over a blurred copy of itself instead of being cropped. */
const MAX_POSTER_RATIO = 0.72

const props = defineProps<{ src: string; alt: string }>()
const wide = ref(false)
watch(() => props.src, () => (wide.value = false))

function onLoad(event: Event) {
  const { naturalWidth, naturalHeight } = event.target as HTMLImageElement
  wide.value = naturalHeight > 0 && naturalWidth / naturalHeight > MAX_POSTER_RATIO
}
</script>

<template>
  <div class="relative size-full overflow-hidden">
    <img v-if="wide" :src="src" alt="" aria-hidden="true" class="absolute inset-0 size-full scale-125 object-cover blur-xl brightness-50" />
    <img
      :src="src"
      :alt="alt"
      loading="lazy"
      decoding="async"
      :class="wide ? 'object-contain' : 'object-cover'"
      class="relative size-full"
      @load="onLoad"
    />
  </div>
</template>
