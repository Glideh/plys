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

const MOSAIC_SIZE = 3
const posters = ref<string[]>([])

const gradients: Record<LibraryKind, string> = {
  movies: 'from-accent-500/30 via-sky-700/20 to-indigo-800/30',
  series: 'from-indigo-400/30 via-violet-600/20 to-slate-700/30',
  other: 'from-rose-400/25 via-pink-700/15 to-slate-700/30',
}

onMounted(async () => {
  try {
    const page = await catalogApi.list(props.library.id, { sort: 'added', limit: MOSAIC_SIZE })
    posters.value = page.items.map((it) => it.posterUrl).filter((url) => url !== null)
  } catch {
    // Only decorative: the gradient stays.
  }
})
</script>

<template>
  <div class="relative flex h-18 items-stretch overflow-hidden rounded-xl border border-white/10 bg-surface-900 transition hover:border-white/25 sm:h-25">
    <RouterLink
      :to="{ name: 'library', params: { id: library.id } }"
      class="flex min-w-0 flex-1 items-stretch rounded-xl focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none focus-visible:ring-inset"
    >
      <span :class="gradients[library.kind]" class="grid w-24 shrink-0 grid-cols-3 gap-0.5 bg-gradient-to-br sm:w-32" aria-hidden="true">
        <img v-for="url in posters" :key="url" :src="url" alt="" loading="lazy" decoding="async" class="size-full min-h-0 object-cover" />
      </span>
      <span class="flex min-w-0 flex-col justify-center px-3 sm:px-4">
        <span class="truncate font-bold" :title="library.name">{{ library.name }}</span>
        <span class="line-clamp-2 text-xs text-slate-400">{{ summary(library) }}</span>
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
      :class="library.pinned ? 'bg-accent-500 text-surface-950' : 'text-slate-400 hover:bg-white/5 hover:text-white'"
      class="mr-2 grid size-9 shrink-0 place-items-center self-center rounded-lg transition focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none disabled:opacity-50"
      @click="$emit('togglePin')"
    >
      <component :is="library.pinned ? PinOff : Pin" class="size-4" aria-hidden="true" />
    </button>
  </div>
</template>
