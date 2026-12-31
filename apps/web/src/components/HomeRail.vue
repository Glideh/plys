<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { type HomeItem } from '@/api/progress'
import { formatClock } from '@/utils/player'
import HorizontalRail from '@/components/HorizontalRail.vue'
import PosterImage from '@/components/PosterImage.vue'
import { homeItemRoute, homeWatchRoute, remoteSource } from '@/utils/itemCard'

/** `resume` shows large landscape cards with the position reached, otherwise posters. */
defineProps<{ title: string; items: HomeItem[]; resume?: boolean }>()
const { t } = useI18n()

function label(it: HomeItem): string {
  if (it.kind === 'episode') {
    const code = `S${String(it.seasonNumber ?? 0).padStart(2, '0')}E${String(it.episodeNumber ?? 0).padStart(2, '0')}`
    return [code, it.title].filter(Boolean).join(' · ')
  }
  return ''
}

/** Servers that predate landscape images only give a poster. */
function image(it: HomeItem, resume: boolean): string | null {
  return (resume && it.backdropUrl) || it.posterUrl
}

function subtitle(it: HomeItem, resume: boolean): string | null {
  const parts = [label(it)]
  if (resume && it.durationSeconds) parts.push(t('home.remaining', { time: formatClock(it.durationSeconds - it.positionSeconds) }))
  return parts.filter(Boolean).join(' · ') || null
}
</script>

<template>
  <section class="min-w-0">
    <h2 class="mb-4 text-lg font-semibold">{{ title }}</h2>
    <HorizontalRail :label="title" list-class="-mx-4 -mt-2 px-4 pt-2 pb-3 sm:-mx-8 sm:px-8">
      <li v-for="it in items" :key="`${it.source.serverId}/${it.id}`" :class="resume ? 'w-60 sm:w-88' : 'w-28 sm:w-40'" class="shrink-0">
        <div class="block">
          <RouterLink
            :to="homeWatchRoute(it, !!resume)"
            :aria-label="t('catalog.playTitle', { title: [it.showTitle || it.title, label(it)].filter(Boolean).join(' · ') })"
            :class="resume ? 'aspect-video' : 'aspect-[2/3]'"
            class="group relative block overflow-hidden rounded-xl bg-surface-800 shadow-lg shadow-black/30 ring-1 ring-white/5 focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none"
          >
            <PosterImage v-if="image(it, resume)" :src="image(it, resume)!" :alt="it.showTitle || it.title" :landscape="resume" />
            <div
              v-else
              class="grid size-full place-items-center bg-gradient-to-br from-surface-700 to-surface-900 text-4xl font-black text-white/20"
              aria-hidden="true"
            >
              {{ (it.showTitle || it.title).trim().charAt(0).toUpperCase() || '?' }}
            </div>
            <!-- The backdrop alone hardly tells the title. A poster shown in its place already carries it. -->
            <span v-if="resume && it.backdropUrl && it.logoUrl" class="absolute inset-0 bg-linear-to-t from-black/80 via-black/35 via-40% to-transparent to-65%" aria-hidden="true">
              <img :src="it.logoUrl" alt="" loading="lazy" decoding="async" class="absolute bottom-5 left-3.5 h-[34%] w-[52%] object-contain object-left-bottom drop-shadow-[0_1px_6px_rgb(0_0_0/0.75)]" />
            </span>
            <span :class="resume ? 'place-items-end justify-end p-3 pb-5' : 'place-items-center'" class="absolute inset-0 grid transition group-hover:bg-black/40 group-focus-visible:bg-black/40" aria-hidden="true">
              <span class="grid size-10 place-items-center rounded-full bg-black/50 text-white transition group-hover:scale-115 group-hover:bg-accent-500 group-hover:text-surface-950 group-focus-visible:bg-accent-500 group-focus-visible:text-surface-950">
                <svg viewBox="0 0 24 24" class="size-5" fill="currentColor"><path d="M8 5v14l11-7z" /></svg>
              </span>
            </span>
            <div v-if="resume && it.durationSeconds" class="absolute inset-x-0 bottom-0 h-1.5 bg-black/60" role="progressbar" :aria-valuenow="Math.round((it.positionSeconds / it.durationSeconds) * 100)" aria-valuemin="0" aria-valuemax="100">
              <div class="h-full bg-accent-400" :style="{ width: Math.min(it.positionSeconds / it.durationSeconds, 1) * 100 + '%' }" />
            </div>
          </RouterLink>
          <RouterLink :to="homeItemRoute(it)" class="group mt-2 block focus-visible:outline-none">
            <p class="truncate text-sm font-medium text-slate-200 group-hover:text-white" :title="it.showTitle || it.title">{{ it.showTitle || it.title }}</p>
            <p v-if="subtitle(it, !!resume)" class="truncate text-xs text-slate-500">{{ subtitle(it, !!resume) }}</p>
            <p v-if="remoteSource(it.source)" class="truncate text-xs text-slate-600">{{ remoteSource(it.source)?.serverName }}</p>
          </RouterLink>
        </div>
      </li>
    </HorizontalRail>
  </section>
</template>
