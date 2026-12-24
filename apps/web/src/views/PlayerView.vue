<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useTemplateRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { type ExternalSubtitle, type ItemDetail, type Track } from '@/api/catalog'
import { absoluteUrl, serverApi, serverFromQuery, serverQuery } from '@/api/federation'
import { playbackTransport } from '@/api/playback'
import { subtitlesApi } from '@/api/subtitles'
import BaseButton from '@/components/BaseButton.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import SubtitleSearchDialog from '@/components/SubtitleSearchDialog.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { usePlayback } from '@/composables/usePlayback'
import { BANDWIDTH_LIMITS, formatBitrate, type BandwidthChoice } from '@/utils/bandwidth'
import { useAuthStore } from '@/stores/auth'
import { channelLayout, languageKey, languageName } from '@/utils/format'
import { formatClock } from '@/utils/player'
import {
  loadSubtitleStyle,
  saveSubtitleStyle,
  SUBTITLE_BACKGROUNDS,
  SUBTITLE_SIZES,
  SUBTITLE_WEIGHTS,
  subtitleClasses,
  type SubtitleStyle,
} from '@/utils/subtitleStyle'
import {
  audioRule,
  defaultAudio,
  originalLanguageKey,
  preferredSubtitles,
  selectionForVersion,
  subtitleRule,
} from '@/utils/trackPreferences'

const props = defineProps<{ id: string }>()
const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const errorMessage = useErrorMessage()
// Null when this server holds the file; otherwise the paired server that does.
const server = serverFromQuery(route.query)

const item = ref<ItemDetail | null>(null)
const loadError = ref('')

onMounted(async () => {
  try {
    item.value = await serverApi<ItemDetail>(server, `/items/${props.id}`)
  } catch (err) {
    loadError.value = errorMessage(err)
    return
  }
  const v = version.value
  if (!v) {
    loadError.value = t('player.unavailable')
    return
  }
  const prefs = auth.trackPreferences
  const interfaceLanguage = languageKey(locale.value)
  const saved = startAt > 0 ? item.value.resumeSelection : null
  const initial = selectionForVersion(v, originalLanguage.value, prefs, interfaceLanguage, saved)
  if (route.query.a === undefined) audioIndex.value = initial.audioIndex
  // Tracks from the URL that this version does not have fall back to the server's choice.
  if (!v.audio.some((a) => a.index === audioIndex.value)) audioIndex.value = null
  if (route.query.s === undefined && route.query.e === undefined) {
    const audio = v.audio.find((a) => a.index === audioIndex.value) ?? defaultAudio(v.audio)
    const pick = route.query.a === undefined || audioIndex.value === initial.audioIndex
      ? initial : preferredSubtitles(v.subtitles, v.externalSubtitles ?? [], languageKey(audio?.language), prefs, interfaceLanguage)
    subtitleIndex.value = pick.subtitleIndex
    externalSubtitleId.value = pick.externalSubtitleId
  }
  if (!v.subtitles.some((s) => s.index === subtitleIndex.value)) subtitleIndex.value = null
  if (!v.externalSubtitles?.some((s) => s.id === externalSubtitleId.value)) externalSubtitleId.value = null
  player.init()
})

const originalLanguage = computed(() => originalLanguageKey(item.value?.originalLanguage))

const version = computed(() => {
  const wanted = typeof route.query.v === 'string' ? route.query.v : startAt > 0 ? item.value?.resumeSelection?.versionId : ''
  return item.value?.versions.find((v) => v.id === wanted && !v.error) ?? item.value?.versions.find((v) => !v.error) ?? null
})

const title = computed(() => {
  const it = item.value
  if (!it) return ''
  if (it.kind === 'episode') {
    const code = `S${String(it.seasonNumber ?? 0).padStart(2, '0')}E${String(it.episodeNumber ?? 0).padStart(2, '0')}`
    return [it.ancestors[0]?.title, code, it.title].filter(Boolean).join(' · ')
  }
  return it.title
})

/** Films and videos show their year next to the title; episodes already carry their context. */
const titleYear = computed(() => {
  const it = item.value
  return it && it.kind !== 'episode' && it.year ? String(it.year) : null
})

// --- logo while paused -----------------------------------------------------------------------------

const logoFailed = ref(false)
// A peer answers with URLs relative to its own origin.
const logoUrl = computed(() => (logoFailed.value ? null : absoluteUrl(server, item.value?.logoUrl ?? null)))

const startAt = Number(route.query.t) > 0 ? Number(route.query.t) : 0

/** A track index picked on the item page, or null when the query does not hold one. */
function queryIndex(value: unknown): number | null {
  if (typeof value !== 'string' || value === '') return null
  const n = Number(value)
  return Number.isInteger(n) && n >= 0 ? n : null
}

const videoEl = useTemplateRef<HTMLVideoElement>('video')
const stage = useTemplateRef<HTMLElement>('stage')
const controlsFooter = useTemplateRef<HTMLElement>('controlsFooter')

const player = usePlayback(videoEl, {
  versionId: () => version.value?.id ?? '',
  initial: {
    start: startAt,
    audioIndex: queryIndex(route.query.a),
    subtitleIndex: queryIndex(route.query.s),
    externalSubtitleId: typeof route.query.e === 'string' && route.query.e ? route.query.e : null,
  },
  onEnded: finish,
  transport: playbackTransport(server),
})
const { session, status, position, buffered, paused, waiting, volume, muted, audioIndex, subtitleIndex, externalSubtitleId, subtitleLoad } =
  player
const { bandwidth, maxBitrate, detectedBandwidth, streamBitrate } = player

const total = computed(() => session.value?.duration || version.value?.durationSeconds || 0)

// --- progress -------------------------------------------------------------------------------------

const REPORT_EVERY_MS = 10_000
let lastReported = -1
let lastReportedSelection = ''
const progressError = ref('')

/** Saves the position on the server holding the file. */
function sendProgress(position: number, duration: number, keepalive = false) {
  return serverApi<void>(server, `/items/${props.id}/progress`, {
    method: 'PUT',
    body: {
      positionSeconds: position, durationSeconds: duration,
      ...('resumeSelection' in (item.value ?? {}) ? {
        selection: { versionId: version.value?.id, audioIndex: audioIndex.value, subtitleIndex: subtitleIndex.value, externalSubtitleId: externalSubtitleId.value },
      } : {}),
    },
    keepalive,
  }).then(() => {
    progressError.value = ''
  }, (err: unknown) => {
    lastReported = -1
    lastReportedSelection = ''
    progressError.value = errorMessage(err)
    throw err
  })
}

function report(keepalive = false) {
  if (status.value !== 'ready' || !total.value || position.value < 1) return
  const selection = JSON.stringify([version.value?.id, audioIndex.value, subtitleIndex.value, externalSubtitleId.value])
  if (Math.abs(position.value - lastReported) < 1 && selection === lastReportedSelection) return
  lastReported = position.value
  lastReportedSelection = selection
  void sendProgress(position.value, total.value, keepalive).catch(() => undefined)
}

const reportTimer = setInterval(() => {
  if (!paused.value && !waiting.value) report()
}, REPORT_EVERY_MS)
const onPageHide = () => report(true)
watch(paused, (isPaused) => {
  if (isPaused) report()
  else ended.value = false
})
watch([status, audioIndex, subtitleIndex, externalSubtitleId], () => report(), { flush: 'post' })
onMounted(() => window.addEventListener('pagehide', onPageHide))
onBeforeUnmount(() => {
  clearInterval(reportTimer)
  window.removeEventListener('pagehide', onPageHide)
  report()
})

const ended = ref(false)
const autoplayNext = computed(() => auth.user?.autoplayNext ?? false)

/** The end of the video marks the item watched; the next one starts only if the user enabled it. */
function finish() {
  lastReported = total.value
  void sendProgress(total.value, total.value).catch(() => undefined)
  if (!item.value?.next) return
  if (autoplayNext.value) playNext()
  else ended.value = true
}

function playNext() {
  const next = item.value?.next
  if (next) void router.replace({ name: 'watch', params: { id: next.id }, query: serverQuery(server) })
}

function toggleAutoplay() {
  void auth.updatePreferences({ autoplayNext: !autoplayNext.value }).catch(() => undefined)
}

const nextLabel = computed(() => {
  const n = item.value?.next
  if (!n) return ''
  const code = `S${String(n.seasonNumber ?? 0).padStart(2, '0')}E${String(n.episodeNumber ?? 0).padStart(2, '0')}`
  return [code, n.title].filter(Boolean).join(' · ')
})

// --- expected end ---------------------------------------------------------------------------------

const now = ref(Date.now())
const clockTimer = setInterval(() => (now.value = Date.now()), 15_000)
onBeforeUnmount(() => clearInterval(clockTimer))

// --- seek bar -------------------------------------------------------------------------------------

const dragging = ref<number | null>(null)
const shown = computed(() => dragging.value ?? position.value)
const pct = (v: number) => (total.value ? Math.min(100, Math.max(0, (v / total.value) * 100)) : 0)

function onSeekInput(e: Event) {
  dragging.value = Number((e.target as HTMLInputElement).value)
}
function onSeekChange(e: Event) {
  dragging.value = null
  player.seek(Number((e.target as HTMLInputElement).value))
}

// --- controls visibility --------------------------------------------------------------------------

const menu = ref<'audio' | 'subtitles' | 'quality' | null>(null)
const awake = ref(true)
let hideTimer: ReturnType<typeof setTimeout> | undefined

const controlsVisible = computed(() => awake.value || paused.value || menu.value !== null || status.value !== 'ready')

let subtitleOffsetObserver: ResizeObserver | undefined

function updateSubtitleOffset() {
  const videoHeight = videoEl.value?.clientHeight ?? 0
  const footerHeight = controlsVisible.value ? (controlsFooter.value?.getBoundingClientRect().height ?? 0) : 0
  player.setSubtitleOffset(videoHeight > 0 ? footerHeight / videoHeight : 0)
}

watch(controlsVisible, updateSubtitleOffset, { flush: 'post' })

function wake() {
  awake.value = true
  clearTimeout(hideTimer)
  hideTimer = setTimeout(() => (awake.value = false), 3000)
}
onMounted(() => {
  wake()
  subtitleOffsetObserver = new ResizeObserver(updateSubtitleOffset)
  if (videoEl.value) subtitleOffsetObserver.observe(videoEl.value)
  if (controlsFooter.value) subtitleOffsetObserver.observe(controlsFooter.value)
  updateSubtitleOffset()
})
onBeforeUnmount(() => {
  clearTimeout(hideTimer)
  subtitleOffsetObserver?.disconnect()
})

function toggleMenu(name: 'audio' | 'subtitles' | 'quality') {
  menu.value = menu.value === name ? null : name
}

// --- fullscreen -----------------------------------------------------------------------------------

const fullscreen = ref(false)
const onFullscreenChange = () => (fullscreen.value = document.fullscreenElement !== null)
onMounted(() => document.addEventListener('fullscreenchange', onFullscreenChange))
onBeforeUnmount(() => document.removeEventListener('fullscreenchange', onFullscreenChange))

function toggleFullscreen() {
  if (document.fullscreenElement) void document.exitFullscreen()
  else void stage.value?.requestFullscreen?.().catch(() => undefined)
}

// --- keyboard -------------------------------------------------------------------------------------

function onKeydown(e: KeyboardEvent) {
  // The search dialog handles its own keys, Escape included.
  if (e.ctrlKey || e.metaKey || e.altKey || subtitleSearchOpen.value) return
  const onButton = (e.target as HTMLElement | null)?.tagName === 'BUTTON'
  wake()
  switch (e.key) {
    case ' ':
      if (onButton) return
      player.togglePlay()
      break
    case 'k':
      player.togglePlay()
      break
    case 'ArrowLeft':
    case 'j':
      player.skip(e.shiftKey ? -30 : -10)
      break
    case 'ArrowRight':
    case 'l':
      player.skip(e.shiftKey ? 30 : 10)
      break
    case 'ArrowUp':
      player.setVolume(volume.value + 0.05)
      break
    case 'ArrowDown':
      player.setVolume(volume.value - 0.05)
      break
    case 'm':
      player.toggleMute()
      break
    case 'f':
      toggleFullscreen()
      break
    case 'Escape':
      if (menu.value) menu.value = null
      else if (!document.fullscreenElement) leave()
      break
    default:
      return
  }
  e.preventDefault()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

function leave() {
  if (window.history.state?.back) router.back()
  else void router.replace({ name: 'item', params: { id: props.id }, query: serverQuery(server) })
}

// --- labels ---------------------------------------------------------------------------------------

function trackLabel(tr: Track, audio = false): string {
  const original = audio && !!originalLanguage.value && languageKey(tr.language) === originalLanguage.value
  return [
    languageName(tr.language, locale.value) ?? tr.title ?? '?',
    original ? t('catalog.originalVersion') : null,
    tr.codec.toUpperCase(),
    channelLayout(tr.channels),
    tr.forced ? t('catalog.forced') : null,
  ]
    .filter(Boolean)
    .join(' · ')
}

/** The language of the audio being played: the server picks the default track when none was asked for. */
const playedAudioLanguage = computed(() => {
  const audio = version.value?.audio ?? []
  return languageKey((audio.find((a) => a.index === audioIndex.value) ?? defaultAudio(audio))?.language)
})

// Assumes playback goes on from now at normal speed, including while paused.
const endsAt = computed(() => {
  if (!total.value) return ''
  const end = new Date(now.value + Math.max(total.value - shown.value, 0) * 1000)
  return new Intl.DateTimeFormat(locale.value, { hour: '2-digit', minute: '2-digit' }).format(end)
})

const mode = computed(() => {
  const s = session.value
  if (!s) return ''
  if (s.copyVideo && s.copyAudio) return t('player.direct')
  if (s.copyVideo) return t('player.audioConverted')
  const accel = s.accel === 'none' ? t('player.cpu') : s.accel.toUpperCase()
  return t('player.transcoding', { accel }) + (s.burnedSubtitle ? ` · ${t('player.burned')}` : '')
})

// --- bandwidth ------------------------------------------------------------------------------------

const rate = (bps: number) => formatBitrate(bps, locale.value)

/** Height and bitrate of the stream being played, as measured from its segments when possible. */
const streamInfo = computed(() => {
  const s = session.value
  if (!s) return ''
  return [s.height ? `${s.height}p` : null, streamBitrate.value ? rate(streamBitrate.value) : null].filter(Boolean).join(' · ')
})

const bandwidthChoices = computed<{ value: BandwidthChoice; label: string }[]>(() => [
  { value: 'auto', label: t('player.bandwidthAuto') },
  ...BANDWIDTH_LIMITS.map((limit) => ({ value: limit, label: limit ? t('player.bandwidthLimit', { rate: rate(limit) }) : t('player.bandwidthOriginal') })),
])

function pickBandwidth(choice: BandwidthChoice) {
  menu.value = null
  player.setBandwidth(choice)
}

const subtitleNote = computed(() => {
  if (subtitleLoad.value === 'loading') return t('player.subtitlesLoading')
  if (subtitleLoad.value === 'failed') return t('player.subtitlesFailed')
  return ''
})

// --- online subtitles ----------------------------------------------------------------------------

const subtitleSearchOpen = ref(false)
const externalSubtitles = computed(() => version.value?.externalSubtitles ?? [])
const hasSubtitleMenu = computed(() => !!version.value && (version.value.subtitles.length > 0 || externalSubtitles.value.length > 0 || !!item.value?.subtitleSearch))
// Deleting a shared subtitle is reserved to the admins of the server holding the file.
const canDeleteSubtitles = computed(() => auth.user?.role === 'admin' && !auth.user.remote && !server?.baseUrl)

function externalLabel(sub: ExternalSubtitle): string {
  return [languageName(sub.language, locale.value) ?? sub.language, sub.hearingImpaired ? t('subtitleSearch.hearingImpairedShort') : null, sub.release]
    .filter(Boolean)
    .join(' · ')
}

function openSubtitleSearch() {
  menu.value = null
  subtitleSearchOpen.value = true
}

function onSubtitleDownloaded(sub: ExternalSubtitle) {
  const v = version.value
  // A peer running an older version sends no externalSubtitles.
  if (v && !v.externalSubtitles?.some((s) => s.id === sub.id)) v.externalSubtitles = [...(v.externalSubtitles ?? []), sub]
  auth.learnTrackRules(subtitleRule(playedAudioLanguage.value, sub.language))
  player.setExternalSubtitle(sub.id)
}

async function deleteExternal(sub: ExternalSubtitle) {
  const v = version.value
  if (!v) return
  try {
    await subtitlesApi.remove(props.id, v.id, sub.id)
  } catch {
    return
  }
  v.externalSubtitles = v.externalSubtitles.filter((s) => s.id !== sub.id)
  if (externalSubtitleId.value === sub.id) player.setSubtitle(null)
}

const failure = computed(() => (loadError.value || (status.value === 'error' ? errorMessage(player.error.value) : '')))

const showLogo = computed(() => !!logoUrl.value && paused.value && status.value === 'ready' && !ended.value && !failure.value)

// --- subtitle rendering ---------------------------------------------------------------------------

const subtitleStyle = ref<SubtitleStyle>(loadSubtitleStyle())
// The menu stays open so that the change shows on the current subtitle.
function setSubtitleStyle(patch: Partial<SubtitleStyle>) {
  subtitleStyle.value = { ...subtitleStyle.value, ...patch }
  saveSubtitleStyle(subtitleStyle.value)
}

/** A track picked here teaches a rule for the next titles; the subtitles follow the rule of the new audio language. */
function pick(kind: 'audio' | 'subtitles', index: number | null) {
  menu.value = null
  const v = version.value
  if (kind === 'audio') {
    const language = v?.audio.find((a) => a.index === index)?.language
    auth.learnTrackRules(audioRule(language, originalLanguage.value))
    if (v && index !== audioIndex.value) {
      const subtitles = preferredSubtitles(v.subtitles, v.externalSubtitles ?? [], languageKey(language), auth.trackPreferences, languageKey(locale.value))
      // Set before the audio, so that a single new stream serves both.
      subtitleIndex.value = subtitles.subtitleIndex
      externalSubtitleId.value = subtitles.externalSubtitleId
    }
    player.setAudio(index as number)
  } else {
    auth.learnTrackRules(subtitleRule(playedAudioLanguage.value, index === null ? null : v?.subtitles.find((s) => s.index === index)?.language))
    player.setSubtitle(index)
  }
}

function pickExternal(sub: ExternalSubtitle) {
  menu.value = null
  auth.learnTrackRules(subtitleRule(playedAudioLanguage.value, sub.language))
  player.setExternalSubtitle(sub.id)
}
</script>

<template>
  <div
    ref="stage"
    class="fixed inset-0 overflow-hidden bg-black text-white select-none"
    :class="{ 'cursor-none': !controlsVisible }"
    @mousemove="wake"
    @touchstart.passive="wake"
  >
    <video ref="video" class="size-full object-contain" :class="subtitleClasses(subtitleStyle)" playsinline @click="player.togglePlay" @dblclick="toggleFullscreen" />

    <ErrorAlert v-if="progressError" class="pointer-events-none absolute inset-x-4 top-20 bg-black/90" :message="t('player.progressSaveFailed', { error: progressError })" />

    <div v-if="!failure && (status === 'loading' || waiting)" class="pointer-events-none absolute inset-0 grid place-items-center">
      <span class="size-14 animate-spin rounded-full border-4 border-white/20 border-t-accent-400" role="status" />
    </div>

    <div v-if="ended && !failure" class="absolute inset-0 grid place-items-center bg-black/70 p-6">
      <div class="max-w-md text-center">
        <p class="text-sm tracking-wide text-slate-400 uppercase">{{ t('player.next') }}</p>
        <p class="mt-1 text-xl font-semibold">{{ nextLabel }}</p>
        <div class="mt-6 flex justify-center gap-3">
          <BaseButton @click="leave">{{ t('common.back') }}</BaseButton>
          <BaseButton variant="primary" @click="playNext">▶ {{ t('player.playNext') }}</BaseButton>
        </div>
      </div>
    </div>

    <div v-if="failure" class="absolute inset-0 grid place-items-center bg-black/80 p-6">
      <div class="max-w-md text-center">
        <p class="text-lg">{{ failure }}</p>
        <div class="mt-5 flex justify-center gap-3">
          <BaseButton @click="leave">{{ t('common.back') }}</BaseButton>
          <BaseButton v-if="!loadError" variant="primary" @click="player.retry">{{ t('player.retry') }}</BaseButton>
        </div>
      </div>
    </div>

    <div
      class="pointer-events-none absolute inset-0 flex flex-col justify-between transition-opacity duration-300"
      :class="controlsVisible ? 'opacity-100' : 'opacity-0'"
    >
      <header class="pointer-events-auto flex items-center gap-3 bg-gradient-to-b from-black/80 to-transparent p-4 pb-10">
        <button type="button" class="rounded-full p-2 hover:bg-white/15" :aria-label="t('common.back')" @click="leave">
          <svg viewBox="0 0 24 24" class="size-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 18l-6-6 6-6" /></svg>
        </button>
        <h1 class="min-w-0 flex-1 truncate text-lg font-semibold">
          {{ title }}<span v-if="titleYear" class="ml-2 font-normal text-slate-300">{{ titleYear }}</span>
        </h1>
        <span v-if="mode" class="hidden shrink-0 rounded-full bg-white/10 px-3 py-1 text-xs text-slate-200 md:inline" data-testid="player-mode">{{ [mode, streamInfo].filter(Boolean).join(' · ') }}</span>
      </header>

      <footer ref="controlsFooter" class="pointer-events-auto bg-gradient-to-t from-black/85 to-transparent px-4 pt-12 pb-4 sm:px-6">
        <p v-if="subtitleNote" class="mb-2 text-sm text-slate-300">{{ subtitleNote }}</p>

        <p v-if="endsAt" class="mb-1 text-right text-sm text-slate-200" data-testid="player-ends-at">{{ t('player.endsAt', { time: endsAt }) }}</p>

        <div class="relative h-5">
          <div class="absolute inset-x-0 top-1/2 h-1.5 -translate-y-1/2 overflow-hidden rounded-full bg-white/20">
            <div class="absolute inset-y-0 left-0 bg-white/25" :style="{ width: pct(buffered) + '%' }" />
            <div class="absolute inset-y-0 left-0 bg-accent-400" :style="{ width: pct(shown) + '%' }" />
          </div>
          <input
            type="range"
            class="seek absolute inset-0 w-full"
            min="0"
            :max="total"
            step="1"
            :value="shown"
            :disabled="!total"
            :aria-label="t('player.position')"
            @input="onSeekInput"
            @change="onSeekChange"
          />
        </div>

        <div class="relative mt-1 flex items-center gap-1 sm:gap-2">
          <button type="button" class="rounded-full p-2 hover:bg-white/15" :aria-label="paused ? t('player.play') : t('player.pause')" @click="player.togglePlay">
            <svg v-if="paused" viewBox="0 0 24 24" class="size-7" fill="currentColor"><path d="M8 5v14l11-7z" /></svg>
            <svg v-else viewBox="0 0 24 24" class="size-7" fill="currentColor"><path d="M6 5h4v14H6zM14 5h4v14h-4z" /></svg>
          </button>
          <button type="button" class="hidden rounded-full p-2 text-sm font-semibold hover:bg-white/15 sm:block" :aria-label="t('player.back10')" @click="player.skip(-10)">
            <svg viewBox="0 0 24 24" class="size-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12a9 9 0 1 0 3-6.7L3 8" /><path d="M3 3v5h5" /><text x="8.2" y="15.5" font-size="7" fill="currentColor" stroke="none" font-weight="700">10</text></svg>
          </button>
          <button type="button" class="hidden rounded-full p-2 hover:bg-white/15 sm:block" :aria-label="t('player.forward10')" @click="player.skip(10)">
            <svg viewBox="0 0 24 24" class="size-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a9 9 0 1 1-3-6.7L21 8" /><path d="M21 3v5h-5" /><text x="8.2" y="15.5" font-size="7" fill="currentColor" stroke="none" font-weight="700">10</text></svg>
          </button>

          <div class="group/vol flex items-center">
            <button type="button" class="rounded-full p-2 hover:bg-white/15" :aria-label="muted ? t('player.unmute') : t('player.mute')" @click="player.toggleMute">
              <svg viewBox="0 0 24 24" class="size-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M11 5 6 9H3v6h3l5 4z" fill="currentColor" />
                <template v-if="muted || volume === 0"><path d="M16 9l5 6M21 9l-5 6" /></template>
                <template v-else><path d="M15.5 8.5a5 5 0 0 1 0 7" /><path v-if="volume > 0.5" d="M18.5 5.5a9 9 0 0 1 0 13" /></template>
              </svg>
            </button>
            <input
              type="range"
              class="seek volume hidden w-20 sm:block"
              min="0"
              max="1"
              step="0.05"
              :value="muted ? 0 : volume"
              :aria-label="t('player.volume')"
              @input="player.setVolume(Number(($event.target as HTMLInputElement).value))"
            />
          </div>

          <span class="ml-1 text-sm whitespace-nowrap tabular-nums text-slate-200">{{ formatClock(shown) }} / {{ formatClock(total) }}</span>
          <button v-if="item?.next" type="button" class="rounded-full p-2 hover:bg-white/15" :aria-label="t('player.next')" :title="t('player.next')" @click="playNext">
            <svg viewBox="0 0 24 24" class="size-6" fill="currentColor"><path d="M6 5v14l9-7zM17 5h2v14h-2z" /></svg>
          </button>
          <button
            v-if="item?.next"
            type="button"
            role="switch"
            :aria-checked="autoplayNext"
            :aria-label="t('player.autoplay')"
            :title="t('player.autoplayHelp')"
            class="flex items-center gap-1 rounded-full p-1.5 text-xs font-semibold transition md:px-2.5 md:py-1"
            :class="autoplayNext ? 'bg-accent-500 text-surface-950' : 'bg-white/10 text-slate-300 hover:bg-white/20'"
            @click="toggleAutoplay"
          >
            <svg viewBox="0 0 24 24" class="size-4 md:hidden" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17 2l4 4-4 4" /><path d="M3 11v-1a4 4 0 0 1 4-4h14" /><path d="M7 22l-4-4 4-4" /><path d="M21 13v1a4 4 0 0 1-4 4H3" /></svg>
            <span class="hidden md:inline">{{ t('player.autoplay') }}</span>
          </button>
          <span class="flex-1" />

          <div v-if="version && version.audio.length > 1" class="sm:relative">
            <button type="button" class="rounded-full p-2 text-sm hover:bg-white/15 md:px-3" :aria-label="t('player.audio')" :title="t('player.audio')" :aria-expanded="menu === 'audio'" @click="toggleMenu('audio')">
              <svg viewBox="0 0 24 24" class="size-6 md:hidden" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 18v-6a9 9 0 0 1 18 0v6" /><path d="M21 19a2 2 0 0 1-2 2h-1v-6h3zM3 19a2 2 0 0 0 2 2h1v-6H3z" /></svg>
              <span class="hidden md:inline">{{ t('player.audio') }}</span>
            </button>
            <ul v-if="menu === 'audio'" class="absolute right-0 bottom-full mb-2 max-h-80 w-72 max-w-[calc(100vw-2rem)] overflow-y-auto rounded-xl bg-surface-900/95 p-1 shadow-2xl ring-1 ring-white/10 backdrop-blur" role="menu">
              <li v-for="a in version.audio" :key="a.index" role="none">
                <button type="button" role="menuitemradio" :aria-checked="a.index === audioIndex" class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm hover:bg-white/10" @click="pick('audio', a.index)">
                  <span class="w-4 text-accent-400">{{ a.index === audioIndex ? '✓' : '' }}</span>{{ trackLabel(a, true) }}
                </button>
              </li>
            </ul>
          </div>

          <div v-if="hasSubtitleMenu" class="sm:relative">
            <button type="button" class="rounded-full p-2 text-sm hover:bg-white/15 md:px-3" :aria-label="t('player.subtitles')" :title="t('player.subtitles')" :aria-expanded="menu === 'subtitles'" @click="toggleMenu('subtitles')">
              <svg viewBox="0 0 24 24" class="size-6 md:hidden" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="5" width="20" height="14" rx="2" /><path d="M6 15h4M14 15h4M6 11h8M16 11h2" /></svg>
              <span class="hidden md:inline">{{ t('player.subtitles') }}</span>
            </button>
            <ul v-if="menu === 'subtitles'" class="absolute right-0 bottom-full mb-2 max-h-80 w-72 max-w-[calc(100vw-2rem)] overflow-y-auto rounded-xl bg-surface-900/95 p-1 shadow-2xl ring-1 ring-white/10 backdrop-blur" role="menu">
              <li role="none">
                <button type="button" role="menuitemradio" :aria-checked="subtitleIndex === null && externalSubtitleId === null" class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm hover:bg-white/10" @click="pick('subtitles', null)">
                  <span class="w-4 text-accent-400">{{ subtitleIndex === null && externalSubtitleId === null ? '✓' : '' }}</span>{{ t('player.subtitlesOff') }}
                </button>
              </li>
              <li v-for="s in version?.subtitles ?? []" :key="s.index" role="none">
                <button type="button" role="menuitemradio" :aria-checked="s.index === subtitleIndex" class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm hover:bg-white/10" @click="pick('subtitles', s.index)">
                  <span class="w-4 shrink-0 text-accent-400">{{ s.index === subtitleIndex ? '✓' : '' }}</span>
                  <span class="min-w-0 flex-1">{{ trackLabel(s) }}</span>
                  <span v-if="s.imageBased" class="shrink-0 text-amber-400" :title="t('catalog.subtitleTranscode')" data-testid="subtitle-transcode">
                    <svg viewBox="0 0 20 20" fill="currentColor" class="size-4" aria-hidden="true"><path fill-rule="evenodd" d="M8.485 2.495c.673-1.167 2.357-1.167 3.03 0l6.28 10.875c.673 1.167-.17 2.625-1.516 2.625H3.72c-1.347 0-2.189-1.458-1.515-2.625L8.485 2.495ZM10 5a.75.75 0 0 1 .75.75v3.5a.75.75 0 0 1-1.5 0v-3.5A.75.75 0 0 1 10 5Zm0 9a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z" clip-rule="evenodd" /></svg>
                    <span class="sr-only">{{ t('catalog.subtitleTranscode') }}</span>
                  </span>
                </button>
              </li>
              <li v-for="s in externalSubtitles" :key="s.id" role="none" class="flex items-center">
                <button
                  type="button"
                  role="menuitemradio"
                  :aria-checked="s.id === externalSubtitleId"
                  :title="s.release"
                  class="flex min-w-0 flex-1 items-center gap-2 rounded-lg px-3 py-2 text-left text-sm hover:bg-white/10"
                  @click="pickExternal(s)"
                >
                  <span class="w-4 shrink-0 text-accent-400">{{ s.id === externalSubtitleId ? '✓' : '' }}</span>
                  <span class="truncate">{{ externalLabel(s) }}</span>
                </button>
                <button
                  v-if="canDeleteSubtitles"
                  type="button"
                  class="grid size-8 shrink-0 place-items-center rounded-lg text-slate-400 hover:bg-red-500/15 hover:text-red-300"
                  :aria-label="t('subtitleSearch.delete')"
                  :title="t('subtitleSearch.delete')"
                  @click="deleteExternal(s)"
                >
                  <svg viewBox="0 0 20 20" fill="currentColor" class="size-4" aria-hidden="true"><path d="M6.28 5.22a.75.75 0 0 0-1.06 1.06L8.94 10l-3.72 3.72a.75.75 0 1 0 1.06 1.06L10 11.06l3.72 3.72a.75.75 0 1 0 1.06-1.06L11.06 10l3.72-3.72a.75.75 0 0 0-1.06-1.06L10 8.94 6.28 5.22Z" /></svg>
                </button>
              </li>
              <li v-if="item?.subtitleSearch" role="none" class="mt-1 border-t border-white/10 pt-1">
                <button type="button" role="menuitem" class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm text-accent-300 hover:bg-white/10" @click="openSubtitleSearch">
                  <svg viewBox="0 0 20 20" fill="currentColor" class="size-4" aria-hidden="true"><path fill-rule="evenodd" d="M9 3.5a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11ZM2 9a7 7 0 1 1 12.45 4.39l3.08 3.08a.75.75 0 1 1-1.06 1.06l-3.08-3.08A7 7 0 0 1 2 9Z" clip-rule="evenodd" /></svg>
                  {{ t('subtitleSearch.open') }}
                </button>
              </li>
              <li role="none" class="mt-1 border-t border-white/10 px-3 pt-2 pb-1">
                <p class="mb-1.5 text-xs text-slate-400">{{ t('player.subtitleSize') }}</p>
                <div class="grid grid-cols-2 gap-1" role="group" :aria-label="t('player.subtitleSize')">
                  <button
                    v-for="size in SUBTITLE_SIZES"
                    :key="size"
                    type="button"
                    role="menuitemradio"
                    :aria-checked="subtitleStyle.size === size"
                    class="flex-1 rounded-lg px-1 py-1.5 text-xs"
                    :class="subtitleStyle.size === size ? 'bg-accent-500 font-semibold text-surface-950' : 'bg-white/5 hover:bg-white/15'"
                    @click="setSubtitleStyle({ size })"
                  >
                    {{ t(`player.subtitleSizes.${size}`) }}
                  </button>
                </div>
              </li>
              <li role="none" class="px-3 pt-1 pb-1">
                <p class="mb-1.5 text-xs text-slate-400">{{ t('player.subtitleWeight') }}</p>
                <div class="grid grid-cols-2 gap-1" role="group" :aria-label="t('player.subtitleWeight')">
                  <button
                    v-for="weight in SUBTITLE_WEIGHTS"
                    :key="weight"
                    type="button"
                    role="menuitemradio"
                    :aria-checked="subtitleStyle.weight === weight"
                    class="flex-1 rounded-lg px-1 py-1.5 text-xs"
                    :class="subtitleStyle.weight === weight ? 'bg-accent-500 font-semibold text-surface-950' : 'bg-white/5 hover:bg-white/15'"
                    @click="setSubtitleStyle({ weight })"
                  >
                    {{ t(`player.subtitleWeights.${weight}`) }}
                  </button>
                </div>
              </li>
              <li role="none" class="px-3 pt-1 pb-2">
                <p class="mb-1.5 text-xs text-slate-400">{{ t('player.subtitleBackground') }}</p>
                <div class="grid grid-cols-2 gap-1" role="group" :aria-label="t('player.subtitleBackground')">
                  <button
                    v-for="background in SUBTITLE_BACKGROUNDS"
                    :key="background"
                    type="button"
                    role="menuitemradio"
                    :aria-checked="subtitleStyle.background === background"
                    class="flex-1 rounded-lg px-1 py-1.5 text-xs"
                    :class="subtitleStyle.background === background ? 'bg-accent-500 font-semibold text-surface-950' : 'bg-white/5 hover:bg-white/15'"
                    @click="setSubtitleStyle({ background })"
                  >
                    {{ t(`player.subtitleBackgrounds.${background}`) }}
                  </button>
                </div>
              </li>
            </ul>
          </div>

          <div class="sm:relative">
            <button type="button" class="rounded-full p-2 text-sm hover:bg-white/15 md:px-3" :aria-label="t('player.quality')" :title="t('player.quality')" :aria-expanded="menu === 'quality'" @click="toggleMenu('quality')">
              <svg viewBox="0 0 24 24" class="size-6 md:hidden" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6" /></svg>
              <span class="hidden md:inline">{{ t('player.quality') }}</span>
            </button>
            <div v-if="menu === 'quality'" class="absolute right-0 bottom-full mb-2 w-72 max-w-[calc(100vw-2rem)] rounded-xl bg-surface-900/95 p-1 shadow-2xl ring-1 ring-white/10 backdrop-blur">
              <dl class="space-y-1 border-b border-white/10 px-3 pt-2 pb-2.5 text-xs">
                <div class="flex justify-between gap-3">
                  <dt class="text-slate-400">{{ t('player.detectedBandwidth') }}</dt>
                  <dd class="tabular-nums">{{ detectedBandwidth ? rate(detectedBandwidth) : t('player.measuring') }}</dd>
                </div>
                <div class="flex justify-between gap-3">
                  <dt class="text-slate-400">{{ t('player.streamBitrate') }}</dt>
                  <dd class="text-right tabular-nums">
                    {{ streamInfo || t('player.unknown') }}
                    <span v-if="maxBitrate" class="block text-slate-400">{{ t('player.limitedTo', { rate: rate(maxBitrate) }) }}</span>
                  </dd>
                </div>
              </dl>
              <p class="px-3 pt-2 pb-1 text-xs text-slate-400">{{ t('player.bandwidth') }}</p>
              <ul class="max-h-72 overflow-y-auto" role="menu" :aria-label="t('player.bandwidth')">
                <li v-for="choice in bandwidthChoices" :key="choice.value" role="none">
                  <button
                    type="button"
                    role="menuitemradio"
                    :aria-checked="bandwidth === choice.value"
                    :title="choice.value === 'auto' ? t('player.bandwidthAutoHelp') : undefined"
                    class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm hover:bg-white/10"
                    @click="pickBandwidth(choice.value)"
                  >
                    <span class="w-4 text-accent-400">{{ bandwidth === choice.value ? '✓' : '' }}</span>{{ choice.label }}
                  </button>
                </li>
              </ul>
            </div>
          </div>

          <button type="button" class="rounded-full p-2 hover:bg-white/15" :aria-label="fullscreen ? t('player.exitFullscreen') : t('player.fullscreen')" @click="toggleFullscreen">
            <svg viewBox="0 0 24 24" class="size-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
              <path v-if="!fullscreen" d="M8 3H5a2 2 0 0 0-2 2v3M21 8V5a2 2 0 0 0-2-2h-3M3 16v3a2 2 0 0 0 2 2h3M16 21h3a2 2 0 0 0 2-2v-3" />
              <path v-else d="M8 3v3a2 2 0 0 1-2 2H3M21 8h-3a2 2 0 0 1-2-2V3M3 16h3a2 2 0 0 1 2 2v3M16 21v-3a2 2 0 0 1 2-2h3" />
            </svg>
          </button>
        </div>
      </footer>
    </div>

    <!-- Top-left, under the header, so that the paused picture stays visible. -->
    <Transition enter-from-class="opacity-0" leave-to-class="opacity-0" enter-active-class="transition-opacity duration-500" leave-active-class="transition-opacity duration-200">
      <img
        v-if="showLogo"
        :src="logoUrl!"
        :alt="title"
        class="pointer-events-none absolute top-20 left-4 max-h-[18vh] max-w-[min(40vw,28rem)] object-contain object-left drop-shadow-[0_2px_12px_rgba(0,0,0,0.7)] sm:left-6"
        @error="logoFailed = true"
      />
    </Transition>

    <SubtitleSearchDialog
      v-if="subtitleSearchOpen && version"
      v-model:open="subtitleSearchOpen"
      :server="server"
      :item-id="props.id"
      :version-id="version.id"
      @downloaded="onSubtitleDownloaded"
    />
  </div>
</template>

<style scoped>
.seek {
  appearance: none;
  background: transparent;
  height: 1.25rem;
  cursor: pointer;
}
.seek::-webkit-slider-runnable-track {
  height: 0.375rem;
  background: transparent;
}
.seek.volume::-webkit-slider-runnable-track {
  border-radius: 9999px;
  background: rgb(255 255 255 / 0.2);
}
.seek::-webkit-slider-thumb {
  appearance: none;
  width: 0.9rem;
  height: 0.9rem;
  border-radius: 9999px;
  background: var(--color-accent-300);
  margin-top: -0.2625rem;
}
.seek::-moz-range-track {
  height: 0.375rem;
  background: transparent;
}
.seek.volume::-moz-range-track {
  border-radius: 9999px;
  background: rgb(255 255 255 / 0.2);
}
.seek::-moz-range-thumb {
  width: 0.9rem;
  height: 0.9rem;
  border: 0;
  border-radius: 9999px;
  background: var(--color-accent-300);
}
.seek:disabled {
  cursor: default;
}
</style>
