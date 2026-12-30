<script setup lang="ts">
import ErrorAlert from './ErrorAlert.vue'

/** One topic of the settings: what it is about on the left, its fields and the outcome of its last save on the right. */
defineProps<{ title: string; help: string; link?: { href: string; label: string }; notice?: string; error?: string }>()
</script>

<template>
  <section class="grid gap-x-10 gap-y-5 rounded-2xl border border-white/5 bg-surface-900 p-4 sm:p-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
    <div>
      <h3 class="text-lg font-semibold">{{ title }}</h3>
      <p class="mt-1 text-sm leading-relaxed text-slate-400">{{ help }}</p>
      <a
        v-if="link"
        :href="link.href"
        target="_blank"
        rel="noopener noreferrer"
        class="mt-2 inline-block text-sm font-medium text-accent-400 hover:text-accent-300"
      >
        {{ link.label }} ↗
      </a>
    </div>
    <div class="min-w-0 space-y-5">
      <slot />
      <ErrorAlert v-if="error" :message="error" />
      <p v-if="notice" role="status" class="rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-3.5 py-2.5 text-sm text-emerald-300">
        {{ notice }}
      </p>
    </div>
  </section>
</template>
