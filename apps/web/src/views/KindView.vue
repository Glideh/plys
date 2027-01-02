<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { catalogApi } from '@/api/catalog'
import { librariesApi, type KindLibrary, type LibraryKind } from '@/api/libraries'
import { loadLocalServer } from '@/api/federation'
import CatalogGrid from '@/components/CatalogGrid.vue'
import CatalogFilters from '@/components/CatalogFilters.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import LibrarySelect from '@/components/LibrarySelect.vue'
import SortControl from '@/components/SortControl.vue'
import SearchTermChip from '@/components/SearchTermChip.vue'
import PartialResultsNotice from '@/components/PartialResultsNotice.vue'
import { useCatalogList } from '@/composables/useCatalogList'
import { useErrorMessage } from '@/composables/useErrorMessage'

/** Every library of a kind, or one library of a paired server when `server` and `library` are given. */
const props = defineProps<{ kind: LibraryKind; server?: string; library?: string }>()
const { t } = useI18n()
const errorMessage = useErrorMessage()

const libraries = ref<KindLibrary[]>([])
const librariesLoaded = ref(false)
const scope = computed(() => (props.server && props.library ? { server: props.server, library: props.library } : undefined))
const remoteLibrary = computed(() => libraries.value.find((l) => l.id === props.library && l.serverId === props.server))

const { items, total, loading, error, query, sort, reverse, filters, unavailableServers, unavailableServerNames, reload, refresh } = useCatalogList((req, signal) => catalogApi.listKind(props.kind, { ...req, ...scope.value }, signal))

onMounted(async () => {
  try {
    await loadLocalServer()
  } catch (err) {
    error.value = errorMessage(err)
  }
  reload()
  try {
    libraries.value = await librariesApi.ofKind(props.kind)
  } catch (err) {
    error.value = errorMessage(err)
  }
  librariesLoaded.value = true
})
</script>

<template>
  <main class="mx-auto max-w-screen-2xl px-4 py-8 sm:px-8">
    <header class="mb-8 flex flex-wrap items-end gap-4">
      <div class="min-w-0 flex-1 basis-64">
        <template v-if="scope">
          <RouterLink :to="{ name: 'kind', params: { kind } }" class="text-xs font-medium tracking-widest text-accent-400 uppercase hover:underline">
            {{ t(`libraries.kinds.${kind}`) }}
          </RouterLink>
          <h1 class="min-h-9 text-3xl font-bold tracking-tight break-words">{{ remoteLibrary?.name ?? (librariesLoaded ? t('catalog.libraryUnavailable') : '') }}</h1>
        </template>
        <h1 v-else class="text-3xl font-bold tracking-tight">{{ t(`libraries.kinds.${kind}`) }}</h1>
        <p class="mt-1 text-sm text-slate-500">{{ t('catalog.count', total) }}<template v-if="remoteLibrary"> · {{ remoteLibrary.serverName }}</template></p>
        <SearchTermChip v-model="query" class="mt-2" />
      </div>
      <LibrarySelect :kind="kind" :libraries="libraries" :current="scope" />
      <SortControl v-model:sort="sort" v-model:reverse="reverse" />
      <CatalogFilters v-if="kind !== 'other'" v-model="filters" :kind="kind" :scope="scope" />
    </header>

    <PartialResultsNotice :count="unavailableServers" :names="unavailableServerNames" class="mb-4" />
    <ErrorAlert v-if="error" class="mb-6" :message="error" />

    <p v-if="!loading && !error && items.length === 0" class="rounded-xl border border-dashed border-white/10 px-6 py-16 text-center text-slate-500">
      {{ query || Object.keys(filters).length ? t('catalog.noResults') : t('catalog.empty') }}
    </p>

    <CatalogGrid :items="items" :loading="loading" :kind="kind" :fix-match="filters.unidentified" @match-closed="refresh" />
    <div ref="sentinel" class="h-px" aria-hidden="true" />
  </main>
</template>
