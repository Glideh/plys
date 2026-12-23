<script setup lang="ts">
import { X } from '@lucide/vue'
import { useI18n } from 'vue-i18n'

/** The term a catalog is searched with (typed in the header), shown and removable like a filter. */
const query = defineModel<string>({ required: true })
const { t } = useI18n()
</script>

<template>
  <button
    v-if="query.trim()"
    type="button"
    class="inline-flex max-w-full items-center gap-2 rounded border border-accent-500/40 bg-accent-500/10 px-2 py-1 text-xs text-slate-200 transition hover:bg-accent-500/20 focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none"
    :aria-label="t('catalog.clearSearch', { query: query.trim() })"
    data-testid="catalog-search-term"
    @click="query = ''"
  >
    <span class="min-w-0 break-words">{{ t('catalog.searchingFor', { query: query.trim() }) }}</span>
    <X class="size-3 shrink-0" aria-hidden="true" />
  </button>
</template>
