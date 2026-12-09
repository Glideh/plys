<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { Pin, PinOff } from '@lucide/vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { MIN_SEARCH_LENGTH } from '@/api/catalog'
import { loadLocalServer } from '@/api/federation'
import { librariesApi, type Library, type LibraryKind } from '@/api/libraries'
import { progressApi, type HomeItem } from '@/api/progress'
import { watchlistApi, type WatchlistItem } from '@/api/watchlist'
import ErrorAlert from '@/components/ErrorAlert.vue'
import GlobalSearchResults from '@/components/GlobalSearchResults.vue'
import HomeRail from '@/components/HomeRail.vue'
import WatchlistRail from '@/components/WatchlistRail.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useGlobalSearch } from '@/composables/useGlobalSearch'
import { useLibrarySummary } from '@/composables/useLibrarySummary'
import { useAuthStore } from '@/stores/auth'

const { t } = useI18n()
const auth = useAuthStore()
const errorMessage = useErrorMessage()
const summary = useLibrarySummary()

// The search lives in the URL so that coming back from a result restores it.
const route = useRoute()
const router = useRouter()
const query = ref(typeof route.query.q === 'string' ? route.query.q : '')
const search = useGlobalSearch(query)
watch(search.term, (q) => router.replace({ query: { ...route.query, q: q || undefined } }))
watch(
  () => route.query.q,
  (q) => {
    const next = typeof q === 'string' ? q : ''
    if (next !== search.term.value) query.value = next
  },
)

const libraries = ref<Library[]>([])
const loading = ref(true)
const error = ref('')
const pinError = ref('')
const savingPins = ref(new Set<string>())

async function togglePin(library: Library) {
  if (savingPins.value.has(library.id)) return
  savingPins.value.add(library.id)
  pinError.value = ''
  const pinned = !library.pinned
  try {
    await librariesApi.setPinned(library.id, pinned)
    library.pinned = pinned
  } catch (err) {
    pinError.value = errorMessage(err)
  } finally {
    savingPins.value.delete(library.id)
  }
}

const gradients: Record<LibraryKind, string> = {
  movies: 'from-accent-500/30 via-sky-700/20 to-indigo-800/30',
  series: 'from-indigo-400/30 via-violet-600/20 to-slate-700/30',
  other: 'from-rose-400/25 via-pink-700/15 to-slate-700/30',
}

const continueItems = ref<HomeItem[]>([])
const nextItems = ref<HomeItem[]>([])
const railsLoading = ref(true)
const watchlistItems = ref<WatchlistItem[]>([])

onMounted(async () => {
  // Telling local titles from those of paired servers needs this server's identity.
  Promise.all([loadLocalServer(), watchlistApi.list()])
    .then(([, list]) => (watchlistItems.value = list.items))
    .catch(() => undefined)
  // A failing rail must not hide the libraries.
  progressApi
    .continueWatching()
    .then((items) => (continueItems.value = items))
    .catch(() => undefined)
    .then(() => progressApi.nextUp())
    .then((items) => (nextItems.value = items))
    .catch(() => undefined)
    .finally(() => (railsLoading.value = false))
  try {
    libraries.value = await librariesApi.list()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <main class="mx-auto max-w-screen-2xl space-y-12 px-4 py-10 sm:px-8">
    <div class="max-w-2xl">
      <div class="relative">
        <svg viewBox="0 0 24 24" class="pointer-events-none absolute top-1/2 left-4 size-5 -translate-y-1/2 text-slate-500" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" />
        </svg>
        <input
          v-model="query"
          type="search"
          :placeholder="t('home.search')"
          :aria-label="t('home.search')"
          autocomplete="off"
          class="w-full rounded-xl border border-white/10 bg-surface-800 py-3 pr-4 pl-12 text-base text-slate-100 placeholder-slate-500 focus:border-accent-500 focus:ring-2 focus:ring-accent-500/30 focus:outline-none"
          @keydown.esc="query = ''"
        />
      </div>
      <p v-if="search.term.value && !search.active.value" class="mt-2 text-sm text-slate-500">{{ t('home.searchHint', MIN_SEARCH_LENGTH) }}</p>
    </div>

    <GlobalSearchResults v-if="search.active.value" :search="search" />

    <template v-else>
      <!-- Each rail is as wide as its posters: they sit side by side while they fit, otherwise
           the next one wraps, and a rail only scrolls once it fills the whole row. The column
           gap covers the rails' edge-to-edge scroll bleed (-mx-4 / sm:-mx-8) on both sides. -->
      <div v-if="!railsLoading && (continueItems.length > 0 || nextItems.length > 0)" class="flex flex-wrap gap-x-8 gap-y-12 sm:gap-x-16">
        <HomeRail v-if="continueItems.length > 0" :title="t('home.continueWatching')" :empty="t('home.emptyContinue')" :items="continueItems" :loading="false" resume />
        <HomeRail v-if="nextItems.length > 0" :title="t('home.nextUp')" :empty="t('home.emptyNextUp')" :items="nextItems" :loading="false" />
      </div>

      <WatchlistRail v-if="watchlistItems.length > 0" :title="t('home.watchlist')" :items="watchlistItems" />

      <section>
        <h2 class="mb-4 text-lg font-semibold">{{ t('home.libraries') }}</h2>
        <ErrorAlert v-if="pinError" :message="pinError" class="mb-4" />
        <ErrorAlert v-if="error" :message="error" />
        <div v-else-if="loading" class="grid grid-cols-[repeat(auto-fill,minmax(12rem,1fr))] gap-4">
          <div v-for="i in 3" :key="i" class="aspect-video animate-pulse rounded-xl bg-surface-800/60" />
        </div>
        <div v-else-if="libraries.length === 0" class="rounded-xl border border-dashed border-white/10 px-6 py-10 text-center">
          <p class="text-sm text-slate-400">{{ t('home.emptyLibraries') }}</p>
          <template v-if="auth.isAdmin">
            <p class="mt-1 text-sm text-slate-500">{{ t('home.emptyLibrariesAdmin') }}</p>
            <RouterLink
              :to="{ name: 'admin-libraries' }"
              class="mt-4 inline-block rounded-lg bg-accent-500 px-4 py-2 text-sm font-semibold text-surface-950 transition hover:bg-accent-400"
            >
              {{ t('home.manageLibraries') }}
            </RouterLink>
          </template>
        </div>
        <ul v-else class="grid grid-cols-[repeat(auto-fill,minmax(12rem,1fr))] gap-4">
          <li v-for="lib in libraries" :key="lib.id" class="relative">
            <RouterLink
              :to="{ name: 'library', params: { id: lib.id } }"
              :class="gradients[lib.kind]"
              class="flex aspect-video flex-col justify-end overflow-hidden rounded-xl border border-white/5 bg-gradient-to-br p-4 transition hover:-translate-y-0.5 hover:border-white/20 hover:shadow-xl hover:shadow-black/40"
            >
              <span class="text-xs font-medium tracking-wide text-white/60 uppercase">{{ t(`libraries.kinds.${lib.kind}`) }}</span>
              <span class="truncate text-lg font-semibold">{{ lib.name }}</span>
              <span class="truncate text-xs text-white/70">{{ summary(lib) }}</span>
            </RouterLink>
            <button
              v-if="lib.pinned !== undefined"
              type="button"
              role="switch"
              :aria-checked="!!lib.pinned"
              :aria-label="t('home.pinLibrary', { name: lib.name })"
              :title="t(lib.pinned ? 'home.unpin' : 'home.pin')"
              :disabled="savingPins.has(lib.id)"
              :class="lib.pinned ? 'bg-accent-500 text-surface-950' : 'bg-surface-950/70 text-slate-300 hover:text-white'"
              class="absolute top-2 right-2 rounded-lg p-2 transition focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none disabled:opacity-50"
              @click="togglePin(lib)"
            >
              <component :is="lib.pinned ? PinOff : Pin" class="size-4" aria-hidden="true" />
            </button>
          </li>
        </ul>
      </section>
    </template>
  </main>
</template>
