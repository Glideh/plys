<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { ArrowDownUp } from '@lucide/vue'
import { itemSorts, type ItemSort } from '@/api/catalog'

const sort = defineModel<ItemSort>('sort', { required: true })
/** Reverses the default order of the sort; it stays on when another sort is chosen, as on the TV and mobile apps. */
const reverse = defineModel<boolean>('reverse', { required: true })
const { t } = useI18n()
</script>

<template>
  <div class="flex items-center gap-2 text-sm text-slate-400">
    <label class="flex items-center gap-2">
      {{ t('catalog.sort') }}
      <select
        v-model="sort"
        class="rounded-lg border border-white/10 bg-surface-800 px-3 py-2 text-sm text-slate-100 focus:border-accent-500 focus:outline-none"
      >
        <option v-for="s in itemSorts" :key="s" :value="s">{{ t(`catalog.sorts.${s}`) }}</option>
      </select>
    </label>
    <button
      type="button"
      :aria-pressed="reverse"
      :aria-label="t('catalog.reverseSort')"
      :title="t('catalog.reverseSort')"
      class="flex h-9 w-9 items-center justify-center rounded-lg border focus:outline-none focus-visible:ring-2 focus-visible:ring-accent-500/50"
      :class="reverse ? 'border-accent-500 bg-accent-500/15 text-accent-400' : 'border-white/10 bg-surface-800 text-slate-300 hover:text-slate-100'"
      @click="reverse = !reverse"
    >
      <ArrowDownUp class="h-4 w-4" aria-hidden="true" />
    </button>
  </div>
</template>
