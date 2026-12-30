<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { ItemCard } from '@/api/catalog'
import type { LibraryKind } from '@/api/libraries'
import CatalogCard from '@/components/CatalogCard.vue'
import HorizontalRail from '@/components/HorizontalRail.vue'

/** The latest titles of a kind, on this server and the paired ones. */
defineProps<{ kind: LibraryKind; items: ItemCard[]; loading: boolean }>()
const { t } = useI18n()
</script>

<template>
  <section class="min-w-0">
    <div class="mb-4 flex items-baseline gap-3">
      <h2 class="min-w-0 text-lg font-semibold">{{ t(`home.recent.${kind}`) }}</h2>
      <RouterLink
        :to="{ name: 'kind', params: { kind }, query: { sort: 'added' } }"
        :aria-label="`${t('home.seeAll')} · ${t(`home.recent.${kind}`)}`"
        class="ml-auto shrink-0 text-sm font-medium text-accent-300 hover:text-accent-200"
      >
        {{ t('home.seeAll') }}
      </RouterLink>
    </div>
    <div v-if="loading" class="flex gap-4 overflow-hidden" aria-hidden="true">
      <div v-for="i in 8" :key="i" :class="kind === 'other' ? 'aspect-video w-60 sm:w-72' : 'aspect-[2/3] w-28 sm:w-40'" class="shrink-0 animate-pulse rounded-xl bg-surface-800/60" />
    </div>
    <HorizontalRail v-else :label="t(`home.recent.${kind}`)" list-class="-mx-4 -mt-2 px-4 pt-2 pb-3 sm:-mx-8 sm:px-8">
      <li v-for="it in items" :key="it.id" :class="kind === 'other' ? 'w-60 sm:w-72' : 'w-28 sm:w-40'" class="shrink-0">
        <CatalogCard :item="it" />
      </li>
    </HorizontalRail>
  </section>
</template>
