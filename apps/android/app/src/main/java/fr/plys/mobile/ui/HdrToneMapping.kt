package fr.plys.mobile.ui

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.SynchronousMediaCodecAdapter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import fr.plys.mobile.data.Version
import java.io.IOException
import java.util.Locale

data class ToneMapRequest(val mime: String, val transfer: Int)

fun toneMapRequest(version: Version, sdkInt: Int): ToneMapRequest? {
    if (sdkInt < Build.VERSION_CODES.S || !version.hdr) return null
    val mime = when (version.videoCodec.lowercase(Locale.ROOT)) {
        "hevc" -> MimeTypes.VIDEO_H265
        "av1" -> MimeTypes.VIDEO_AV1
        else -> return null
    }
    val transfer = when (version.colorTransfer) {
        "smpte2084" -> MediaFormat.COLOR_TRANSFER_ST2084
        "arib-std-b67" -> MediaFormat.COLOR_TRANSFER_HLG
        else -> return null
    }
    return ToneMapRequest(mime, transfer)
}

fun canRequestToneMap(request: ToneMapRequest, mime: String?, transfer: Int, hardware: Boolean, hasSurface: Boolean): Boolean =
    mime == request.mime && transfer == request.transfer && hardware && hasSurface

fun shouldUseLocalHdr(codec: String?, hdr: Boolean, copyVideo: Boolean?): Boolean =
    codec != null && hdr && copyVideo != false

fun <T> checkedToneMapAdapter(create: () -> T, accepted: (T) -> Boolean, release: (T) -> Unit): T {
    val adapter = create()
    if (!runCatching { accepted(adapter) }.getOrDefault(false)) {
        release(adapter)
        throw IOException("Video decoder rejected HDR to SDR tone mapping")
    }
    return adapter
}

@androidx.annotation.OptIn(UnstableApi::class)
class ToneMappingRenderersFactory(
    context: Context,
    private val request: () -> ToneMapRequest?,
) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out.add(MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(ToneMappingCodecFactory(context, request))
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
            .build())
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
class ToneMappingCodecFactory(context: Context, private val request: () -> ToneMapRequest?) : MediaCodecAdapter.Factory {
    private val defaultFactory = MediaCodecAdapter.Factory.getDefault(context)

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val toneMap = request() ?: return defaultFactory.createAdapter(configuration)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) throw IOException("HDR tone mapping requires Android 12")
        val mediaFormat = configuration.mediaFormat
        val transfer = mediaFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER, -1)
        if (!canRequestToneMap(toneMap, configuration.format.sampleMimeType, transfer,
            configuration.codecInfo.hardwareAccelerated, configuration.surface != null)) {
            throw IOException("HDR tone mapping does not match the video decoder configuration")
        }
        mediaFormat.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        var codec: MediaCodec? = null
        val factory = object : SynchronousMediaCodecAdapter.Factory() {
            override fun createCodec(configuration: MediaCodecAdapter.Configuration): MediaCodec =
                super.createCodec(configuration).also { codec = it }
        }
        return checkedToneMapAdapter(
            create = { factory.createAdapter(configuration) },
            accepted = { codec?.inputFormat?.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, 0) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO },
            release = { it.release() },
        )
    }
}