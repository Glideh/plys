<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { catalogApi, type ItemCard } from '@/api/catalog'
import { loadLocalServer } from '@/api/federation'
import { librariesApi, type Library, type LibraryKind } from '@/api/libraries'
import { progressApi, type HomeItem } from '@/api/progress'
import ErrorAlert from '@/components/ErrorAlert.vue'
import HomeRail from '@/components/HomeRail.vue'
import LibraryCard from '@/components/LibraryCard.vue'
import PartialResultsNotice from '@/components/PartialResultsNotice.vue'
import RecentRail from '@/components/RecentRail.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useAuthStore } from '@/stores/auth'

const { t } = useI18n()
const auth = useAuthStore()
const errorMessage = useErrorMessage()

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

const continueItems = ref<HomeItem[]>([])
const nextItems = ref<HomeItem[]>([])
const railsLoading = ref(true)
const unavailableServers = ref(0)
const unavailableServerNames = ref<string[]>([])

const RECENT_ITEMS = 20
const kinds: LibraryKind[] = ['movies', 'series', 'other']
/** Latest titles per kind; a kind is missing until its answer. */
const recentItems = ref<Partial<Record<LibraryKind, ItemCard[]>>>({})
// The libraries tell which rails to expect. Titles of a kind only held by paired servers show up with the answer.
const recentKinds = computed(() => kinds.filter((kind) => recentItems.value[kind]?.length ?? libraries.value.some((l) => l.kind === kind)))

async function loadRecent(kind: LibraryKind) {
  try {
    recentItems.value[kind] = (await catalogApi.listKind(kind, { sort: 'added', limit: RECENT_ITEMS })).items
  } catch {
    // A failing kind must not hide the others.
    recentItems.value[kind] = []
  }
}

onMounted(async () => {
  // Telling local titles from those of paired servers needs this server's identity.
  const localServer = loadLocalServer()
  void localServer.catch(() => undefined).then(() => kinds.forEach(loadRecent))
  // Failing rails must not hide the libraries.
  Promise.all([progressApi.home(), localServer])
    .then(([home]) => {
      continueItems.value = home.continueWatching
      nextItems.value = home.nextUp
      unavailableServers.value = home.unavailableServers
      unavailableServerNames.value = home.unavailableServerNames
    })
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
    <h1 class="sr-only">{{ t('app.name') }}</h1>
    <PartialResultsNotice :count="unavailableServers" :names="unavailableServerNames" />
    <!-- Each rail is as wide as its cards: they share a row while both fit, otherwise the next one wraps, and a rail only
         scrolls once it fills the row. The column gap covers the rails' edge-to-edge scroll bleed (-mx-4 / sm:-mx-8). -->
    <div v-if="!railsLoading && (continueItems.length > 0 || nextItems.length > 0)" class="flex flex-wrap gap-x-8 gap-y-12 sm:gap-x-16">
      <HomeRail v-if="continueItems.length > 0" :title="t('home.continueWatching')" :items="continueItems" resume />
      <HomeRail v-if="nextItems.length > 0" :title="t('home.nextUp')" :items="nextItems" />
    </div>

    <RecentRail v-for="kind in recentKinds" :key="kind" :kind="kind" :items="recentItems[kind] ?? []" :loading="!recentItems[kind]" />

    <section>
      <h2 class="mb-4 text-lg font-semibold">{{ t('home.libraries') }}</h2>
      <ErrorAlert v-if="pinError" :message="pinError" class="mb-4" />
      <ErrorAlert v-if="error" :message="error" />
      <div v-else-if="loading" class="grid grid-cols-[repeat(auto-fill,minmax(min(100%,17rem),1fr))] gap-3 sm:gap-4">
        <div v-for="i in 3" :key="i" class="h-25 animate-pulse rounded-xl bg-surface-800/60" />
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
      <ul v-else class="grid grid-cols-[repeat(auto-fill,minmax(min(100%,17rem),1fr))] gap-3 sm:gap-4">
        <li v-for="lib in libraries" :key="lib.id">
          <LibraryCard :library="lib" :saving="savingPins.has(lib.id)" @toggle-pin="togglePin(lib)" />
        </li>
      </ul>
    </section>
  </main>
</template>
