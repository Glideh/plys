<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { catalogApi, type ItemCard } from '@/api/catalog'
import { isRemote, serverQuery } from '@/api/federation'
import { useErrorMessage } from '@/composables/useErrorMessage'
import BaseButton from '@/components/BaseButton.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import HorizontalRail from '@/components/HorizontalRail.vue'
import PosterCard from '@/components/PosterCard.vue'

// itemId is the movie of the page, shown in its place but set apart, whichever server holds it.
const props = defineProps<{ collectionId: number; itemId: string; metadataLanguage?: string | null }>()
const { t } = useI18n()
const errorMessage = useErrorMessage()
const items = ref<ItemCard[]>([])
const error = ref('')
const attempt = ref(0)

function target(card: ItemCard) {
  const source = card.sources?.[0]
  const server = source && isRemote(source.serverId)
    ? { serverId: source.serverId, serverName: source.serverName, baseUrl: source.serverUrl ?? null }
    : null
  return { name: 'item', params: { id: source?.itemId ?? card.id }, query: serverQuery(server) }
}

function isCurrent(card: ItemCard, itemId = props.itemId) {
  return card.id === itemId || !!card.sources?.some((source) => source.itemId === itemId)
}

watch([() => props.collectionId, () => props.itemId, () => props.metadataLanguage, attempt], async ([collectionId, itemId, metadataLanguage], _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  items.value = []
  error.value = ''
  try {
    const page = await catalogApi.tmdbCollection(collectionId, metadataLanguage, controller.signal)
    if (controller.signal.aborted) return
    items.value = page.items.some((card) => !isCurrent(card, itemId)) ? page.items : []
  } catch (err) {
    if (!controller.signal.aborted) error.value = errorMessage(err)
  }
}, { immediate: true })
</script>

<template>
  <section v-if="error || items.length" class="min-w-0">
    <h2 class="mb-4 text-xl font-semibold">{{ t('catalog.tmdbCollection') }}</h2>
    <template v-if="error">
      <ErrorAlert :message="error" class="mb-3" />
      <BaseButton @click="attempt++">{{ t('common.retry') }}</BaseButton>
    </template>
    <HorizontalRail v-else :label="t('catalog.tmdbCollection')" list-class="-mx-4 -mt-2 px-4 pt-2 pb-3 sm:-mx-8 sm:px-8">
      <li v-for="card in items" :key="card.id" class="w-36 shrink-0 sm:w-40">
        <PosterCard
          :to="target(card)"
          :title="card.title"
          :subtitle="card.year ? String(card.year) : null"
          :source="card.sources?.[0]?.serverName"
          :image-url="card.posterUrl"
          :watched="card.watched"
          :current="isCurrent(card)"
        />
      </li>
    </HorizontalRail>
  </section>
</template>
