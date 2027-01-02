<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { Check, Ellipsis, Heart, Info, RotateCcw, X } from '@lucide/vue'
import { downloadLink, startDownload } from '@/api/downloads'
import { catalogApi, type CardSource, type ChildItem, type ExternalSubtitle, type ItemDetail, type PlaybackSelection, type Track, type Version } from '@/api/catalog'
import { personCatalogRoute } from '@/api/catalogFilters'
import { loadLocalServer, localServerId, localServerName, serverApi, serverFromQuery, serverQuery, type ServerRef } from '@/api/federation'
import { watchlistApi } from '@/api/watchlist'
import BaseButton from '@/components/BaseButton.vue'
import CollapsibleText from '@/components/CollapsibleText.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import CollectionDialog from '@/components/CollectionDialog.vue'
import ConfirmDialog from '@/components/ConfirmDialog.vue'
import ItemEditDialog from '@/components/ItemEditDialog.vue'
import ItemInfoDialog from '@/components/ItemInfoDialog.vue'
import MatchDialog from '@/components/MatchDialog.vue'
import PosterCard from '@/components/PosterCard.vue'
import HorizontalRail from '@/components/HorizontalRail.vue'
import TmdbCollectionRail from '@/components/TmdbCollectionRail.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useMenuInViewport } from '@/composables/useMenuInViewport'
import { useAuthStore } from '@/stores/auth'
import { detectCaps } from '@/utils/caps'
import { defaultChoice } from '@/utils/defaultVersion'
import { channelLayout, formatBytes, formatRuntime, languageKey, languageName } from '@/utils/format'
import { withServerImages } from '@/utils/itemImages'
import { formatClock } from '@/utils/player'
import {
  audioRule,
  originalLanguageKey,
  preferredSubtitles,
  selectionForVersion,
  subtitleRule,
} from '@/utils/trackPreferences'

const props = defineProps<{ id: string }>()
const { t, d, locale } = useI18n()
const router = useRouter()
const auth = useAuthStore()
const errorMessage = useErrorMessage()

/** A version the user can read, with the server and item holding it. */
interface VersionChoice {
  server: ServerRef
  itemId: string
  positionSeconds: number
  resumeSelection?: PlaybackSelection | null
  version: Version
}

/** A copy of a series or season, which switches server as a whole. */
interface ServerChoice {
  server: ServerRef
  itemId: string
}

const item = ref<ItemDetail | null>(null)
const error = ref('')
const choices = ref<VersionChoice[]>([])
const versionId = ref<string>('')
const serverChoices = ref<ServerChoice[]>([])
const matchOpen = ref(false)
const editOpen = ref(false)
const collectionOpen = ref(false)
const revertOpen = ref(false)
const removeMatchOpen = ref(false)
const infoOpen = ref(false)
const refreshing = ref(false)
const actionsOpen = ref(false)
const actionsMenu = ref<HTMLElement | null>(null)
const actionsPanel = ref<HTMLElement | null>(null)
// On narrow viewports the button can sit near the right edge: keep the menu on screen.
useMenuInViewport(actionsPanel, actionsOpen)
const route = useRoute()
// Null when this server holds the item; otherwise the paired server the page is read from.
const server = serverFromQuery(route.query)

function refOf(source: CardSource): ServerRef {
  return { serverId: source.serverId, serverName: source.serverName, baseUrl: source.serverUrl ?? null }
}

/** Lists the versions of the title across every server holding it, the heaviest first. */
async function loadChoices(primary: ItemDetail): Promise<void> {
  let sources = primary.sources
  if (server && primary.tmdbId) {
    // A paired server only knows its own copies: this server tells whether the title is listed on any of them.
    const title = await catalogApi.titleSources(primary.kind, primary.tmdbId)
    sources = title.sources
    // Through the ref, so that the page updates.
    if (title.inWatchlist && item.value?.id === primary.id) item.value.inWatchlist = true
  } else if (server) {
    sources = []
  }

  const localId = localServerId.value ?? ''
  const primaryRef: ServerRef = server ?? {
    serverId: localId,
    serverName: sources.find((s) => s.serverId === localId)?.serverName ?? localServerName.value,
    baseUrl: null,
  }

  // Series and seasons have no playable version: their other copies are offered as servers, without being fetched.
  const copies = sources.map((s) => ({ server: refOf(s), itemId: s.itemId }))
  if (!copies.some((c) => c.itemId === primary.id)) copies.unshift({ server: primaryRef, itemId: primary.id })
  serverChoices.value = primary.children.length ? copies : []

  const seen = new Set([`${primaryRef.serverId}/${primary.id}`])
  const others = primary.children.length
    ? []
    : sources.filter((s) => {
        const key = `${s.serverId}/${s.itemId}`
        if (seen.has(key)) return false
        seen.add(key)
        return true
      })
  const fetched = await Promise.allSettled(others.map((s) => serverApi<ItemDetail>(refOf(s), `/items/${s.itemId}`)))

  const list: VersionChoice[] = []
  const add = (ref: ServerRef, detail: ItemDetail) => {
    for (const version of detail.versions) {
      list.push({ server: ref, itemId: detail.id, positionSeconds: detail.positionSeconds, resumeSelection: detail.resumeSelection, version })
    }
  }
  add(primaryRef, primary)
  fetched.forEach((res, i) => {
    if (res.status === 'fulfilled') add(refOf(others[i]), res.value)
  })

  if (!list.some((c) => c.version.id === versionId.value)) {
    versionId.value = defaultChoice(list, localId, detectCaps())?.version.id ?? ''
  }
  choices.value = [...list].sort((a, b) => b.version.size - a.version.size)
}

async function load() {
  error.value = ''
  try {
    await loadLocalServer()
    const primary = withServerImages(server, await serverApi<ItemDetail>(server, `/items/${props.id}`))
    item.value = primary
    await loadChoices(primary)
  } catch (err) {
    error.value = errorMessage(err)
  }
}
function closeActionsOnOutsideClick(event: PointerEvent) {
  if (actionsMenu.value && !actionsMenu.value.contains(event.target as Node)) actionsOpen.value = false
}
function closeActionsOnEscape(event: KeyboardEvent) {
  if (event.key === 'Escape') actionsOpen.value = false
}
onMounted(() => {
  void load()
  document.addEventListener('pointerdown', closeActionsOnOutsideClick)
  document.addEventListener('keydown', closeActionsOnEscape)
})
onUnmounted(() => {
  document.removeEventListener('pointerdown', closeActionsOnOutsideClick)
  document.removeEventListener('keydown', closeActionsOnEscape)
})

/** Shows the series as another server holds it; closing the page still goes back to where it was opened from. */
function onServerPicked(event: Event) {
  const choice = serverChoices.value.find((c) => c.itemId === (event.target as HTMLSelectElement).value)
  if (choice) void router.replace({ name: 'item', params: { id: choice.itemId }, query: serverQuery(choice.server) })
}

const selected = computed(() => choices.value.find((c) => c.version.id === versionId.value) ?? null)
const version = computed(() => selected.value?.version ?? null)

// Tracks the player opens with: saved tracks on resume, otherwise the learnt rules.
// Subtitles are keyed "i<index>" for the file's, "e<id>" for those
// downloaded online, "" for none.
const audioIndex = ref<number | null>(null)
const subtitleChoice = ref('')
const originalLanguage = computed(() => originalLanguageKey(item.value?.originalLanguage))
const interfaceLanguage = computed(() => languageKey(locale.value))
const audioLanguage = computed(() => languageKey(version.value?.audio.find((a) => a.index === audioIndex.value)?.language))

function presetSubtitles() {
  const v = version.value
  const pick = preferredSubtitles(v?.subtitles ?? [], v?.externalSubtitles ?? [], audioLanguage.value, auth.trackPreferences, interfaceLanguage.value)
  subtitleChoice.value = pick.subtitleIndex !== null ? `i${pick.subtitleIndex}` : pick.externalSubtitleId ? `e${pick.externalSubtitleId}` : ''
}
watch(
  version,
  (v) => {
    if (!v) {
      audioIndex.value = null
      subtitleChoice.value = ''
      return
    }
    const choice = selected.value
    const pick = selectionForVersion(v, originalLanguage.value, auth.trackPreferences, interfaceLanguage.value,
      choice && choice.positionSeconds > 0 ? choice.resumeSelection : null)
    audioIndex.value = pick.audioIndex
    subtitleChoice.value = pick.subtitleIndex !== null ? `i${pick.subtitleIndex}` : pick.externalSubtitleId ? `e${pick.externalSubtitleId}` : ''
  },
  { immediate: true },
)

/** A track picked here teaches a rule for the next titles; the subtitles follow the rule of the new audio language. */
function onAudioPicked() {
  auth.learnTrackRules(audioRule(version.value?.audio.find((a) => a.index === audioIndex.value)?.language, originalLanguage.value))
  presetSubtitles()
}
function onSubtitlePicked() {
  const v = version.value
  const choice = subtitleChoice.value
  const language = choice.startsWith('i')
    ? v?.subtitles.find((s) => `i${s.index}` === choice)?.language
    : choice.startsWith('e')
      ? v?.externalSubtitles.find((s) => `e${s.id}` === choice)?.language
      : null
  auth.learnTrackRules(subtitleRule(audioLanguage.value, language))
}

const selectClass =
  'w-full max-w-md truncate rounded-lg border border-white/10 bg-surface-800/80 px-3 py-1.5 text-sm text-slate-100 focus:border-accent-500 focus:outline-none'

// Once one row shows a selector, plain-text rows get the same box (transparent border,
// same padding) so every row has the same height and the values line up.
const hasSelector = computed(
  () =>
    serverChoices.value.length > 1 ||
    choices.value.length > 1 ||
    (version.value?.audio.length ?? 0) > 1 ||
    (version.value?.subtitles.length ?? 0) > 0 ||
    (version.value?.externalSubtitles.length ?? 0) > 0,
)
const readonlyClass = computed(() =>
  hasSelector.value ? 'block max-w-md truncate border border-transparent px-3 py-1.5' : undefined,
)

function versionLabel(c: VersionChoice): string {
  return [c.server.serverName, c.version.label, formatBytes(c.version.size, locale.value)].filter(Boolean).join(' · ')
}

function subtitleLabel(s: Track): string {
  // An <option> cannot hold an icon: image subtitles get a warning sign, explained by the note under the list.
  return trackLabel(s) + (s.forced ? ` (${t('catalog.forced')})` : '') + (s.imageBased ? ' ⚠' : '')
}
/** Image subtitles (PGS, VobSub) are burned into the picture, so the server has to transcode the video. */
const subtitleNeedsTranscode = computed(() => {
  const choice = subtitleChoice.value
  return choice.startsWith('i') && !!version.value?.subtitles.find((s) => `i${s.index}` === choice)?.imageBased
})
function externalLabel(s: ExternalSubtitle): string {
  return [languageName(s.language, locale.value) ?? s.language, s.hearingImpaired ? t('subtitleSearch.hearingImpairedShort') : null, s.release]
    .filter(Boolean)
    .join(' · ')
}
/** File locations of this server's copy, only sent to admins. */
const paths = computed(() => (server ? [] : (item.value?.versions.map((v) => v.path).filter((p): p is string => !!p) ?? [])))
const hasLocation = computed(() => !server && (!!item.value?.folder || paths.value.length > 0))
const hasOwnMetadata = computed(() => ['movie', 'series', 'video'].includes(item.value?.kind ?? ''))
// Movies and videos can be grouped with other titles in a collection.
const collectable = computed(() => item.value?.kind === 'movie' || item.value?.kind === 'video')
/** Metadata actions, for admins on the items this server holds. */
const adminActions = computed(() => auth.isAdmin && !server && hasOwnMetadata.value)
/** Any user can save the file of the selected version, from the server holding it. */
const downloadable = computed(() => !!selected.value && !selected.value.version.error)
const downloading = ref(false)
const backdrop = computed(() => item.value?.backdropUrl ?? (item.value?.kind === 'episode' ? item.value.thumbUrl : null))
// Seasons and episodes have no backdrop of their own: the series' one is not loaded to keep a single request.
const poster = computed(() => (item.value?.kind === 'episode' || item.value?.kind === 'video' ? null : item.value?.posterUrl))

const displayTitle = computed(() => (item.value ? itemTitle(item.value) : ''))
/** Seasons and episodes are titled by their series, their own name coming below. */
const seriesAncestor = computed(() => item.value?.ancestors.find((a) => a.kind === 'series'))
const seasonAncestor = computed(() => item.value?.ancestors.find((a) => a.kind === 'season'))
/** The season above an episode, always by number: its own name is on its page. */
const seasonLabel = computed(() => {
  const n = seasonAncestor.value?.seasonNumber ?? item.value?.seasonNumber
  if (n === undefined) return seasonAncestor.value?.title ?? ''
  return n === 0 ? t('catalog.specials') : t('catalog.season', { n })
})
/** Number of an episode, left out when its title only repeats it ("Episode 4"). */
const episodeLabel = computed(() => {
  const it = item.value
  if (it?.kind !== 'episode' || it.episodeNumber === undefined) return ''
  if (!it.episodeNumberEnd && displayTitle.value === t('catalog.episode', { n: it.episodeNumber })) return ''
  return `E${String(it.episodeNumber).padStart(2, '0')}${it.episodeNumberEnd ? `-E${String(it.episodeNumberEnd).padStart(2, '0')}` : ''}`
})

function itemTitle(it: Pick<ItemDetail, 'kind' | 'title' | 'seasonNumber' | 'episodeNumber'>): string {
  if (it.kind === 'season') return it.seasonNumber === 0 ? t('catalog.specials') : it.title || t('catalog.season', { n: it.seasonNumber })
  if (it.kind === 'episode') return it.title || t('catalog.episode', { n: it.episodeNumber })
  return it.title
}

const formatRating = (rating: number) =>
  new Intl.NumberFormat(locale.value, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(rating)

const metaLine = computed(() => {
  const it = item.value
  if (!it) return []
  const parts: string[] = []
  // Under the title of the series, the season and episode numbers are already in the subtitle.
  if (it.kind === 'episode' && it.seasonNumber !== undefined && !seriesAncestor.value) {
    parts.push(`S${String(it.seasonNumber).padStart(2, '0')}E${String(it.episodeNumber).padStart(2, '0')}${it.episodeNumberEnd ? `-E${String(it.episodeNumberEnd).padStart(2, '0')}` : ''}`)
  }
  if (it.releaseDate && it.kind === 'episode') parts.push(d(new Date(it.releaseDate)))
  else if (it.year) parts.push(String(it.year))
  const runtime = formatRuntime(it.runtimeMinutes ?? (version.value?.durationSeconds ? Math.round(version.value.durationSeconds / 60) : null))
  if (runtime) parts.push(runtime)
  return parts
})

const childrenTitle = computed(() => {
  return item.value?.kind === 'series' ? t('catalog.seasons') : t('catalog.episodes')
})

function childTitle(c: ChildItem): string {
  if (c.kind === 'episode') {
    const n = `${c.episodeNumber}${c.episodeNumberEnd ? `-${c.episodeNumberEnd}` : ''}`
    return `${n}. ${c.title || t('catalog.episode', { n: c.episodeNumber })}`
  }
  return itemTitle(c)
}

function trackLabel(tr: { language?: string; title?: string; codec: string; channels?: number }, audio = false): string {
  const original = audio && !!originalLanguage.value && languageKey(tr.language) === originalLanguage.value
  return [languageName(tr.language, locale.value) ?? tr.title ?? '?', original ? t('catalog.originalVersion') : null, tr.codec.toUpperCase(), channelLayout(tr.channels)]
    .filter(Boolean)
    .join(' · ')
}

function play(fromStart = false) {
  const c = selected.value
  if (!c) return
  const resumeAt = fromStart ? 0 : c.positionSeconds
  const subtitles = subtitleChoice.value
  void router.push({
    name: 'watch',
    params: { id: c.itemId },
    query: {
      ...serverQuery(c.server),
      v: c.version.id,
      ...(resumeAt ? { t: Math.floor(resumeAt) } : {}),
      ...(audioIndex.value !== null ? { a: audioIndex.value } : {}),
      // "off" keeps the player from choosing subtitles again.
      ...(subtitles.startsWith('e') ? { e: subtitles.slice(1) } : { s: subtitles ? subtitles.slice(1) : 'off' }),
    },
  })
}

function targetLabel(tg: { kind: string; seasonNumber?: number; episodeNumber?: number }): string {
  if (tg.kind === 'episode') return `S${String(tg.seasonNumber ?? 0).padStart(2, '0')}E${String(tg.episodeNumber ?? 0).padStart(2, '0')}`
  return ''
}

/** Series and seasons play the item chosen by the server. */
function playTarget() {
  const tg = item.value?.playTarget
  if (!tg) return
  void router.push({
    name: 'watch',
    params: { id: tg.id },
    query: { ...serverQuery(server), ...(tg.resume ? { t: Math.floor(tg.positionSeconds) } : {}) },
  })
}

const primaryLabel = computed(() => {
  const it = item.value
  if (!it) return ''
  if (choices.value.length) {
    if (selected.value?.positionSeconds) return t('catalog.resume', { time: formatClock(selected.value.positionSeconds) })
    return it.watched ? t('catalog.rewatch') : t('catalog.play')
  }
  const tg = it.playTarget
  if (!tg) return ''
  if (tg.rewatch) return t('catalog.rewatch')
  return t(tg.resume ? 'catalog.continueEpisode' : 'catalog.playEpisode', { label: targetLabel(tg) })
})

const togglingWatched = ref(false)
const watchedLabel = computed(() => (item.value?.watched ? t('catalog.markUnwatched') : t('catalog.markWatched')))

async function toggleWatched(id: string, watched: boolean) {
  togglingWatched.value = true
  try {
    await serverApi(server, `/items/${id}/watched`, { method: watched ? 'DELETE' : 'POST' })
    await load()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    togglingWatched.value = false
  }
}

const togglingWatchlist = ref(false)
const watchlistLabel = computed(() => t(item.value?.inWatchlist ? 'catalog.removeFromWatchlist' : 'catalog.addToWatchlist'))

/**
 * Adds the title on the server it is read from, or removes every copy of it from the watchlist, whichever server
 * holds it, without reloading the page.
 */
async function toggleWatchlist() {
  const it = item.value
  if (!it) return
  togglingWatchlist.value = true
  try {
    if (it.inWatchlist && it.tmdbId) await watchlistApi.removeTitle(it.kind, it.tmdbId)
    else await watchlistApi.set(server, it.id, !it.inWatchlist)
    it.inWatchlist = !it.inWatchlist
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    togglingWatchlist.value = false
  }
}

/** Share of an episode already watched, for the bar on its thumbnail. */
function childProgress(c: ChildItem): number | null {
  return c.positionSeconds && c.runtimeMinutes ? c.positionSeconds / (c.runtimeMinutes * 60) : null
}

async function download() {
  const c = selected.value
  if (!c) return
  downloading.value = true
  try {
    startDownload(await downloadLink(c.server, c.version.id))
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    downloading.value = false
  }
}

async function refresh() {
  refreshing.value = true
  try {
    const res = await catalogApi.refresh(props.id)
    if (res.merged) return router.replace({ name: 'library', params: { id: item.value!.libraryId } })
    await load()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    refreshing.value = false
  }
}

function askRevert() {
  editOpen.value = false
  revertOpen.value = true
}

async function revertEdits() {
  const res = await catalogApi.revertMetadata(props.id)
  if (res.merged) return router.replace({ name: 'library', params: { id: item.value!.libraryId } })
  await load()
}

function askRemoveMatch() {
  editOpen.value = false
  removeMatchOpen.value = true
}

async function removeMatch() {
  await catalogApi.removeMatch(props.id)
  await load()
}

async function onMatched(merged: boolean) {
  if (merged) return router.replace({ name: 'library', params: { id: item.value!.libraryId } })
  await load()
}
</script>

<template>
  <main>
    <ErrorAlert v-if="error" class="mx-auto mt-8 max-w-screen-xl" :message="error" />
    <div v-else-if="!item" class="mx-auto max-w-screen-xl px-4 py-10 sm:px-8">
      <div class="h-96 animate-pulse rounded-2xl bg-surface-800/60" />
    </div>

    <template v-else>
      <section class="relative isolate z-10">
        <div aria-hidden="true" class="pointer-events-none absolute inset-0 -z-10 [mask-image:linear-gradient(to_bottom,black_50%,transparent)]">
          <img v-if="backdrop" :src="backdrop" alt="" class="absolute inset-0 size-full object-cover opacity-40" />
          <div class="absolute inset-0 bg-gradient-to-t from-surface-950 via-surface-950/80 to-surface-950/30" />
          <div class="absolute inset-0 bg-gradient-to-r from-surface-950 via-surface-950/60 to-transparent" />
        </div>

        <div class="relative mx-auto flex max-w-screen-xl flex-col gap-8 px-4 pt-10 pb-12 sm:px-8 md:flex-row md:items-start">
          <!-- Closing the page goes back to where it was opened from. -->
          <button
            type="button"
            class="absolute top-4 right-4 grid size-10 place-items-center rounded-full text-slate-300 transition hover:bg-white/10 hover:text-white sm:right-8"
            :aria-label="t('common.close')"
            :title="t('common.close')"
            @click="router.back()"
          >
            <X class="size-6" aria-hidden="true" />
          </button>
          <img
            v-if="poster"
            :src="poster"
            :alt="displayTitle"
            class="w-40 shrink-0 rounded-xl shadow-2xl shadow-black/60 ring-1 ring-white/10 md:w-56"
          />
          <div class="min-w-0 flex-1 md:pr-12">
            <!-- Without a poster, the title is level with the close button on narrow screens. -->
            <h1 class="text-3xl font-bold tracking-tight break-words md:text-5xl" :class="poster ? '' : 'pr-12 md:pr-0'">
              <RouterLink
                v-if="seriesAncestor"
                :to="{ name: 'item', params: { id: seriesAncestor.id }, query: serverQuery(server) }"
                class="decoration-2 underline-offset-4 hover:underline"
              >{{ seriesAncestor.title }}</RouterLink>
              <template v-else>{{ displayTitle }}</template>
            </h1>
            <p v-if="seriesAncestor" class="mt-2 text-xl font-semibold break-words text-slate-200 md:text-2xl">
              <template v-if="item.kind === 'episode'">
                <span class="font-medium text-slate-400">
                  <template v-if="seasonAncestor">
                    <RouterLink
                      :to="{ name: 'item', params: { id: seasonAncestor.id }, query: serverQuery(server) }"
                      class="underline-offset-4 hover:text-white hover:underline"
                    >{{ seasonLabel }}</RouterLink>
                    ·
                  </template>
                  <template v-if="episodeLabel">{{ episodeLabel }} · </template>
                </span>
              </template>
              {{ displayTitle }}
            </p>
            <p v-if="item.originalTitle && item.originalTitle !== item.title" class="mt-1 text-slate-400">{{ item.originalTitle }}</p>
            <p class="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-slate-300">
              <span v-for="(m, i) in metaLine" :key="i">{{ m }}</span>
              <span v-if="item.rating" class="inline-flex items-center gap-1.5" title="TMDB">
                <img src="/tmdb-logo-short.svg" alt="TMDB" class="h-3.5 w-auto" />
                <span>{{ formatRating(item.rating) }}</span>
              </span>
              <a
                v-if="item.imdbRating"
                :href="item.imdbId ? `https://www.imdb.com/title/${item.imdbId}/` : undefined"
                target="_blank"
                rel="noopener noreferrer"
                class="inline-flex items-center gap-1.5 hover:text-white"
                :title="t('catalog.imdbRatingTitle', { rating: formatRating(item.imdbRating), votes: new Intl.NumberFormat(locale).format(item.imdbVotes ?? 0) })"
              >
                <span class="rounded-sm bg-[#f5c518] px-1 text-[0.7rem] leading-4 font-black text-black">IMDb</span>
                <span>{{ formatRating(item.imdbRating) }}</span>
              </a>
              <span v-for="g in item.genres" :key="g" class="rounded-full border border-white/15 px-2 py-0.5 text-xs">{{ g }}</span>
              <span v-if="auth.isAdmin && item.matchStatus === 'unmatched'" class="rounded-full bg-amber-500/20 px-2 py-0.5 text-xs text-amber-300">
                {{ t('catalog.unidentified') }}
              </span>
            </p>
            <p v-if="item.tagline" class="mt-4 text-lg text-slate-300 italic">{{ item.tagline }}</p>
            <CollapsibleText v-if="item.overview" :text="item.overview" class="mt-3 max-w-3xl leading-relaxed text-slate-300" />

            <div class="mt-6 flex flex-wrap items-center gap-3">
              <!-- When resuming, the restart choice is attached to the play button so both clearly open the player. -->
              <div v-if="choices.length" class="inline-flex">
                <BaseButton
                  variant="primary"
                  class="px-6 py-2.5 text-base"
                  :class="selected?.positionSeconds ? '!rounded-r-none' : ''"
                  @click="play()"
                >
                  ▶ {{ primaryLabel }}
                </BaseButton>
                <BaseButton
                  v-if="selected?.positionSeconds"
                  variant="primary"
                  class="!rounded-l-none border-l border-surface-950/25 !px-3"
                  :aria-label="t('catalog.fromStart')"
                  :title="t('catalog.fromStart')"
                  @click="play(true)"
                >
                  <RotateCcw class="size-5" aria-hidden="true" />
                </BaseButton>
              </div>
              <BaseButton v-else-if="item.playTarget" variant="primary" class="px-6 py-2.5 text-base" @click="playTarget">
                ▶ {{ primaryLabel }}
              </BaseButton>
              <BaseButton
                v-if="choices.length || item.playTarget"
                class="!px-2.5"
                :class="item.watched ? 'border-accent-500 border-2' : ''"
                :loading="togglingWatched"
                :aria-pressed="item.watched"
                :aria-label="watchedLabel"
                :title="watchedLabel"
                @click="toggleWatched(item.id, item.watched)"
              >
                <Check v-if="!togglingWatched" class="size-5" :stroke-width="2.5" aria-hidden="true" />
              </BaseButton>
              <BaseButton
                v-if="item.ancestors.length === 0"
                class="!px-2.5"
                :class="item.inWatchlist ? '!text-rose-400 hover:!text-rose-300' : ''"
                :loading="togglingWatchlist"
                :aria-pressed="item.inWatchlist"
                :aria-label="watchlistLabel"
                :title="watchlistLabel"
                @click="toggleWatchlist"
              >
                <Heart v-if="!togglingWatchlist" class="size-5" :fill="item.inWatchlist ? 'currentColor' : 'none'" aria-hidden="true" />
              </BaseButton>
              <BaseButton v-if="hasLocation && !adminActions" class="!px-2.5" :aria-label="t('catalog.details')" :title="t('catalog.details')" @click="infoOpen = true">
                <Info class="size-5" aria-hidden="true" />
              </BaseButton>
              <div v-if="adminActions || downloadable" ref="actionsMenu" class="relative">
                <BaseButton
                  class="!px-2.5"
                  aria-haspopup="menu"
                  :aria-expanded="actionsOpen"
                  :aria-label="t('common.actions')"
                  :title="t('common.actions')"
                  @click="actionsOpen = !actionsOpen"
                >
                  <Ellipsis class="size-5" aria-hidden="true" />
                </BaseButton>
                <div
                  v-if="actionsOpen"
                  ref="actionsPanel"
                  role="menu"
                  class="absolute left-0 z-20 mt-2 w-64 rounded-lg bg-surface-800 p-1 shadow-lg ring-1 ring-white/10"
                  @click="actionsOpen = false"
                >
                  <button
                    v-if="downloadable"
                    type="button"
                    role="menuitem"
                    :disabled="downloading"
                    class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100 disabled:opacity-50"
                    data-testid="download-version"
                    @click="download"
                  >
                    {{ t('catalog.download') }}
                  </button>
                  <template v-if="adminActions">
                    <button v-if="hasLocation" type="button" role="menuitem" class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100" @click="infoOpen = true">
                      {{ t('catalog.details') }}
                    </button>
                    <button type="button" role="menuitem" class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100" @click="editOpen = true">
                      {{ t('catalog.editMetadata') }}
                    </button>
                    <button v-if="collectable" type="button" role="menuitem" class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100" @click="collectionOpen = true">
                      {{ t('catalog.collection') }}
                    </button>
                    <button v-if="item.kind !== 'video'" type="button" role="menuitem" class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100" @click="matchOpen = true">
                      {{ t('catalog.fixMatch') }}
                    </button>
                    <button type="button" role="menuitem" :disabled="refreshing" class="block w-full rounded-md px-3 py-2 text-left text-sm text-slate-300 transition hover:bg-white/5 hover:text-slate-100 disabled:opacity-50" @click="refresh">
                      {{ t('catalog.refresh') }}
                    </button>
                  </template>
                </div>
              </div>
            </div>

            <!-- One row per choice: a selector when there are several options, plain text otherwise. Names sit on the first
                 line of their value, whatever follows it. The version of a series or season is the server holding it. -->
            <dl v-if="serverChoices.length" class="mt-6 grid max-w-3xl gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr] sm:items-baseline">
              <dt id="item-server" class="text-slate-500">{{ t('catalog.version') }}</dt>
              <dd class="min-w-0 text-slate-300">
                <select v-if="serverChoices.length > 1" :value="item.id" aria-labelledby="item-server" :class="selectClass" @change="onServerPicked">
                  <option v-for="c in serverChoices" :key="c.itemId" :value="c.itemId">{{ c.server.serverName }}</option>
                </select>
                <span v-else :class="readonlyClass">{{ serverChoices[0].server.serverName }}</span>
              </dd>
            </dl>
            <dl v-else-if="version" class="mt-6 grid max-w-3xl gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr] sm:items-baseline">
              <dt id="item-version" class="text-slate-500">{{ t('catalog.version') }}</dt>
              <dd class="min-w-0 text-slate-300">
                <select v-if="choices.length > 1" v-model="versionId" aria-labelledby="item-version" :class="selectClass">
                  <option v-for="c in choices" :key="c.version.id" :value="c.version.id">{{ versionLabel(c) }}</option>
                </select>
                <span v-else-if="selected" :class="readonlyClass">{{ versionLabel(selected) }}</span>
              </dd>
              <dt id="item-audio" class="text-slate-500">{{ t('catalog.audio') }}</dt>
              <dd class="min-w-0 text-slate-300">
                <select v-if="version.audio.length > 1" v-model="audioIndex" aria-labelledby="item-audio" @change="onAudioPicked" :class="selectClass">
                  <option v-for="a in version.audio" :key="a.index" :value="a.index">{{ trackLabel(a, true) }}</option>
                </select>
                <span v-else :class="readonlyClass">{{ version.audio[0] ? trackLabel(version.audio[0], true) : t('catalog.none') }}</span>
              </dd>
              <dt id="item-subtitles" class="text-slate-500">{{ t('catalog.subtitles') }}</dt>
              <dd class="min-w-0 text-slate-300">
                <select
                  v-if="version.subtitles.length || version.externalSubtitles.length"
                  v-model="subtitleChoice"
                  aria-labelledby="item-subtitles"
                  @change="onSubtitlePicked"
                  :class="selectClass"
                >
                  <option value="">{{ t('catalog.none') }}</option>
                  <option
                    v-for="s in version.subtitles"
                    :key="s.index"
                    :value="`i${s.index}`"
                    :title="s.imageBased ? t('catalog.subtitleTranscode') : undefined"
                  >
                    {{ subtitleLabel(s) }}
                  </option>
                  <option v-for="s in version.externalSubtitles" :key="s.id" :value="`e${s.id}`">{{ externalLabel(s) }}</option>
                </select>
                <span v-else :class="readonlyClass">{{ t('catalog.none') }}</span>
                <p v-if="subtitleNeedsTranscode" class="mt-1 text-xs text-amber-400" data-testid="subtitle-transcode">⚠ {{ t('catalog.subtitleTranscode') }}</p>
              </dd>
              <template v-if="version.error">
                <dt class="text-amber-400">{{ t('catalog.unreadable') }}</dt>
                <dd class="truncate font-mono text-xs text-amber-300/80" :title="version.error">{{ version.error }}</dd>
              </template>
            </dl>
          </div>
        </div>
      </section>

      <div class="mx-auto max-w-screen-xl space-y-12 px-4 pb-16 sm:px-8">
        <section v-if="item.children.length">
          <h2 class="mb-4 text-xl font-semibold">{{ childrenTitle }}</h2>

          <ul v-if="item.kind === 'series'" class="grid grid-cols-2 gap-x-4 gap-y-6 sm:grid-cols-4 lg:grid-cols-6">
            <li v-for="c in item.children" :key="c.id">
              <PosterCard
                :to="{ name: 'item', params: { id: c.id }, query: serverQuery(server) }"
                :title="childTitle(c)"
                :subtitle="c.childCount ? t('catalog.episodeCount', c.childCount) : null"
                :image-url="c.posterUrl ?? item.posterUrl"
                :watched="c.watched"
                :unwatched="c.unwatchedCount"
              />
            </li>
          </ul>

          <ul v-else class="divide-y divide-white/5 overflow-hidden rounded-2xl border border-white/5 bg-surface-900/60">
            <li v-for="c in item.children" :key="c.id" class="relative">
              <RouterLink :to="{ name: 'item', params: { id: c.id }, query: serverQuery(server) }" class="group flex gap-4 p-4 pr-14 transition hover:bg-white/[0.03]">
                <div class="relative aspect-video w-40 shrink-0 overflow-hidden rounded-lg bg-surface-800 sm:w-56">
                  <img v-if="c.thumbUrl" :src="c.thumbUrl" alt="" loading="lazy" class="size-full object-cover" />
                  <div v-if="childProgress(c)" class="absolute inset-x-0 bottom-0 h-1.5 bg-black/60">
                    <div class="h-full bg-accent-400" :style="{ width: Math.min(childProgress(c)!, 1) * 100 + '%' }" />
                  </div>
                </div>
                <div class="min-w-0 py-1">
                  <p class="font-semibold group-hover:text-white">{{ childTitle(c) }}</p>
                  <p class="mt-0.5 text-xs text-slate-500">
                    {{ [c.releaseDate ? d(new Date(c.releaseDate)) : null, formatRuntime(c.runtimeMinutes)].filter(Boolean).join(' · ') }}
                  </p>
                  <p v-if="c.overview" class="mt-2 line-clamp-2 text-sm text-slate-400">{{ c.overview }}</p>
                </div>
              </RouterLink>
              <button
                type="button"
                class="absolute top-4 right-4 grid size-8 place-items-center rounded-full transition hover:bg-white/10"
                :class="c.watched ? 'text-accent-300' : 'text-slate-600 hover:text-slate-300'"
                :title="c.watched ? t('catalog.markUnwatched') : t('catalog.markWatched')"
                :aria-label="c.watched ? t('catalog.markUnwatched') : t('catalog.markWatched')"
                :aria-pressed="c.watched"
                :disabled="togglingWatched"
                @click="toggleWatched(c.id, c.watched)"
              >
                <svg viewBox="0 0 24 24" class="size-5" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12l5 5L20 7" /></svg>
              </button>
            </li>
          </ul>
        </section>

        <section v-if="item.directorCredits.length || item.cast.length">
          <h2 class="mb-4 text-xl font-semibold">{{ t('catalog.cast') }}</h2>
          <p v-if="item.directorCredits.length" class="mb-4 text-sm text-slate-400">
            {{ item.kind === 'series' ? t('catalog.createdBy') : t('catalog.directedBy') }} :
            <template v-for="(p, i) in item.directorCredits" :key="p.name">
              <template v-if="i">, </template>
              <RouterLink
                v-if="p.id"
                :to="personCatalogRoute(item.kind, 'creators', p.id)"
                :title="t('catalog.personTitles', { name: p.name })"
                class="text-slate-200 underline-offset-4 hover:text-white hover:underline"
              >{{ p.name }}</RouterLink>
              <span v-else class="text-slate-200">{{ p.name }}</span>
            </template>
          </p>
          <HorizontalRail :label="t('catalog.cast')" list-class="-mx-4 -mt-1 px-4 pt-1 pb-2 sm:-mx-8 sm:px-8">
            <li v-for="c in item.cast" :key="c.name + c.character" class="w-28 shrink-0 text-center">
              <component
                :is="c.id ? RouterLink : 'div'"
                v-bind="c.id ? { to: personCatalogRoute(item.kind, 'actors', c.id), title: t('catalog.personTitles', { name: c.name }) } : {}"
                class="group block rounded-lg outline-none"
              >
                <div class="mx-auto size-24 overflow-hidden rounded-full bg-surface-800 ring-1 ring-white/10 transition group-hover:ring-2 group-hover:ring-accent-400 group-focus-visible:ring-2 group-focus-visible:ring-accent-400">
                  <img v-if="c.photoUrl" :src="c.photoUrl" :alt="c.name" loading="lazy" class="size-full object-cover" />
                </div>
                <p class="mt-2 truncate text-sm font-medium" :class="{ 'group-hover:text-white': c.id }">{{ c.name }}</p>
                <p v-if="c.character" class="truncate text-xs text-slate-500">{{ c.character }}</p>
              </component>
            </li>
          </HorizontalRail>
        </section>

        <section v-if="item.collection.length">
          <h2 class="mb-4 text-xl font-semibold">{{ t('catalog.collection') }}</h2>
          <ul class="grid grid-cols-2 gap-x-4 gap-y-6 sm:grid-cols-4 lg:grid-cols-6">
            <li v-for="c in item.collection" :key="c.id">
              <PosterCard
                :to="{ name: 'item', params: { id: c.id }, query: serverQuery(server) }"
                :title="c.title"
                :subtitle="c.year ? String(c.year) : null"
                :image-url="c.posterUrl"
                :landscape="c.kind === 'video'"
                :watched="c.watched"
              />
            </li>
          </ul>
        </section>

        <TmdbCollectionRail v-if="item.kind === 'movie' && item.tmdbCollectionId" :collection-id="item.tmdbCollectionId" :item-id="item.id" :metadata-language="item.metadataLanguage" />
      </div>

      <MatchDialog
        v-if="auth.isAdmin && !server"
        v-model:open="matchOpen"
        :item-id="item.id"
        :kind="item.kind"
        :title="item.title"
        :year="item.year"
        :folder="item.folder"
        :paths="paths"
        @matched="onMatched"
      />
      <template v-if="auth.isAdmin && !server && hasOwnMetadata">
        <ItemEditDialog v-model:open="editOpen" :item="item" @saved="load" @revert="askRevert" @remove-match="askRemoveMatch" />
        <CollectionDialog v-if="collectable" v-model:open="collectionOpen" :item-id="item.id" :title="item.title" @saved="load" />
        <ConfirmDialog
          v-model:open="revertOpen"
          :title="t('catalog.editRevert')"
          :message="t('catalog.editRevertConfirm')"
          :confirm-label="t('catalog.editRevertButton')"
          :action="revertEdits"
        />
        <ConfirmDialog
          v-model:open="removeMatchOpen"
          :title="t('catalog.matchRemove')"
          :message="t('catalog.matchRemoveConfirm', { provider: item.fankaiId != null ? t('catalog.matchProviderFanKai') : t('catalog.matchProviderTmdb') })"
          :confirm-label="t('catalog.matchRemoveButton')"
          :action="removeMatch"
        />
      </template>
      <ItemInfoDialog v-if="hasLocation" v-model:open="infoOpen" :folder="item.folder" :paths="paths" />
    </template>
  </main>
</template>
