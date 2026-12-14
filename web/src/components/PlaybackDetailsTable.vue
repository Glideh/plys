<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { PlaybackDetails } from '@/api/adminPlayback'
import { formatBitrate } from '@/utils/bandwidth'

/** Source, client capabilities and output of a playback session, with the reasons for transcoding. */
defineProps<{ details: PlaybackDetails }>()

const { t, locale } = useI18n()

function bitrate(bps?: number) {
  return bps ? formatBitrate(bps, locale.value) : undefined
}

function describe(...parts: (string | false | undefined)[]) {
  return parts.filter(Boolean).join(' · ')
}

function dimensions(width?: number, height?: number) {
  return width && height ? `${width}×${height}` : undefined
}

function channels(count?: number) {
  return count ? t('adminPlayback.channels', count) : undefined
}

function codecs(list: string[]) {
  return list.join(', ').toUpperCase() || t('adminPlayback.none')
}

const SUBTITLE_CODECS: Record<string, string> = { hdmv_pgs_subtitle: 'PGS', dvd_subtitle: 'VobSub', dvb_subtitle: 'DVB' }

function bitDepth(pixFmt?: string) {
  const bits = pixFmt?.match(/p(1[02])/)?.[1]
  return bits ? t('adminPlayback.bits', { bits }) : undefined
}

function dynamicRange(transfer?: string) {
  if (transfer === 'smpte2084') return 'HDR PQ'
  if (transfer === 'arib-std-b67') return 'HDR HLG'
  return undefined
}

function columns({ source }: PlaybackDetails) {
  return Number(Boolean(source.video)) + Number(Boolean(source.audio)) || 1
}

function pipelineSteps(pipeline: NonNullable<PlaybackDetails['videoPipeline']>) {
  return [
    { name: 'decode', device: pipeline.decode },
    ...(pipeline.toneMap ? [{ name: 'toneMap', device: pipeline.toneMap }] : []),
    ...(pipeline.burnSubtitle ? [{ name: 'burnSubtitle', device: pipeline.burnSubtitle }] : []),
    { name: 'scale', device: pipeline.scale },
    { name: 'encode', device: pipeline.encode },
  ]
}
</script>

<template>
  <div>
    <table class="w-full table-fixed text-left text-sm text-slate-300">
      <thead class="text-xs text-slate-400">
        <tr>
          <th v-if="details.source.video" scope="col" class="pb-1 pe-3 font-medium text-slate-100" :class="{ 'w-3/5': details.source.audio }">{{ t('adminPlayback.video') }}</th>
          <th v-if="details.source.audio" scope="col" class="pb-1 font-medium text-slate-100">{{ t('adminPlayback.audio') }}</th>
        </tr>
      </thead>
      <tbody class="border-t border-white/5 align-top wrap-break-word">
        <tr>
          <th scope="rowgroup" :colspan="columns(details)" class="pt-2 text-xs font-normal text-slate-400">{{ t('adminPlayback.source') }}</th>
        </tr>
        <tr>
          <td v-if="details.source.video" class="pt-0.5 pb-2 pe-3">
            {{ describe(details.source.video.codec.toUpperCase(), dimensions(details.source.video.width, details.source.video.height), dynamicRange(details.source.video.colorTransfer), bitDepth(details.source.video.pixFmt)) }}
          </td>
          <td v-if="details.source.audio" class="pt-0.5 pb-2">{{ describe(details.source.audio.codec.toUpperCase(), channels(details.source.audio.channels)) }}</td>
        </tr>
      </tbody>
      <tbody class="border-t border-white/5 align-top wrap-break-word">
        <tr>
          <th scope="rowgroup" :colspan="columns(details)" class="pt-2 text-xs font-normal text-slate-400">{{ t('adminPlayback.client') }}</th>
        </tr>
        <tr>
          <td v-if="details.source.video" class="pt-0.5 pb-2 pe-3">
            {{ describe(codecs(details.caps.videoCodecs), details.caps.maxHeight ? `≤ ${details.caps.maxHeight}p` : t('adminPlayback.noLimit'), details.caps.hdr ? 'HDR' : t('adminPlayback.sdrOnly'), !!details.caps.maxBitrate && `≤ ${bitrate(details.caps.maxBitrate)}`) }}
          </td>
          <td v-if="details.source.audio" class="pt-0.5 pb-2">
            {{ describe(codecs(details.caps.audioCodecs), details.caps.preferredAudioCodec && t('adminPlayback.preferred', { codec: details.caps.preferredAudioCodec.toUpperCase() })) }}
          </td>
        </tr>
      </tbody>
      <tbody class="border-t border-white/5 align-top wrap-break-word">
        <tr>
          <th scope="rowgroup" :colspan="columns(details)" class="pt-2 text-xs font-normal text-slate-400">{{ t('adminPlayback.output') }}</th>
        </tr>
        <tr>
          <td v-if="details.source.video" class="pt-0.5 pb-2 pe-3">
            <p :class="details.plan.copyVideo ? 'text-emerald-300' : 'text-amber-300'">
              {{ details.plan.copyVideo ? t('adminPlayback.copy') : describe('H.264', dimensions(details.plan.width, details.plan.height), bitrate(details.plan.videoBitrate), details.plan.tonemap && t('adminPlayback.tonemap')) }}
            </p>
            <p v-if="details.plan.burnSubtitle && details.source.subtitle" class="text-amber-300">
              {{ t('adminPlayback.burnedSubtitle', { codec: SUBTITLE_CODECS[details.source.subtitle.codec] ?? details.source.subtitle.codec.toUpperCase() }) }}
            </p>
            <ul v-if="details.videoPipeline" class="mt-1 text-xs text-slate-400">
              <li v-for="step in pipelineSteps(details.videoPipeline)" :key="step.name">
                {{ t('adminPlayback.step', { step: t(`adminPlayback.steps.${step.name}`), device: t(`adminPlayback.devices.${step.device}`) }) }}
              </li>
            </ul>
          </td>
          <td v-if="details.source.audio" class="pt-0.5 pb-2" :class="details.plan.copyAudio ? 'text-emerald-300' : 'text-sky-300'">
            {{ details.plan.copyAudio ? t('adminPlayback.copy') : describe(details.outputAudioCodec?.toUpperCase(), channels(details.plan.audioChannels)) }}
          </td>
        </tr>
      </tbody>
    </table>

    <p v-if="details.reasons.length" class="mt-3 text-sm text-slate-400">
      <span class="text-slate-300">{{ t('adminPlayback.reason') }}</span>
      {{ [...new Set(details.reasons)].map((reason) => t(`adminPlayback.reasons.${reason}`)).join(' · ') }}
    </p>
  </div>
</template>
