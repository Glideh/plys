<script setup lang="ts">
/** Whether an API key is stored; the key itself is never sent back by the server. */
defineProps<{ configured: boolean; missingLabel: string }>()
</script>

<template>
  <span class="flex items-center gap-2 text-xs" :class="configured ? 'text-emerald-300' : 'text-amber-300'">
    <span :class="configured ? 'bg-emerald-400' : 'bg-amber-400'" class="size-2 shrink-0 rounded-full" aria-hidden="true" />
    {{ configured ? $t('settings.keyConfigured') : missingLabel }}
  </span>
</template>
