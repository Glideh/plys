<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { RouterLink, type RouteLocationRaw } from 'vue-router'
import PosterImage from './PosterImage.vue'

const props = defineProps<{
  to: RouteLocationRaw
  title: string
  subtitle?: string | null
  /** Name of the paired server holding the item, shown dimmed. */
  source?: string | null
  imageUrl: string | null
  /** Landscape for personal videos and episodes, portrait for posters. */
  landscape?: boolean
  badge?: string | null
  /** Fraction already watched, shown as a bar. */
  progress?: number | null
  watched?: boolean
  /** Number of items left to watch, shown instead of the check. */
  unwatched?: number | null
  /** The item of the open page: dimmed, labelled and not a link. */
  current?: boolean
}>()

const { t } = useI18n()
const initial = computed(() => props.title.trim().charAt(0).toUpperCase() || '?')
</script>

<template>
  <component
    :is="current ? 'div' : RouterLink"
    :to="current ? undefined : to"
    :aria-current="current ? 'page' : undefined"
    class="group block focus-visible:outline-none"
  >
    <div
      :class="[
        landscape ? 'aspect-video' : 'aspect-[2/3]',
        current ? '' : 'group-hover:-translate-y-1 group-hover:shadow-xl group-hover:shadow-black/50 group-hover:ring-2 group-hover:ring-accent-500/80 group-focus-visible:ring-2 group-focus-visible:ring-accent-400',
      ]"
      class="relative overflow-hidden rounded-xl bg-surface-800 shadow-lg shadow-black/30 ring-1 ring-white/5 transition duration-300"
    >
      <PosterImage v-if="imageUrl && !landscape" :src="imageUrl" :alt="title" :class="{ 'opacity-40 grayscale': current }" />
      <img
        v-else-if="imageUrl"
        :src="imageUrl"
        :alt="title"
        loading="lazy"
        decoding="async"
        :class="{ 'opacity-40 grayscale': current }"
        class="size-full object-cover"
      />
      <div
        v-else
        :class="{ 'opacity-40': current }"
        class="grid size-full place-items-center bg-gradient-to-br from-surface-700 to-surface-900 text-4xl font-black text-white/20"
        aria-hidden="true"
      >
        {{ initial }}
      </div>
      <span
        v-if="badge"
        class="absolute top-2 left-2 rounded-md bg-amber-500/90 px-1.5 py-0.5 text-[10px] font-bold tracking-wide text-surface-950 uppercase"
        :title="t('catalog.unidentified')"
      >
        {{ badge }}
      </span>
      <span
        v-if="unwatched"
        class="absolute top-2 right-2 rounded-md bg-accent-500 px-1.5 py-0.5 text-xs font-bold text-surface-950 shadow"
        :title="t('catalog.unwatchedCount', unwatched)"
      >
        {{ unwatched }}
      </span>
      <span
        v-else-if="watched"
        class="absolute top-2 right-2 grid size-6 place-items-center rounded-full bg-black/60 text-accent-300 shadow"
        :title="t('catalog.watched')"
      >
        <svg viewBox="0 0 24 24" class="size-4" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12l5 5L20 7" /></svg>
      </span>
      <span
        v-if="current"
        class="absolute inset-x-2 bottom-2 rounded-md bg-black/70 px-1.5 py-1 text-center text-xs font-semibold text-white"
      >
        {{ t('catalog.thisMovie') }}
      </span>
      <div v-if="progress" class="absolute inset-x-0 bottom-0 h-1.5 bg-black/60" role="progressbar" :aria-valuenow="Math.round(progress * 100)" aria-valuemin="0" aria-valuemax="100">
        <div class="h-full bg-accent-400" :style="{ width: Math.min(progress, 1) * 100 + '%' }" />
      </div>
    </div>
    <p
      :class="current ? 'text-slate-400' : 'text-slate-200 group-hover:text-white'"
      class="mt-2 truncate text-sm font-medium"
      :title="title"
    >
      {{ title }}
    </p>
    <p v-if="subtitle" class="truncate text-xs text-slate-500">{{ subtitle }}</p>
    <p v-if="source" class="truncate text-xs text-slate-600">{{ source }}</p>
  </component>
</template>
