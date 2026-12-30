<script setup lang="ts">
import { computed, onDeactivated, ref, watch } from 'vue'
import { catalogApi, type ItemCard, type ItemDetail } from '@/api/catalog'
import type { LibraryKind } from '@/api/libraries'
import CatalogCard from '@/components/CatalogCard.vue'
import MatchDialog from '@/components/MatchDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { remotePrimary } from '@/utils/itemCard'

const props = defineProps<{
  items: ItemCard[]
  loading: boolean
  kind: LibraryKind | null
  /** For administrators, picking an unidentified title opens the match dialog instead of its page. */
  fixMatch?: boolean
}>()
const emit = defineEmits<{ matchClosed: [] }>()
const auth = useAuthStore()

const matching = ref<ItemCard | null>(null)
const matchOpen = ref(false)
// Folder and files of the title being matched: the cards do not carry them.
const location = ref<ItemDetail | null>(null)
const matchPaths = computed(() => location.value?.versions.map((v) => v.path).filter((p): p is string => !!p) ?? [])

function onPick(event: MouseEvent, it: ItemCard) {
  if (!props.fixMatch || !auth.isAdmin || it.matchStatus !== 'unmatched' || it.kind === 'video' || remotePrimary(it)) return
  // Opening the page in a new tab or window still works.
  if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
  event.preventDefault()
  matching.value = it
  matchOpen.value = true
  void loadLocation(it.id)
}

async function loadLocation(id: string) {
  location.value = null
  try {
    const detail = await catalogApi.get(id)
    if (matching.value?.id === id) location.value = detail
  } catch {
    // Only a help to find what to search for: the match can be fixed without it.
  }
}

watch(matchOpen, (isOpen) => {
  if (!isOpen) emit('matchClosed')
})
// The lists are kept alive: the dialog must not come back with them.
onDeactivated(() => {
  matchOpen.value = false
})

const landscape = computed(() => props.kind === 'other')
const gridClass = computed(() =>
  landscape.value
    ? 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5'
    : 'grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6 2xl:grid-cols-8',
)
</script>

<template>
  <ul :class="gridClass" class="grid gap-x-4 gap-y-6">
    <li v-for="it in items" :key="it.id" @click.capture="onPick($event, it)">
      <CatalogCard :item="it" />
    </li>
    <template v-if="loading">
      <li v-for="i in 12" :key="`s${i}`" :class="landscape ? 'aspect-video' : 'aspect-[2/3]'" class="animate-pulse rounded-xl bg-surface-800/60" />
    </template>
  </ul>
  <MatchDialog
    v-if="matching"
    v-model:open="matchOpen"
    :item-id="matching.id"
    :kind="matching.kind"
    :title="matching.title"
    :year="matching.year"
    :folder="location?.folder"
    :paths="matchPaths"
  />
</template>
