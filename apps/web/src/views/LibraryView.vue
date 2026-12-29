<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { catalogApi } from '@/api/catalog'
import { librariesApi, type Library } from '@/api/libraries'
import CatalogGrid from '@/components/CatalogGrid.vue'
import CatalogFilters from '@/components/CatalogFilters.vue'
import SortControl from '@/components/SortControl.vue'
import SearchTermChip from '@/components/SearchTermChip.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import LibraryTabs from '@/components/LibraryTabs.vue'
import { useCatalogList } from '@/composables/useCatalogList'
import { useErrorMessage } from '@/composables/useErrorMessage'

const props = defineProps<{ id: string }>()
const { t } = useI18n()
const errorMessage = useErrorMessage()

const library = ref<Library | null>(null)
const libraries = ref<Library[]>([])

const { items, total, loading, error, query, sort, reverse, filters, reload, refresh } = useCatalogList((req, signal) => catalogApi.list(props.id, req, signal))

onMounted(async () => {
  try {
    const [current, all] = await Promise.all([librariesApi.get(props.id), librariesApi.list()])
    library.value = current
    libraries.value = all
  } catch (err) {
    error.value = errorMessage(err)
    return
  }
  reload()
})
</script>

<template>
  <main class="mx-auto max-w-screen-2xl px-4 py-8 sm:px-8">
    <header class="mb-8 flex flex-wrap items-end gap-4">
      <div class="mr-auto min-w-0">
        <RouterLink
          v-if="library"
          :to="{ name: 'kind', params: { kind: library.kind } }"
          class="text-xs font-medium tracking-widest text-accent-400 uppercase hover:underline"
        >
          {{ t(`libraries.kinds.${library.kind}`) }}
        </RouterLink>
        <h1 v-if="library" class="text-3xl font-bold tracking-tight break-words">{{ library.name }}</h1>
        <p v-if="library" class="mt-1 text-sm text-slate-500">{{ t('catalog.count', total) }}</p>
        <SearchTermChip v-model="query" class="mt-2" />
      </div>
      <SortControl v-model:sort="sort" v-model:reverse="reverse" />
      <CatalogFilters v-if="library && library.kind !== 'other'" v-model="filters" :kind="library.kind" :library="id" />
    </header>

    <LibraryTabs v-if="library" :kind="library.kind" :libraries="libraries" :current="library.id" />
    <ErrorAlert v-if="error" class="mb-6" :message="error" />

    <p v-if="!loading && !error && items.length === 0" class="rounded-xl border border-dashed border-white/10 px-6 py-16 text-center text-slate-500">
      {{ query || Object.keys(filters).length ? t('catalog.noResults') : t('catalog.empty') }}
    </p>

    <CatalogGrid :items="items" :loading="loading" :kind="library?.kind ?? null" :fix-match="filters.unidentified" @match-closed="refresh" />
    <div ref="sentinel" class="h-px" aria-hidden="true" />
  </main>
</template>
