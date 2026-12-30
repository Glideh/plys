<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import GlobalSearchResults from '@/components/GlobalSearchResults.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { libraryKinds } from '@/api/libraries'
import { serverApi, type ServerUpdate } from '@/api/server'
import { MIN_SEARCH_LENGTH } from '@/api/catalog'
import { useGlobalSearch } from '@/composables/useGlobalSearch'
import { useAuthStore } from '@/stores/auth'
import { isCatalogRoute, routeScope, termIn, withTerm, type SearchScope } from '@/utils/searchScope'

const cachedViews = ['KindView', 'LibraryView', 'WatchlistView']
const CATALOG_SEARCH_DEBOUNCE_MS = 300

const { t } = useI18n()
const auth = useAuthStore()

const menuOpen = ref(false)
const serverVersion = ref('')
const serverUpdate = ref<ServerUpdate | null>(null)
const menu = ref<HTMLElement | null>(null)

// Header search, the only search field of the app. On a catalog (a kind or a library) it filters
// that catalog by default, through the list's own `q`, so that its sort and filters stay in view;
// it can switch to all of Plys (`search`) without retyping. Elsewhere it searches all of Plys,
// whose results replace the page. Both terms live in the URL so that coming back from a result
// shows them again; following a result of all of Plys drops it and closes the search.
const route = useRoute()
const router = useRouter()
const onHome = computed(() => route.name === 'home')
const onCatalog = computed(() => isCatalogRoute(route.name))
const scope = ref<SearchScope>(routeScope(route.name, route.query))
const searchQuery = ref(termIn(route.query, scope.value))
const searchOpen = ref(searchQuery.value !== '')
// The home page keeps the field open on narrow screens too: searching is its main entry point.
const searchShown = computed(() => searchOpen.value || onHome.value)
const searchInput = ref<HTMLInputElement | null>(null)
const term = computed(() => searchQuery.value.trim())
const search = useGlobalSearch(computed(() => (scope.value === 'all' ? searchQuery.value : '')))
const showSearchResults = computed(() => scope.value === 'all' && search.active.value)
const showSearchHint = computed(() => scope.value === 'all' && term.value !== '' && !search.active.value)
const showScopes = computed(() => onCatalog.value && term.value !== '')
const catalogLabel = computed(() =>
  route.name === 'kind' ? t(`libraries.kinds.${String(route.params.kind)}`) : t('nav.searchLibrary'),
)
/** The field is too narrow for the full label, which stays available to assistive technologies. */
const searchPlaceholder = computed(() => (scope.value === 'catalog' ? searchLabel.value : `${t('nav.search')}…`))
const searchLabel = computed(() =>
  scope.value === 'catalog' ? t('nav.searchIn', { label: catalogLabel.value }) : t('home.search'),
)

// A catalog reloads on every change of its URL: typing is debounced there, like the list did itself.
let pendingTerm: ReturnType<typeof setTimeout> | undefined
function writeTerm() {
  clearTimeout(pendingTerm)
  pendingTerm = undefined
  if (term.value === termIn(route.query, scope.value)) return
  router.replace({ query: withTerm(route.query, scope.value, term.value) })
}
watch(term, (q) => {
  clearTimeout(pendingTerm)
  if (scope.value === 'catalog' && q !== '') pendingTerm = setTimeout(writeTerm, CATALOG_SEARCH_DEBOUNCE_MS)
  else writeTerm()
})
watch([() => route.path, () => route.query.q, () => route.query.search], ([path], [previousPath]) => {
  if (path !== previousPath) {
    clearTimeout(pendingTerm)
    pendingTerm = undefined
    scope.value = routeScope(route.name, route.query)
  } else if (typeof route.query.search === 'string') scope.value = 'all'
  else if (onCatalog.value && typeof route.query.q === 'string') scope.value = 'catalog'
  // A term still being typed wins over the URL the catalog rewrites meanwhile (sort, filters).
  const next = termIn(route.query, scope.value)
  if (pendingTerm === undefined && next !== term.value) searchQuery.value = next
  if (next) searchOpen.value = true
  else if (path !== previousPath) searchOpen.value = false
})
onUnmounted(() => clearTimeout(pendingTerm))

function setScope(next: SearchScope) {
  if (next === scope.value) return
  clearTimeout(pendingTerm)
  pendingTerm = undefined
  scope.value = next
  router.replace({ query: withTerm(route.query, next, term.value) })
  searchInput.value?.focus()
}

// Results replace the page, which stays mounted underneath: clearing the search shows it again
// where it was left.
let pageScroll = 0
watch(showSearchResults, async (shown) => {
  if (shown) {
    pageScroll = window.scrollY
    window.scrollTo({ top: 0 })
  } else {
    await nextTick()
    window.scrollTo({ top: pageScroll })
  }
})

async function openSearch() {
  searchOpen.value = true
  await nextTick()
  searchInput.value?.focus()
}

function closeSearch() {
  searchQuery.value = ''
  searchOpen.value = false
}

function closeSearchIfEmpty() {
  if (!searchQuery.value.trim()) searchOpen.value = false
}

/** "/" focuses the search from anywhere but a field, as on most media and code sites. */
function focusSearchOnSlash(event: KeyboardEvent) {
  if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey || event.defaultPrevented) return
  const target = event.target as HTMLElement | null
  if (target?.closest('input, textarea, select, [contenteditable=""], [contenteditable="true"], dialog[open]')) return
  event.preventDefault()
  void openSearch()
}

function closeOnOutsideClick(event: PointerEvent) {
  if (menu.value && !menu.value.contains(event.target as Node)) menuOpen.value = false
}

function closeOnEscape(event: KeyboardEvent) {
  if (event.key === 'Escape') menuOpen.value = false
  else focusSearchOnSlash(event)
}

onMounted(() => {
  document.addEventListener('pointerdown', closeOnOutsideClick)
  document.addEventListener('keydown', closeOnEscape)
  // The footer is informative only: without an answer it simply stays empty.
  serverApi
    .info()
    .then((info) => {
      serverVersion.value = info.version
      serverUpdate.value = info.update ?? null
    })
    .catch(() => {})
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', closeOnOutsideClick)
  document.removeEventListener('keydown', closeOnEscape)
})
</script>

<template>
  <div class="flex min-h-full flex-col">
    <header class="sticky top-0 z-30 border-b border-white/5 bg-surface-950/80 backdrop-blur">
      <nav class="mx-auto flex h-16 max-w-screen-2xl items-center gap-4 px-4 sm:px-8 md:gap-6 lg:gap-8">
        <RouterLink :to="{ name: 'home' }" :aria-label="t('app.name')" class="flex shrink-0 items-center gap-2.5">
          <img src="/brand-mark.svg" alt="" class="size-8 object-contain" />
          <!-- The catalog links need its room when they first show up. -->
          <span class="text-lg font-extrabold tracking-tight md:hidden lg:inline" :class="{ 'hidden sm:inline': searchShown }">{{ t('app.name') }}</span>
        </RouterLink>

        <div class="hidden items-center gap-6 text-sm font-medium md:flex">
          <RouterLink
            v-for="kind in libraryKinds"
            :key="kind"
            :to="{ name: 'kind', params: { kind } }"
            class="text-slate-400 transition hover:text-slate-100"
            active-class="text-slate-100!"
          >
            {{ t(`libraries.kinds.${kind}`) }}
          </RouterLink>
          <RouterLink :to="{ name: 'watchlist' }" class="whitespace-nowrap text-slate-400 transition hover:text-slate-100" active-class="text-slate-100!">
            {{ t('nav.watchlist') }}
          </RouterLink>
        </div>

        <!-- The field stays in view from the small breakpoint up; below it, an icon opens it over
             the app name (on the home page it is always open). -->
        <div class="ml-auto flex min-w-0 items-center justify-end" :class="{ 'flex-1 sm:flex-initial': searchShown }">
          <div class="relative w-full sm:w-56 lg:w-72" :class="searchShown ? 'block' : 'hidden sm:block'">
            <svg viewBox="0 0 24 24" class="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-slate-500" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" />
            </svg>
            <input
              ref="searchInput"
              v-model="searchQuery"
              type="search"
              :placeholder="searchPlaceholder"
              :aria-label="searchLabel"
              aria-keyshortcuts="/"
              :aria-describedby="showSearchHint ? 'search-hint' : undefined"
              autocomplete="off"
              enterkeyhint="search"
              data-testid="header-search"
              class="w-full rounded-lg border border-white/10 bg-surface-800 py-2 pr-9 pl-9 text-sm text-slate-100 placeholder-slate-500 focus:border-accent-500 focus:ring-2 focus:ring-accent-500/30 focus:outline-none [&::-webkit-search-cancel-button]:hidden"
              @keydown.esc="closeSearch"
              @blur="closeSearchIfEmpty"
            />
            <button
              v-if="searchQuery || (searchOpen && !onHome)"
              type="button"
              class="absolute top-1/2 right-1 -translate-y-1/2 rounded-md p-1.5 text-slate-500 transition hover:bg-white/5 hover:text-slate-200 focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none"
              :aria-label="t('nav.closeSearch')"
              @pointerdown.prevent
              @click="closeSearch"
            >
              <svg viewBox="0 0 24 24" class="size-4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M18 6 6 18M6 6l12 12" />
              </svg>
            </button>
          </div>
          <button
            v-if="!searchShown"
            type="button"
            class="rounded-lg p-2.5 text-slate-400 transition hover:bg-white/5 hover:text-slate-100 sm:hidden"
            :aria-label="t('nav.search')"
            @click="openSearch"
          >
            <svg viewBox="0 0 24 24" class="size-5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" />
            </svg>
          </button>
        </div>

        <div ref="menu" class="relative shrink-0">
          <button
            type="button"
            class="flex items-center gap-2 rounded-lg px-2 py-1 text-sm text-slate-300 transition hover:bg-white/5"
            aria-haspopup="menu"
            :aria-expanded="menuOpen"
            @click="menuOpen = !menuOpen"
          >
            <UserAvatar :user="auth.user" class="size-8" />
            <span class="hidden max-w-40 truncate lg:inline">{{ auth.user?.displayName }}</span>
          </button>
          <div
            v-if="menuOpen"
            role="menu"
            class="absolute right-0 mt-2 w-48 rounded-lg bg-surface-800 p-1 shadow-lg ring-1 ring-white/10"
            @click="menuOpen = false"
          >
            <RouterLink
              v-for="kind in libraryKinds"
              :key="kind"
              :to="{ name: 'kind', params: { kind } }"
              role="menuitem"
              class="block rounded-md px-3 py-2 text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100 md:hidden"
              active-class="text-slate-100!"
            >
              {{ t(`libraries.kinds.${kind}`) }}
            </RouterLink>
            <RouterLink
              :to="{ name: 'watchlist' }"
              role="menuitem"
              class="block rounded-md px-3 py-2 text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100 md:hidden"
              active-class="text-slate-100!"
            >
              {{ t('nav.watchlist') }}
            </RouterLink>
            <div class="my-1 h-px bg-white/10 md:hidden" role="separator" />
            <RouterLink
              :to="{ name: 'profile' }"
              role="menuitem"
              class="block rounded-md px-3 py-2 text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100"
            >
              {{ t('nav.profile') }}
            </RouterLink>
            <RouterLink
              v-if="auth.isAdmin"
              :to="{ name: 'admin-libraries' }"
              role="menuitem"
              class="block rounded-md px-3 py-2 text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100"
            >
              {{ t('nav.admin') }}
            </RouterLink>
            <button
              type="button"
              role="menuitem"
              class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100"
              @click="auth.logout()"
            >
              {{ t('common.logout') }}
            </button>
          </div>
        </div>
      </nav>
      <!-- On a catalog, the term can move to all of Plys and back without being retyped. -->
      <div
        v-if="showScopes || showSearchHint"
        class="mx-auto flex max-w-screen-2xl flex-wrap items-center justify-end gap-x-4 gap-y-1 px-4 pb-2.5 text-xs sm:px-8"
      >
        <p v-if="showSearchHint" id="search-hint" class="text-slate-400">{{ t('home.searchHint', MIN_SEARCH_LENGTH) }}</p>
        <div v-if="showScopes" role="group" :aria-label="t('nav.searchScope')" class="flex items-center gap-2" data-testid="search-scopes">
          <span class="text-slate-500" aria-hidden="true">{{ t('nav.searchScope') }}</span>
          <div class="inline-flex rounded-lg bg-surface-800 p-0.5 ring-1 ring-white/10">
            <button
              v-for="option in (['catalog', 'all'] as const)"
              :key="option"
              type="button"
              :aria-pressed="scope === option"
              class="min-h-8 rounded-md px-3 font-medium transition focus-visible:ring-2 focus-visible:ring-accent-400 focus-visible:outline-none"
              :class="scope === option ? 'bg-accent-500 text-surface-950' : 'text-slate-300 hover:bg-white/5 hover:text-slate-100'"
              @click="setScope(option)"
            >
              {{ option === 'catalog' ? catalogLabel : t('nav.searchAll') }}
            </button>
          </div>
        </div>
      </div>
    </header>

    <main v-if="showSearchResults" class="mx-auto w-full max-w-screen-2xl flex-1 px-4 py-10 sm:px-8">
      <GlobalSearchResults :search="search" />
    </main>

    <div v-show="!showSearchResults" class="flex-1">
      <!-- Catalog lists stay alive so that coming back from an item (or its seasons and episodes)
           finds them as they were left: same loaded pages, same scroll. -->
      <RouterView v-slot="{ Component, route: current }">
        <KeepAlive :include="cachedViews" :max="5">
          <component :is="Component" :key="current.path" />
        </KeepAlive>
      </RouterView>
    </div>

    <footer class="border-t border-white/5">
      <div class="mx-auto flex h-12 max-w-screen-2xl items-center justify-end gap-3 px-4 text-xs text-slate-500 sm:px-8">
        <span v-if="serverVersion">{{ t('app.serverVersion', { version: serverVersion }) }}</span>
        <a
          v-if="serverUpdate"
          :href="serverUpdate.url"
          target="_blank"
          rel="noopener noreferrer"
          class="inline-flex items-center gap-1.5 rounded-full bg-accent-500/15 px-2.5 py-1 font-medium text-accent-300 transition hover:bg-accent-500/25"
          data-testid="server-update"
        >
          <span class="size-1.5 rounded-full bg-accent-400" aria-hidden="true"></span>
          {{ t('app.updateAvailable', { version: serverUpdate.version }) }}
        </a>
      </div>
    </footer>
  </div>
</template>
