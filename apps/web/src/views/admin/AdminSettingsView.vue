<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { metadataLanguageNames, metadataLanguages, settingsApi, type ServerSettings } from '@/api/settings'
import BaseButton from '@/components/BaseButton.vue'
import ConfirmDialog from '@/components/ConfirmDialog.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import KeyStatus from '@/components/KeyStatus.vue'
import SettingsCard from '@/components/SettingsCard.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'

type SettingsUpdate = Parameters<typeof settingsApi.update>[0]
type Section = 'server' | 'metadata' | 'subtitles'

const inputClass =
  'mt-1.5 block w-full rounded-lg border border-white/10 bg-surface-800 px-3.5 py-2.5 text-sm text-slate-100 placeholder-slate-500 focus:border-accent-500 focus:ring-2 focus:ring-accent-500/30 focus:outline-none'
const removeClass = 'hover:!bg-red-500/15 hover:!text-red-300'

const { t } = useI18n()
const errorMessage = useErrorMessage()

const current = ref<ServerSettings | null>(null)
const loadError = ref('')
const newKey = ref('')
const osKey = ref('')
const osUsername = ref('')
const osPassword = ref('')
const nameDraft = ref('')
const urlDraft = ref('')

const saving = ref<Section | null>(null)
/** Outcome of the last save, shown in the card it belongs to. */
const outcome = ref<{ section: Section; notice?: string; error?: string } | null>(null)
const outcomeOf = (section: Section) => (outcome.value?.section === section ? outcome.value : null)

const serverChanged = computed(
  () => !!current.value && (nameDraft.value.trim() !== current.value.serverName || urlDraft.value.trim() !== current.value.publicUrl),
)
const subtitlesChanged = computed(
  () => !!current.value && (!!osKey.value.trim() || !!osPassword.value || osUsername.value.trim() !== current.value.openSubtitlesUsername),
)

/** Fills the fields of a section from the saved settings; what is being typed in the others is left alone. */
function resetDrafts(section: Section, settings: ServerSettings) {
  if (section === 'server') {
    nameDraft.value = settings.serverName
    urlDraft.value = settings.publicUrl
  } else if (section === 'metadata') {
    newKey.value = ''
  } else {
    osKey.value = ''
    osPassword.value = ''
    osUsername.value = settings.openSubtitlesUsername
  }
}

async function apply(section: Section, body: SettingsUpdate) {
  outcome.value = null
  current.value = await settingsApi.update(body)
  // Choosing a language must not drop a key being typed next to it.
  if (body.metadataLanguage === undefined) resetDrafts(section, current.value)
  // Only the metadata settings make the server scan the libraries again.
  outcome.value = { section, notice: t(section === 'metadata' ? 'settings.savedRescan' : 'settings.saved') }
}

async function save(section: Section, body: SettingsUpdate) {
  saving.value = section
  try {
    await apply(section, body)
  } catch (err) {
    outcome.value = { section, error: errorMessage(err) }
  } finally {
    saving.value = null
  }
}

/** Fields left empty keep their stored value, except the username, which clears the login. */
function saveOpenSubtitles() {
  const body: SettingsUpdate = { openSubtitlesUsername: osUsername.value.trim() }
  if (osKey.value.trim()) body.openSubtitlesApiKey = osKey.value.trim()
  if (osPassword.value) body.openSubtitlesPassword = osPassword.value
  void save('subtitles', body)
}

/** Changes with wide effects go through a dialog, which reports their errors itself. */
interface Confirmation {
  title: string
  message: string
  confirmLabel: string
  variant: 'primary' | 'danger'
  section: Section
  body: SettingsUpdate
}
const confirmOpen = ref(false)
const confirmation = ref<Confirmation | null>(null)

function ask(request: Confirmation) {
  confirmation.value = request
  confirmOpen.value = true
}

function askRemoveKey(section: Section, message: string, body: SettingsUpdate) {
  ask({ title: t('settings.removeKey'), message, confirmLabel: t('settings.removeKey'), variant: 'danger', section, body })
}

function askLanguage(event: Event) {
  const select = event.target as HTMLSelectElement
  const metadataLanguage = select.value
  // The list keeps showing the saved language until the change is confirmed.
  select.value = current.value!.metadataLanguage
  ask({
    title: t('settings.language'),
    message: t('settings.changeLanguageConfirm', { language: metadataLanguageNames[metadataLanguage] ?? metadataLanguage }),
    confirmLabel: t('settings.changeLanguage'),
    variant: 'primary',
    section: 'metadata',
    body: { metadataLanguage },
  })
}

onMounted(async () => {
  try {
    const settings = await settingsApi.get()
    current.value = settings
    for (const section of ['server', 'metadata', 'subtitles'] as const) resetDrafts(section, settings)
  } catch (err) {
    loadError.value = errorMessage(err)
  }
})
</script>

<template>
  <section>
    <h2 class="sr-only">{{ t('admin.settings') }}</h2>
    <ErrorAlert v-if="loadError" :message="loadError" />
    <div v-else-if="!current" class="h-64 animate-pulse rounded-2xl bg-surface-800/60" />

    <div v-else class="space-y-4">
      <SettingsCard
        :title="t('settings.serverIdentity')"
        :help="t('settings.serverIdentityHelp')"
        :notice="outcomeOf('server')?.notice"
        :error="outcomeOf('server')?.error"
      >
        <form class="space-y-4" @submit.prevent="save('server', { serverName: nameDraft.trim(), publicUrl: urlDraft.trim() })">
          <div>
            <label for="server-name" class="block text-sm font-medium text-slate-300">{{ t('settings.serverName') }}</label>
            <input id="server-name" v-model="nameDraft" type="text" maxlength="64" :class="inputClass" />
            <p class="mt-1.5 text-xs text-slate-500">{{ t('settings.serverNameHelp') }}</p>
          </div>
          <div>
            <label for="server-public-url" class="block text-sm font-medium text-slate-300">{{ t('settings.publicUrl') }}</label>
            <input
              id="server-public-url"
              v-model="urlDraft"
              type="url"
              inputmode="url"
              autocomplete="off"
              spellcheck="false"
              placeholder="https://plys.example.org"
              :class="inputClass"
              class="font-mono"
            />
            <p class="mt-1.5 text-xs text-slate-500">{{ t('settings.publicUrlHelp') }}</p>
          </div>
          <BaseButton type="submit" variant="primary" :loading="saving === 'server'" :disabled="!!saving || !serverChanged || !nameDraft.trim()">
            {{ t('common.save') }}
          </BaseButton>
        </form>
      </SettingsCard>

      <SettingsCard
        :title="t('settings.metadata')"
        :help="t('settings.metadataHelp')"
        :link="{ href: 'https://www.themoviedb.org/settings/api', label: t('settings.getKey') }"
        :notice="outcomeOf('metadata')?.notice"
        :error="outcomeOf('metadata')?.error"
      >
        <form class="space-y-3" @submit.prevent="save('metadata', { tmdbApiKey: newKey.trim() })">
          <div>
            <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
              <label for="tmdb-key" class="text-sm font-medium text-slate-300">{{ t('settings.tmdbKey') }}</label>
              <KeyStatus :configured="current!.tmdbConfigured" :missing-label="t('settings.keyMissing')" />
            </div>
            <input
              id="tmdb-key"
              v-model="newKey"
              type="password"
              autocomplete="off"
              spellcheck="false"
              :placeholder="t('settings.keyPlaceholder')"
              :class="inputClass"
              class="font-mono"
            />
          </div>
          <div class="flex flex-wrap gap-2">
            <BaseButton type="submit" variant="primary" :loading="saving === 'metadata'" :disabled="!!saving || !newKey.trim()">
              {{ t('settings.saveKey') }}
            </BaseButton>
            <BaseButton
              v-if="current!.tmdbConfigured"
              :class="removeClass"
              :disabled="!!saving"
              @click="askRemoveKey('metadata', t('settings.removeTmdbKeyConfirm'), { tmdbApiKey: '' })"
            >
              {{ t('settings.removeKey') }}
            </BaseButton>
          </div>
        </form>

        <div class="border-t border-white/5 pt-5">
          <label for="metadata-language" class="block text-sm font-medium text-slate-300">{{ t('settings.language') }}</label>
          <select
            id="metadata-language"
            :value="current!.metadataLanguage"
            :disabled="!!saving"
            :class="inputClass"
            class="sm:max-w-64"
            @change="askLanguage"
          >
            <option v-for="l in metadataLanguages" :key="l" :value="l">{{ metadataLanguageNames[l] }}</option>
          </select>
          <p class="mt-1.5 text-xs text-slate-500">{{ t('settings.languageHelp') }}</p>
        </div>
      </SettingsCard>

      <SettingsCard
        :title="t('settings.subtitles')"
        :help="t('settings.subtitlesHelp')"
        :link="{ href: 'https://www.opensubtitles.com/consumers', label: t('settings.getOpenSubtitlesKey') }"
        :notice="outcomeOf('subtitles')?.notice"
        :error="outcomeOf('subtitles')?.error"
      >
        <form class="space-y-4" @submit.prevent="saveOpenSubtitles">
          <div>
            <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
              <label for="opensubtitles-key" class="text-sm font-medium text-slate-300">{{ t('settings.openSubtitlesKey') }}</label>
              <KeyStatus :configured="current!.openSubtitlesConfigured" :missing-label="t('settings.subtitlesKeyMissing')" />
            </div>
            <input
              id="opensubtitles-key"
              v-model="osKey"
              type="password"
              autocomplete="off"
              spellcheck="false"
              :placeholder="t('settings.keyPlaceholder')"
              :class="inputClass"
              class="font-mono"
            />
          </div>
          <div>
            <div class="grid gap-3 sm:grid-cols-2">
              <div>
                <label for="opensubtitles-username" class="block text-sm font-medium text-slate-300">{{ t('common.username') }}</label>
                <input id="opensubtitles-username" v-model="osUsername" type="text" autocomplete="off" spellcheck="false" :class="inputClass" />
              </div>
              <div>
                <label for="opensubtitles-password" class="block text-sm font-medium text-slate-300">{{ t('common.password') }}</label>
                <input
                  id="opensubtitles-password"
                  v-model="osPassword"
                  type="password"
                  autocomplete="new-password"
                  :placeholder="current!.openSubtitlesUsername ? t('settings.passwordUnchanged') : ''"
                  :class="inputClass"
                />
              </div>
            </div>
            <p class="mt-1.5 text-xs text-slate-500">{{ t('settings.openSubtitlesLoginHelp') }}</p>
          </div>
          <div class="flex flex-wrap gap-2">
            <BaseButton
              type="submit"
              variant="primary"
              :loading="saving === 'subtitles'"
              :disabled="!!saving || !subtitlesChanged || (!current!.openSubtitlesConfigured && !osKey.trim())"
            >
              {{ t('common.save') }}
            </BaseButton>
            <BaseButton
              v-if="current!.openSubtitlesConfigured"
              :class="removeClass"
              :disabled="!!saving"
              @click="askRemoveKey('subtitles', t('settings.removeOpenSubtitlesKeyConfirm'), { openSubtitlesApiKey: '' })"
            >
              {{ t('settings.removeKey') }}
            </BaseButton>
          </div>
        </form>
      </SettingsCard>

      <p class="text-xs text-slate-500">{{ t('settings.attribution') }}</p>
    </div>

    <ConfirmDialog
      v-if="confirmation"
      v-model:open="confirmOpen"
      :title="confirmation.title"
      :message="confirmation.message"
      :confirm-label="confirmation.confirmLabel"
      :variant="confirmation.variant"
      :action="() => apply(confirmation!.section, confirmation!.body)"
    />
  </section>
</template>
