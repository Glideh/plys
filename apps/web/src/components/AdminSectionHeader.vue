<script setup lang="ts">
/**
 * Help text and actions shared by the admin pages, so every "add" button sits in the same place.
 * The active tab already names the page: the title is only kept for assistive technologies.
 */
defineProps<{ title: string; help?: string }>()
</script>

<template>
  <div class="mb-4 flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
    <div class="min-w-0 flex-1 basis-64">
      <h2 class="sr-only">{{ title }}</h2>
      <div class="flex flex-wrap items-center gap-x-3 gap-y-1">
        <p v-if="help" class="text-sm leading-relaxed text-slate-400">{{ help }}</p>
        <slot name="status" />
      </div>
    </div>
    <div v-if="$slots.actions" class="flex flex-wrap gap-2 max-sm:w-full max-sm:*:flex-auto">
      <slot name="actions" />
    </div>
  </div>
</template>
