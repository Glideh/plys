<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Pin, PinOff } from '@lucide/vue'
import { useI18n } from 'vue-i18n'
import { catalogApi } from '@/api/catalog'
import type { Library, LibraryKind } from '@/api/libraries'
import { useLibrarySummary } from '@/composables/useLibrarySummary'

const props = defineProps<{ library: Library; saving: boolean }>()
defineEmits<{ togglePin: [] }>()
const { t } = useI18n()
const summary = useLibrarySummary()

const LATEST_SIZE = 3
const posters = ref<string[]>([])

const gradients: Record<LibraryKind, string> = {
  movies: 'from-accent-500/30 via-sky-700/20 to-indigo-800/30',
  series: 'from-indigo-400/30 via-violet-600/20 to-slate-700/30',
  other: 'from-rose-400/25 via-pink-700/15 to-slate-700/30',
}

onMounted(async () => {
  try {
    const page = await catalogApi.list(props.library.id, { sort: 'added', limit: LATEST_SIZE })
    posters.value = page.items.map((it) => it.posterUrl).filter((url) => url !== null)
  } catch {
    // Only decorative: the gradient stays.
  }
})
</script>

<template>
  <div :class="gradients[library.kind]" class="relative h-25 overflow-hidden rounded-xl border border-white/10 bg-surface-900 bg-gradient-to-br transition hover:border-white/25">
    <RouterLink
      :to="{ name: 'library', params: { id: library.id } }"
      class="flex size-full gap-3 rounded-xl pr-3 focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none focus-visible:ring-inset"
    >
      <span class="min-w-0 flex-1 self-end pb-2.5 pl-4">
        <span class="block truncate font-bold" :title="library.name">{{ library.name }}</span>
        <span class="line-clamp-2 text-xs leading-4 text-slate-300">{{ summary(library) }}</span>
      </span>
      <!-- The newest title comes first, in front. Posters run off the bottom of the card, thumbnails fit in it. -->
      <span class="isolate flex shrink-0 flex-row-reverse items-start pt-2.5" aria-hidden="true">
        <img
          v-for="url in posters"
          :key="url"
          :src="url"
          alt=""
          loading="lazy"
          decoding="async"
          :class="library.kind === 'other' ? 'aspect-video w-24 not-last:-ml-20' : 'aspect-[2/3] w-16 not-last:-ml-10'"
          class="relative shrink-0 rounded-md object-cover shadow-lg shadow-black/50 first:z-2 nth-2:z-1 nth-2:mt-2 nth-3:mt-4"
        />
      </span>
    </RouterLink>
    <button
      v-if="library.pinned !== undefined"
      type="button"
      role="switch"
      :aria-checked="!!library.pinned"
      :aria-label="t('home.pinLibrary', { name: library.name })"
      :title="t(library.pinned ? 'home.unpin' : 'home.pin')"
      :disabled="saving"
      :class="library.pinned ? 'bg-accent-500 text-surface-950' : 'text-slate-300 hover:bg-surface-950/60 hover:text-white'"
      class="absolute top-2.5 left-2.5 grid size-6 place-items-center rounded-md transition focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none disabled:opacity-50"
      @click="$emit('togglePin')"
    >
      <component :is="library.pinned ? PinOff : Pin" class="size-3.5" aria-hidden="true" />
    </button>
  </div>
</template>
