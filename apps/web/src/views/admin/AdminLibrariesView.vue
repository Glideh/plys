<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Film, RefreshCw, Tv, Video } from '@lucide/vue'
import { useI18n } from 'vue-i18n'
import { serializeFilters } from '@/api/catalogFilters'
import { librariesApi, type Library, type LibraryKind, type ScanStatus } from '@/api/libraries'
import { metadataLanguageNames } from '@/api/settings'
import ActionMenu from '@/components/ActionMenu.vue'
import AddButton from '@/components/AddButton.vue'
import AdminSectionHeader from '@/components/AdminSectionHeader.vue'
import BaseButton from '@/components/BaseButton.vue'
import ConfirmDialog from '@/components/ConfirmDialog.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import LibraryFormDialog from '@/components/LibraryFormDialog.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useLibrarySummary } from '@/composables/useLibrarySummary'

const SCAN_POLL_MS = 1500
const KIND_ICONS: Record<LibraryKind, typeof Film> = { movies: Film, series: Tv, other: Video }

const { t, d } = useI18n()
const errorMessage = useErrorMessage()
const summary = useLibrarySummary()

const libraries = ref<Library[]>([])
const loading = ref(true)
const error = ref('')

const formOpen = ref(false)
const editing = ref<Library | null>(null)
const deleteOpen = ref(false)
const deleting = ref<Library | null>(null)

const scans = ref<Record<string, ScanStatus>>({})
let pollTimer: ReturnType<typeof setTimeout> | undefined
let scanning = false

async function load() {
  loading.value = libraries.value.length === 0
  error.value = ''
  try {
    libraries.value = await librariesApi.list()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    loading.value = false
  }
}

const isActive = (s?: ScanStatus) => s?.state === 'queued' || s?.state === 'running'

// Polls only while a scan is queued or running, then reloads counts once everything is idle.
async function refreshScans() {
  clearTimeout(pollTimer)
  try {
    const items = await librariesApi.scans()
    scans.value = Object.fromEntries(items.map((s) => [s.libraryId, s]))
  } catch {
    // Transient polling errors are ignored; the next tick retries.
  }
  const active = Object.values(scans.value).some(isActive)
  if (scanning && !active) await load()
  scanning = active
  if (active) pollTimer = setTimeout(refreshScans, SCAN_POLL_MS)
}

async function startScan(lib: Library) {
  error.value = ''
  try {
    scans.value[lib.id] = await librariesApi.scan(lib.id)
  } catch (err) {
    error.value = errorMessage(err)
  }
  await refreshScans()
}

const idleLibraries = computed(() => libraries.value.filter((lib) => !isActive(scans.value[lib.id])))

/** The server runs the queued scans; a library that cannot be queued does not stop the others. */
async function scanAll() {
  error.value = ''
  const results = await Promise.allSettled(idleLibraries.value.map((lib) => librariesApi.scan(lib.id)))
  const failed = results.find((r) => r.status === 'rejected')
  if (failed) error.value = errorMessage(failed.reason)
  await refreshScans()
}

async function onSaved() {
  await load()
  await refreshScans()
}

function progressPercent(s: ScanStatus): number {
  const [done, total] = s.stage === 'metadata' ? [s.metaDone, s.metaTotal] : [s.processed, s.total]
  return total ? (100 * done) / total : 0
}

function scanResult(s: ScanStatus): string {
  const parts = (['added', 'missing', 'unmatched', 'failed'] as const)
    .filter((k) => s[k] > 0)
    .map((k) => t(`libraries.result.${k}`, s[k]))
  return parts.length ? parts.join(' · ') : t('libraries.upToDate')
}

/** The library's list narrowed to its unidentified titles, where picking one opens the match dialog. */
function unidentifiedRoute(lib: Library) {
  return { name: 'library', params: { id: lib.id }, query: { filters: serializeFilters({ unidentified: true }) } }
}

function openForm(lib: Library | null) {
  editing.value = lib
  formOpen.value = true
}

function askDelete(lib: Library) {
  deleting.value = lib
  deleteOpen.value = true
}

async function remove() {
  await librariesApi.remove(deleting.value!.id)
  await load()
}

onMounted(async () => {
  await load()
  await refreshScans()
})
onUnmounted(() => clearTimeout(pollTimer))
</script>

<template>
  <section>
    <AdminSectionHeader :title="t('admin.libraries')" :help="t('libraries.help')">
      <template #actions>
        <BaseButton v-if="libraries.length > 1" :disabled="idleLibraries.length === 0" @click="scanAll">{{ t('libraries.scanAll') }}</BaseButton>
        <AddButton :label="t('libraries.new')" @click="openForm(null)" />
      </template>
    </AdminSectionHeader>

    <ErrorAlert v-if="error" class="mb-4" :message="error" />

    <div v-if="loading" class="h-40 animate-pulse rounded-2xl bg-surface-800/60" />

    <p v-else-if="!error && libraries.length === 0" class="rounded-2xl border border-dashed border-white/10 px-6 py-14 text-center text-sm text-slate-400">
      {{ t('libraries.empty') }}
    </p>

    <!-- Same rows as the users: on narrow screens the scan state moves under the name, and the scan
         button shrinks to its icon under the menu. -->
    <ul v-else-if="libraries.length" class="divide-y divide-white/5 rounded-2xl border border-white/5 bg-surface-900">
      <li
        v-for="lib in libraries"
        :key="lib.id"
        data-testid="admin-library"
        class="grid grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-3 gap-y-2 px-4 py-3 sm:px-5 lg:grid-cols-[auto_minmax(0,1fr)_minmax(0,18rem)_auto_auto]"
      >
        <span
          class="col-start-1 row-start-1 grid size-9 shrink-0 place-items-center rounded-lg bg-accent-500/10 text-accent-300"
          :title="t(`libraries.kinds.${lib.kind}`)"
        >
          <component :is="KIND_ICONS[lib.kind]" class="size-4.5" aria-hidden="true" />
          <span class="sr-only">{{ t('libraries.kind') }}: {{ t(`libraries.kinds.${lib.kind}`) }}</span>
        </span>

        <div class="col-start-2 row-start-1 min-w-0">
          <h3 class="font-medium wrap-break-word">{{ lib.name }}</h3>
          <p class="mt-0.5 flex flex-wrap gap-x-3 text-xs text-slate-400">
            <span class="text-slate-300">{{ summary(lib) }}</span>
            <span v-if="lib.restricted">{{ t('libraries.restrictedBadge') }} · {{ lib.userIds?.length ?? 0 }}</span>
            <span v-if="lib.metadataLanguage && lib.kind !== 'other'">
              {{ t('libraries.metadataLanguage') }} · {{ metadataLanguageNames[lib.metadataLanguage] ?? lib.metadataLanguage }}
            </span>
          </p>
          <ul class="mt-0.5">
            <li v-for="p in lib.paths" :key="p" class="font-mono text-xs break-all text-slate-500">{{ p }}</li>
          </ul>
        </div>

        <div class="col-start-2 row-start-2 min-w-0 space-y-1 text-xs lg:col-start-3 lg:row-start-1" aria-live="polite">
          <p v-if="scans[lib.id]?.state === 'queued'" class="text-slate-300">{{ t('libraries.scanQueued') }}</p>
          <template v-else-if="scans[lib.id]?.state === 'running'">
            <p class="text-slate-300 tabular-nums">
              {{
                scans[lib.id]!.stage === 'metadata'
                  ? t('libraries.metaRunning', { done: scans[lib.id]!.metaDone, total: scans[lib.id]!.metaTotal })
                  : t('libraries.scanRunning', { processed: scans[lib.id]!.processed, total: scans[lib.id]!.total })
              }}
            </p>
            <div class="h-1.5 overflow-hidden rounded-full bg-white/5">
              <div
                class="h-full rounded-full bg-accent-500 transition-[width] duration-500"
                :style="{ width: `${progressPercent(scans[lib.id]!)}%` }"
              />
            </div>
          </template>
          <template v-else>
            <RouterLink
              v-if="lib.matchCounts?.unmatched"
              :to="unidentifiedRoute(lib)"
              class="inline-block rounded-full bg-amber-500/15 px-2.5 py-1 font-medium text-amber-300 transition hover:bg-amber-500/25"
            >
              {{ t('libraries.unmatchedItems', lib.matchCounts.unmatched) }}
            </RouterLink>
            <p class="text-slate-500">
              {{ lib.lastScannedAt ? t('libraries.lastScan', { date: d(new Date(lib.lastScannedAt), 'medium') }) : t('libraries.neverScanned') }}
            </p>
            <p v-if="scans[lib.id]?.state === 'failed'" class="wrap-break-word text-red-300">
              {{ t('libraries.scanFailed', { error: scans[lib.id]!.error ?? '' }) }}
            </p>
            <template v-else-if="scans[lib.id]?.state === 'done'">
              <p class="text-slate-300">{{ scanResult(scans[lib.id]!) }}</p>
              <p v-if="scans[lib.id]!.incomplete" class="text-amber-300">{{ t('libraries.scanIncomplete') }}</p>
              <p v-if="scans[lib.id]!.metaError" class="wrap-break-word text-amber-300">
                {{ t('libraries.metaFailed', { error: scans[lib.id]!.metaError ?? '' }) }}
              </p>
            </template>
            <p v-if="lib.matchCounts?.pending && lib.kind !== 'other'" class="text-slate-400">
              {{ t('libraries.pendingItems', { n: lib.matchCounts.pending }) }}
            </p>
          </template>
        </div>

        <BaseButton
          class="col-start-3 row-start-2 justify-self-end !px-2.5 sm:!px-4 lg:col-start-4 lg:row-start-1"
          :disabled="isActive(scans[lib.id])"
          :title="t('libraries.scan')"
          @click="startScan(lib)"
        >
          <RefreshCw class="size-5 sm:hidden" aria-hidden="true" />
          <span class="sr-only sm:not-sr-only">{{ t('libraries.scan') }}</span>
        </BaseButton>
        <ActionMenu
          class="col-start-3 row-start-1 justify-self-end lg:col-start-5"
          :items="[
            { label: t('common.edit'), action: () => openForm(lib) },
            { label: t('common.delete'), action: () => askDelete(lib), danger: true },
          ]"
        />
      </li>
    </ul>

    <LibraryFormDialog v-model:open="formOpen" :library="editing" :libraries="libraries" @saved="onSaved" />
    <ConfirmDialog
      v-model:open="deleteOpen"
      :title="t('libraries.deleteTitle')"
      :message="t('libraries.deleteConfirm', { name: deleting?.name ?? '' })"
      :confirm-label="t('common.delete')"
      :action="remove"
    />
  </section>
</template>
