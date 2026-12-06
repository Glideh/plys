<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import BaseButton from '@/components/BaseButton.vue'
import ErrorAlert from '@/components/ErrorAlert.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { localeLabels, locales, type Locale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { languageName } from '@/utils/format'
import { OFF, ORIGINAL } from '@/utils/trackPreferences'

const MAX_AVATAR_BYTES = 2 * 1024 * 1024

const { t, locale } = useI18n()
const auth = useAuthStore()
const errorMessage = useErrorMessage()

const saving = ref(false)
const error = ref('')
const avatarInput = ref<HTMLInputElement | null>(null)
const avatarBusy = ref(false)

async function changeLocale(event: Event) {
  error.value = ''
  saving.value = true
  try {
    await auth.updatePreferences({ locale: (event.target as HTMLSelectElement).value as Locale })
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    saving.value = false
  }
}

async function onAvatarPicked(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  error.value = ''
  if (file.size > MAX_AVATAR_BYTES) {
    error.value = t('profile.avatarTooLarge')
    return
  }
  avatarBusy.value = true
  try {
    await auth.setAvatar(file)
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    avatarBusy.value = false
  }
}

async function removeAvatar() {
  error.value = ''
  avatarBusy.value = true
  try {
    await auth.removeAvatar()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    avatarBusy.value = false
  }
}

// --- learnt track rules ----------------------------------------------------------------------------

const rulesBusy = ref(false)
const languageLabel = (code: string) => languageName(code, locale.value) ?? code
const sortedRules = (rules: Record<string, string>) =>
  Object.entries(rules).sort(([a], [b]) => languageLabel(a).localeCompare(languageLabel(b), locale.value))
const audioRules = computed(() =>
  sortedRules(auth.trackPreferences.audio).map(([language, value]) => ({
    language,
    when: t('profile.whenOriginal', { language: languageLabel(language) }),
    then: value === ORIGINAL ? t('profile.originalVersion') : languageLabel(value),
  })),
)
const subtitleRules = computed(() =>
  sortedRules(auth.trackPreferences.subtitles).map(([language, value]) => ({
    language,
    when: t('profile.whenAudio', { language: languageLabel(language) }),
    then: value === OFF ? t('profile.subtitlesOff') : languageLabel(value),
  })),
)
const hasRules = computed(() => audioRules.value.length > 0 || subtitleRules.value.length > 0)
const ruleGroups = computed(() => [
  { kind: 'audio' as const, title: t('profile.audioRules'), rules: audioRules.value },
  { kind: 'subtitles' as const, title: t('profile.subtitleRules'), rules: subtitleRules.value },
])

async function editRules(change: () => Promise<void>) {
  error.value = ''
  rulesBusy.value = true
  try {
    await change()
  } catch (err) {
    error.value = errorMessage(err)
  } finally {
    rulesBusy.value = false
  }
}
</script>

<template>
  <section class="max-w-2xl space-y-6 px-4 py-8 sm:px-8">
    <div>
      <h1 class="text-2xl font-semibold">{{ t('profile.title') }}</h1>
      <p class="mt-1 text-sm text-slate-400">{{ t('profile.subtitle') }}</p>
    </div>

    <ErrorAlert v-if="error" :message="error" />

    <div class="flex items-center gap-5 rounded-2xl border border-white/5 bg-surface-900 p-6">
      <UserAvatar :user="auth.user" class="size-20 text-2xl" />
      <div class="min-w-0 flex-1 space-y-3">
        <p class="text-sm font-medium text-slate-300">{{ t('profile.avatar') }}</p>
        <p class="text-xs text-slate-500">{{ t('profile.avatarHelp') }}</p>
        <div class="flex flex-wrap gap-2">
          <BaseButton :loading="avatarBusy" @click="avatarInput?.click()">{{ t('profile.avatarUpload') }}</BaseButton>
          <BaseButton v-if="auth.user?.avatarUpdatedAt" :disabled="avatarBusy" variant="danger" @click="removeAvatar">
            {{ t('profile.avatarRemove') }}
          </BaseButton>
        </div>
        <input
          ref="avatarInput"
          type="file"
          accept="image/jpeg,image/png"
          class="hidden"
          @change="onAvatarPicked"
        />
      </div>
    </div>

    <div class="space-y-3 rounded-2xl border border-white/5 bg-surface-900 p-6">
      <label for="profile-locale" class="block text-sm font-medium text-slate-300">{{ t('profile.language') }}</label>
      <select
        id="profile-locale"
        :value="auth.user?.locale"
        :disabled="saving"
        class="block w-full rounded-lg border border-white/10 bg-surface-800 px-3.5 py-2.5 text-slate-100 focus:border-accent-500 focus:ring-2 focus:ring-accent-500/30 focus:outline-none sm:w-64"
        @change="changeLocale"
      >
        <option v-for="l in locales" :key="l" :value="l">{{ localeLabels[l] }}</option>
      </select>
      <p class="text-xs text-slate-500">{{ t('profile.languageHelp') }}</p>
    </div>

    <div class="space-y-4 rounded-2xl border border-white/5 bg-surface-900 p-6">
      <div class="flex items-start justify-between gap-4">
        <div>
          <h2 class="text-sm font-medium text-slate-300">{{ t('profile.tracks') }}</h2>
          <p class="mt-1 text-xs text-slate-500">{{ t('profile.tracksHelp') }}</p>
        </div>
        <BaseButton v-if="hasRules" :disabled="rulesBusy" variant="danger" @click="editRules(auth.resetTrackRules)">
          {{ t('profile.forgetRules') }}
        </BaseButton>
      </div>
      <p v-if="!hasRules" class="text-sm text-slate-400">{{ t('profile.tracksEmpty') }}</p>
      <template v-for="group in ruleGroups" :key="group.kind">
        <div v-if="group.rules.length" class="space-y-2">
          <h3 class="text-xs font-medium tracking-wide text-slate-500 uppercase">{{ group.title }}</h3>
          <ul class="divide-y divide-white/5 rounded-lg border border-white/5">
            <li v-for="rule in group.rules" :key="rule.language" class="flex items-center gap-3 px-3 py-2 text-sm">
              <span class="min-w-0 flex-1 truncate text-slate-300">{{ rule.when }}</span>
              <span class="text-slate-100">{{ rule.then }}</span>
              <button
                type="button"
                class="rounded-md px-2 py-1 text-xs text-slate-400 hover:bg-white/10 hover:text-slate-100 disabled:opacity-50"
                :disabled="rulesBusy"
                @click="editRules(() => auth.removeTrackRule(group.kind, rule.language))"
              >
                {{ t('profile.forgetRule') }}
              </button>
            </li>
          </ul>
        </div>
      </template>
    </div>
  </section>
</template>
