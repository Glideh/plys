<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { catalogApi } from '@/api/catalog'
import { librariesApi, type Library, type LibraryKind } from '@/api/libraries'
import { loadLocalServer } from '@/api/federation'
import CatalogGrid from '@/components/CatalogGrid.vue'
import CatalogFilters from '@/components/CatalogFilters.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import LibraryTabs from '@/components/LibraryTabs.vue'
import SortControl from '@/components/SortControl.vue'
import SearchTermChip from '@/components/SearchTermChip.vue'
import PartialResultsNotice from '@/components/PartialResultsNotice.vue'
import { useCatalogList } from '@/composables/useCatalogList'
import { useErrorMessage } from '@/composables/useErrorMessage'

const props = defineProps<{ kind: LibraryKind }>()
const { t } = useI18n()
const errorMessage = useErrorMessage()

const libraries = ref<Library[]>([])

const { items, total, loading, error, query, sort, reverse, filters, unavailableServers, unavailableServerNames, reload, refresh } = useCatalogList((req, signal) => catalogApi.listKind(props.kind, req, signal))

onMounted(async () => {
  try {
    await loadLocalServer()
  } catch (err) {
    error.value = errorMessage(err)
  }
  reload()
  try {
    libraries.value = await librariesApi.list()
  } catch (err) {
    error.value = errorMessage(err)
  }
})
</script>

<template>
  <main class="mx-auto max-w-screen-2xl px-4 py-8 sm:px-8">
    <header class="mb-8 flex flex-wrap items-end gap-4">
      <div class="mr-auto min-w-0">
        <h1 class="text-3xl font-bold tracking-tight">{{ t(`libraries.kinds.${kind}`) }}</h1>
        <p class="mt-1 text-sm text-slate-500">{{ t('catalog.count', total) }}</p>
        <SearchTermChip v-model="query" class="mt-2" />
      </div>
      <SortControl v-model:sort="sort" v-model:reverse="reverse" />
      <CatalogFilters v-if="kind !== 'other'" v-model="filters" :kind="kind" />
    </header>

    <LibraryTabs :kind="kind" :libraries="libraries" />
    <PartialResultsNotice :count="unavailableServers" :names="unavailableServerNames" class="mb-4" />
    <ErrorAlert v-if="error" class="mb-6" :message="error" />

    <p v-if="!loading && !error && items.length === 0" class="rounded-xl border border-dashed border-white/10 px-6 py-16 text-center text-slate-500">
      {{ query || Object.keys(filters).length ? t('catalog.noResults') : t('catalog.empty') }}
    </p>

    <CatalogGrid :items="items" :loading="loading" :kind="kind" :fix-match="filters.unidentified" @match-closed="refresh" />
    <div ref="sentinel" class="h-px" aria-hidden="true" />
  </main>
</template>
