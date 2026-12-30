<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { ItemCard } from '@/api/catalog'
import { absoluteUrl } from '@/api/federation'
import PosterCard from '@/components/PosterCard.vue'
import { useAuthStore } from '@/stores/auth'
import { itemRoute, remotePrimary } from '@/utils/itemCard'

/** Card of a title of the catalog, whichever server holds it. */
defineProps<{ item: ItemCard }>()
const { t } = useI18n()
const auth = useAuthStore()

function subtitle(it: ItemCard): string | null {
  if (it.kind === 'series' && it.episodeCount) return t('catalog.episodeCount', it.episodeCount)
  return it.year ? String(it.year) : null
}
</script>

<template>
  <PosterCard
    :to="itemRoute(item)"
    :title="item.title"
    :subtitle="subtitle(item)"
    :source="remotePrimary(item)?.serverName ?? null"
    :image-url="absoluteUrl(remotePrimary(item), item.posterUrl)"
    :landscape="item.kind === 'video'"
    :badge="auth.isAdmin && item.matchStatus === 'unmatched' ? '?' : null"
    :watched="item.watched"
    :unwatched="item.kind === 'series' ? item.unwatchedCount : null"
  />
</template>
