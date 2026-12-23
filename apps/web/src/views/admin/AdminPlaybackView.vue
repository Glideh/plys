<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { AudioLines, ChevronDown, Film, Globe, MonitorPlay, Smartphone, Tv } from '@lucide/vue'
import { adminPlaybackApi, type AdminPlaybackSession, type PlaybackDetails, type PlaybackHistoryEntry } from '@/api/adminPlayback'
import BaseButton from '@/components/BaseButton.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import PlaybackDetailsTable from '@/components/PlaybackDetailsTable.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { formatDuration } from '@/utils/format'

const POLL_MS = 5000
const HISTORY_PAGE = 50
const { t, locale } = useI18n()
const errorMessage = useErrorMessage()
const sessions = ref<AdminPlaybackSession[]>([])
const loading = ref(true)
const error = ref('')
const controller = new AbortController()
let timer: ReturnType<typeof setTimeout> | undefined

const history = ref<PlaybackHistoryEntry[]>([])
const historyTotal = ref(0)
const historyLoading = ref(true)
const historyError = ref('')
const expanded = ref(new Set<string>())

async function refresh() {
  try {
    sessions.value = await adminPlaybackApi.list(controller.signal)
    error.value = ''
  } catch (err) {
    if (!controller.signal.aborted) error.value = errorMessage(err)
  } finally {
    loading.value = false
    if (!controller.signal.aborted) timer = setTimeout(refresh, POLL_MS)
  }
}

async function loadHistory(more = false) {
  historyLoading.value = true
  try {
    const page = await adminPlaybackApi.history(more ? history.value.length : 0, HISTORY_PAGE, controller.signal)
    history.value = more ? [...history.value, ...page.items.filter((item) => !history.value.some((known) => known.id === item.id))] : page.items
    historyTotal.value = page.total
    historyError.value = ''
  } catch (err) {
    if (!controller.signal.aborted) historyError.value = errorMessage(err)
  } finally {
    historyLoading.value = false
  }
}

function toggle(id: string) {
  const next = new Set(expanded.value)
  if (!next.delete(id)) next.add(id)
  expanded.value = next
}

function speed(value: number) {
  return t('adminPlayback.speed', {
    speed: new Intl.NumberFormat(locale.value, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(value),
  })
}

function mode({ plan, source }: PlaybackDetails) {
  if (source.video && !plan.copyVideo) return 'video'
  if (source.audio && !plan.copyAudio) return 'audio'
  return 'direct'
}

function dateTime(value: string) {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

function mediaTitle({ media }: PlaybackHistoryEntry) {
  const title = media.title || t('adminPlayback.untitled')
  if (media.kind !== 'episode' || !media.seriesTitle) return title
  const number = media.seasonNumber !== undefined && media.episodeNumber !== undefined
    ? `S${String(media.seasonNumber).padStart(2, '0')}E${String(media.episodeNumber).padStart(2, '0')}`
    : undefined
  return [media.seriesTitle, number, title].filter(Boolean).join(' · ')
}

const PLATFORM_ICONS = { web: Globe, androidtv: Tv, android: Smartphone, ios: Smartphone, other: MonitorPlay }

/** Copied, transcoded or absent, for the video and audio icons of a history entry. */
function trackState(details: PlaybackDetails, track: 'video' | 'audio') {
  if (!details.source[track]) return 'none'
  return (track === 'video' ? details.plan.copyVideo : details.plan.copyAudio) ? 'copy' : 'transcode'
}

onMounted(() => {
  void refresh()
  void loadHistory()
})
onUnmounted(() => {
  controller.abort()
  clearTimeout(timer)
})
</script>

<template>
  <div>
    <section :aria-busy="loading">
      <h2 class="text-lg font-semibold">{{ t('admin.playback') }}</h2>
      <p class="mt-1 mb-6 text-sm text-slate-400">{{ t('adminPlayback.help') }}</p>

      <ErrorAlert v-if="error" :message="error" class="mb-4" />
      <div v-if="loading" class="h-40 animate-pulse rounded-2xl bg-surface-800/60" />
      <p v-else-if="!error && sessions.length === 0" class="rounded-2xl border border-dashed border-white/10 px-6 py-14 text-center text-sm text-slate-400">
        {{ t('adminPlayback.empty') }}
      </p>
      <p v-if="error && sessions.length" class="mb-4 text-sm text-slate-400">{{ t('adminPlayback.stale') }}</p>

      <ul class="space-y-4">
        <li v-for="session in sessions" :key="session.id" class="rounded-2xl border border-white/5 bg-surface-900 p-4 sm:p-5">
          <div class="flex min-w-0 items-center gap-3">
            <UserAvatar :user="session.user" class="size-9 shrink-0" />
            <div class="min-w-0">
              <h3 class="font-semibold wrap-break-word">{{ session.source.title || t('adminPlayback.untitled') }}</h3>
              <p class="text-sm text-slate-400 wrap-break-word">{{ session.user?.displayName || t('adminPlayback.unknownUser') }}</p>
            </div>
          </div>
          <div class="mt-3 flex min-w-0 items-center gap-3 text-sm">
            <span class="shrink-0 rounded-full px-2.5 py-0.5 text-xs font-medium"
              :class="{ direct: 'bg-emerald-500/15 text-emerald-300', audio: 'bg-sky-500/15 text-sky-300', video: 'bg-amber-500/15 text-amber-300' }[mode(session)]">
              {{ t(`adminPlayback.mode.${mode(session)}`) }}
            </span>
            <span v-if="session.process === 'running'" class="min-w-0 truncate tabular-nums"
              :class="session.speed !== undefined && session.speed < 1 ? 'font-semibold text-red-300' : 'text-slate-200'"
              :title="session.speed !== undefined && session.speed < 1 ? t('adminPlayback.slow') : undefined">
              {{ session.speed === undefined ? t('adminPlayback.measuring') : speed(session.speed) }}
            </span>
            <span v-else class="min-w-0 truncate" :class="session.process === 'failed' ? 'text-red-300' : 'text-slate-400'">
              {{ t(`adminPlayback.process.${session.process}`) }}
            </span>
          </div>

          <PlaybackDetailsTable :details="session" class="mt-4" />
        </li>
      </ul>
    </section>

    <section class="mt-10" :aria-busy="historyLoading">
      <h2 class="text-lg font-semibold">{{ t('adminPlayback.history.title') }}</h2>
      <p class="mt-1 mb-6 text-sm text-slate-400">{{ t('adminPlayback.history.help') }}</p>

      <ErrorAlert v-if="historyError" :message="historyError" class="mb-4" />
      <div v-if="historyLoading && history.length === 0" class="h-40 animate-pulse rounded-2xl bg-surface-800/60" />
      <p v-else-if="!historyError && history.length === 0" class="rounded-2xl border border-dashed border-white/10 px-6 py-14 text-center text-sm text-slate-400">
        {{ t('adminPlayback.history.empty') }}
      </p>

      <ul v-if="history.length" class="divide-y divide-white/5 overflow-hidden rounded-2xl border border-white/5 bg-surface-900">
        <li v-for="entry in history" :key="entry.id" class="px-4 py-3 sm:px-5">
          <!-- The track badges and the details toggle move under the title when it would be squeezed. -->
          <div class="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-2">
            <UserAvatar :user="entry.user" class="size-9 shrink-0" />
            <div class="min-w-0 flex-1 basis-52">
              <RouterLink v-if="entry.media.itemId" :to="{ name: 'item', params: { id: entry.media.itemId } }"
                class="font-semibold wrap-break-word hover:text-accent-300 focus-visible:text-accent-300">
                {{ mediaTitle(entry) }}
              </RouterLink>
              <span v-else class="font-semibold wrap-break-word">{{ mediaTitle(entry) }}</span>
              <p class="flex flex-wrap items-center gap-x-2 text-sm text-slate-400">
                <span class="wrap-break-word">{{ entry.user.displayName }}</span>
                <span aria-hidden="true">·</span>
                <span class="inline-flex items-center gap-1">
                  <component :is="PLATFORM_ICONS[entry.platform] ?? MonitorPlay" class="size-3.5" aria-hidden="true" />
                  {{ t(`adminPlayback.history.platforms.${entry.platform}`) }}
                </span>
                <span aria-hidden="true">·</span>
                <time :datetime="entry.startedAt">{{ dateTime(entry.startedAt) }}</time>
                <span aria-hidden="true">·</span>
                <span class="tabular-nums" :title="t('adminPlayback.history.duration')">{{ formatDuration(entry.durationSeconds) }}</span>
              </p>
            </div>
            <div class="ml-auto flex shrink-0 items-center gap-2">
              <template v-for="track in (['video', 'audio'] as const)" :key="track">
                <span v-if="trackState(entry, track) !== 'none'" class="grid size-7 place-items-center rounded-full"
                  :class="trackState(entry, track) === 'copy' ? 'bg-emerald-500/15 text-emerald-300' : track === 'video' ? 'bg-amber-500/15 text-amber-300' : 'bg-sky-500/15 text-sky-300'"
                  :title="t(`adminPlayback.history.${track}.${trackState(entry, track)}`)">
                  <component :is="track === 'video' ? Film : AudioLines" class="size-4" aria-hidden="true" />
                  <span class="sr-only">{{ t(`adminPlayback.history.${track}.${trackState(entry, track)}`) }}</span>
                </span>
              </template>
              <span v-if="mode(entry) !== 'direct' && entry.speed !== undefined"
                class="rounded-full px-2 py-0.5 text-xs font-medium tabular-nums"
                :class="entry.speed < 1 ? 'bg-red-500/15 text-red-300' : 'bg-emerald-500/15 text-emerald-300'"
                :title="entry.speed < 1 ? t('adminPlayback.history.slow') : t('adminPlayback.history.fast')">
                {{ entry.speed < 1 ? '< 1×' : '≥ 1×' }}
                <span class="sr-only">{{ entry.speed < 1 ? t('adminPlayback.history.slow') : t('adminPlayback.history.fast') }}</span>
              </span>
              <button type="button" class="grid size-10 place-items-center rounded-lg text-slate-400 transition hover:bg-white/5 hover:text-slate-100"
                :aria-expanded="expanded.has(entry.id)" :aria-controls="`playback-history-${entry.id}`"
                :aria-label="t('adminPlayback.history.details')" @click="toggle(entry.id)">
                <ChevronDown class="size-4 transition" :class="{ 'rotate-180': expanded.has(entry.id) }" aria-hidden="true" />
              </button>
            </div>
          </div>
          <div v-show="expanded.has(entry.id)" :id="`playback-history-${entry.id}`" class="mt-3 sm:ps-12">
            <p v-if="entry.speed !== undefined && mode(entry) !== 'direct'" class="mb-2 text-sm" :class="entry.speed < 1 ? 'text-red-300' : 'text-slate-300'">
              {{ t('adminPlayback.history.averageSpeed', { speed: speed(entry.speed) }) }}
            </p>
            <PlaybackDetailsTable :details="entry" />
          </div>
        </li>
      </ul>
      <div v-if="history.length < historyTotal" class="mt-4 flex justify-center">
        <BaseButton :loading="historyLoading" @click="loadHistory(true)">{{ t('adminPlayback.history.more') }}</BaseButton>
      </div>
    </section>
  </div>
</template>
