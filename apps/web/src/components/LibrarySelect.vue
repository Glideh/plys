<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { parseFilters, serializeFilters } from '@/api/catalogFilters'
import type { KindLibrary, LibraryKind, LibraryScope } from '@/api/libraries'

// Switches between the libraries of one kind, grouped by server once paired servers share some; "All" leads to the
// kind catalog. Hidden while there is a single library, where "All" and that library are the same list.
const props = defineProps<{ kind: LibraryKind; libraries: KindLibrary[]; current?: LibraryScope }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const key = (library: string, server?: string) => `${server ?? ''}/${library}`
const libraryKey = (l: KindLibrary) => key(l.id, l.local ? undefined : l.serverId)
const selected = computed(() => (props.current ? key(props.current.library, props.current.server) : ''))
const known = computed(() => !selected.value || props.libraries.some((l) => libraryKey(l) === selected.value))

const servers = computed(() => {
  const groups = new Map<string, { id: string; name: string; libraries: KindLibrary[] }>()
  for (const library of props.libraries) {
    const group = groups.get(library.serverId)
    if (group) group.libraries.push(library)
    else groups.set(library.serverId, { id: library.serverId, name: library.serverName, libraries: [library] })
  }
  return [...groups.values()]
})
const grouped = computed(() => props.libraries.some((l) => !l.local))

function open(event: Event) {
  const select = event.target as HTMLSelectElement
  const library = props.libraries.find((l) => libraryKey(l) === select.value)
  // This page is kept alive: it must still show its own library when the user comes back to it.
  select.value = selected.value
  // The search, sort and filters follow, except the titles to identify, which only exist on this server.
  const query: LocationQueryRaw = { ...route.query }
  if (library && !library.local) {
    const filters = parseFilters(route.query.filters)
    delete filters.unidentified
    query.filters = serializeFilters(filters)
  }
  if (!library) router.push({ name: 'kind', params: { kind: props.kind }, query })
  else if (library.local) router.push({ name: 'library', params: { id: library.id }, query })
  else router.push({ name: 'peer-library', params: { kind: props.kind, server: library.serverId, library: library.id }, query })
}
</script>

<template>
  <select
    v-if="libraries.length > 1 || (current && libraries.length)"
    :value="selected"
    :aria-label="t('catalog.libraryFilter')"
    class="max-w-full min-w-0 truncate rounded-lg border border-white/10 bg-surface-800 px-3 py-2 text-sm text-slate-100 focus:border-accent-500 focus:outline-none sm:max-w-64"
    @change="open"
  >
    <option value="">{{ t('catalog.allLibraries') }}</option>
    <option v-if="!known" :value="selected" disabled>{{ t('catalog.libraryUnavailable') }}</option>
    <template v-if="grouped">
      <optgroup v-for="server in servers" :key="server.id" :label="server.name">
        <option v-for="library in server.libraries" :key="library.id" :value="libraryKey(library)">{{ library.name }}</option>
      </optgroup>
    </template>
    <template v-else>
      <option v-for="library in libraries" :key="library.id" :value="libraryKey(library)">{{ library.name }}</option>
    </template>
  </select>
</template>
