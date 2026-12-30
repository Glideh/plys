<script setup lang="ts">
import { onActivated, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { isRemote, loadLocalServer, serverQuery, type ServerRef } from '@/api/federation'
import { watchlistApi, type WatchlistItem } from '@/api/watchlist'
import ErrorAlert from '@/components/ErrorAlert.vue'
import PartialResultsNotice from '@/components/PartialResultsNotice.vue'
import PosterCard from '@/components/PosterCard.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'

const { t } = useI18n()
const errorMessage = useErrorMessage()

const items = ref<WatchlistItem[]>([])
const loaded = ref(false)
const error = ref('')
const unavailableServers = ref(0)
const unavailableServerNames = ref<string[]>([])

/** The paired server holding the title; null when it is this server. */
function remote(it: WatchlistItem): ServerRef | null {
  if (!isRemote(it.source.serverId)) return null
  return { serverId: it.source.serverId, serverName: it.source.serverName, baseUrl: it.source.serverUrl ?? null }
}

// The page is kept alive: coming back from a title keeps the list on screen while it is refreshed.
onActivated(async () => {
  error.value = ''
  try {
    // Telling local titles from those of paired servers needs this server's identity.
    const [, list] = await Promise.all([loadLocalServer(), watchlistApi.list()])
    items.value = list.items
    unavailableServers.value = list.unavailableServers
    unavailableServerNames.value = list.unavailableServerNames ?? []
    loaded.value = true
  } catch (err) {
    error.value = errorMessage(err)
  }
})
</script>

<template>
  <main class="mx-auto max-w-screen-2xl px-4 py-8 sm:px-8">
    <header class="mb-8">
      <h1 class="text-3xl font-bold tracking-tight">{{ t('nav.watchlist') }}</h1>
      <p v-if="loaded" class="mt-1 text-sm text-slate-500">{{ t('catalog.count', items.length) }}</p>
    </header>

    <PartialResultsNotice :count="unavailableServers" :names="unavailableServerNames" class="mb-4" />
    <ErrorAlert v-if="error" class="mb-6" :message="error" />

    <p v-if="loaded && items.length === 0" class="rounded-xl border border-dashed border-white/10 px-6 py-16 text-center text-slate-500">
      {{ t('catalog.watchlistEmpty') }}
    </p>
    <ul v-else class="grid grid-cols-2 gap-x-4 gap-y-6 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6 2xl:grid-cols-8">
      <li v-for="it in items" :key="`${it.source.serverId}/${it.id}`">
        <PosterCard
          :to="{ name: 'item', params: { id: it.id }, query: serverQuery(remote(it)) }"
          :title="it.title"
          :subtitle="it.year ? String(it.year) : null"
          :source="remote(it)?.serverName ?? null"
          :image-url="it.posterUrl"
        />
      </li>
      <template v-if="!loaded && !error">
        <li v-for="i in 12" :key="`s${i}`" class="aspect-[2/3] animate-pulse rounded-xl bg-surface-800/60" />
      </template>
    </ul>
  </main>
</template>
