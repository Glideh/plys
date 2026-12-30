<script setup lang="ts">
import { LibraryBig, MonitorPlay, Server, Settings, Users } from '@lucide/vue'
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
const tabs = [
  { name: 'admin-libraries', label: 'admin.libraries', icon: LibraryBig },
  { name: 'admin-users', label: 'admin.users', icon: Users },
  { name: 'admin-playback', label: 'admin.playback', icon: MonitorPlay },
  { name: 'admin-servers', label: 'admin.servers', icon: Server },
  { name: 'admin-settings', label: 'admin.settings', icon: Settings },
] as const
</script>

<template>
  <main class="mx-auto max-w-screen-xl px-4 py-6 sm:px-8">
    <div class="border-b border-white/5 xl:flex xl:items-center xl:justify-between xl:gap-8">
      <h1 class="text-xl font-bold tracking-tight">{{ t('nav.admin') }}</h1>
      <!-- Without room for five labels, only the active tab shows its own, so the row never wraps or scrolls. -->
      <nav class="mt-2 flex lg:gap-1 xl:mt-0">
        <RouterLink
          v-for="tab in tabs"
          :key="tab.name"
          :to="{ name: tab.name }"
          :aria-label="t(tab.label)"
          :title="t(tab.label)"
          class="group -mb-px flex min-w-8 flex-1 items-center justify-center gap-1.5 border-b-2 border-transparent px-1 py-2.5 text-xs font-medium text-slate-400 transition hover:text-slate-100 aria-[current=page]:min-w-0 aria-[current=page]:flex-auto sm:gap-2 sm:text-sm lg:flex-none lg:px-4 lg:aria-[current=page]:flex-none"
          active-class="!border-accent-500 !text-slate-100"
        >
          <component :is="tab.icon" class="size-5 shrink-0 lg:size-4" aria-hidden="true" />
          <span class="hidden truncate group-aria-[current=page]:inline lg:inline">{{ t(tab.label) }}</span>
        </RouterLink>
      </nav>
    </div>
    <div class="mt-6">
      <RouterView />
    </div>
  </main>
</template>
