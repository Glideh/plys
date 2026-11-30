package fr.plys.tv

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.ui.ToneMapRequest
import fr.plys.tv.ui.ToneMappingCodecFactory
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException

@androidx.annotation.OptIn(UnstableApi::class)
class HdrToneMappingTest {
    private val request = ToneMapRequest(MimeTypes.VIDEO_H265, MediaFormat.COLOR_TRANSFER_ST2084)

    private fun inputFormat(): MediaFormat = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H265, 1280, 720).apply {
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_ST2084)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
    }

    @Test fun noSurfaceRejectsLocalToneMapping() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val decoders = MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_H265, false, false)
        assumeTrue(decoders.isNotEmpty())
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setWidth(1280).setHeight(720).build()
        val config = MediaCodecAdapter.Configuration.createForVideoDecoding(decoders.first(), inputFormat(), format, null, null)
        val factory = ToneMappingCodecFactory(InstrumentationRegistry.getInstrumentation().targetContext) { request }
        assertThrows(IOException::class.java) { factory.createAdapter(config) }
    }

    @Test fun decoderResponseControlsAcceptance() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val decoder = MediaCodecUtil.getDecoderInfos(MimeTypes.VIDEO_H265, false, false).firstOrNull { it.hardwareAccelerated }
        assumeTrue(decoder != null)
        val info = requireNotNull(decoder)
        val texture = SurfaceTexture(0)
        val surface = Surface(texture)
        try {
            val reference = MediaCodec.createByCodecName(info.name)
            val supported = try {
                val input = inputFormat().apply {
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
                reference.configure(input, surface, null, 0)
                reference.start()
                reference.inputFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, 0) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO
            } catch (_: RuntimeException) {
                null
            } finally {
                reference.release()
            }
            assumeTrue(supported != null)
            val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setWidth(1280).setHeight(720).build()
            val config = MediaCodecAdapter.Configuration.createForVideoDecoding(info, inputFormat(), format, surface, null)
            val factory = ToneMappingCodecFactory(InstrumentationRegistry.getInstrumentation().targetContext) { request }
            if (supported == true) factory.createAdapter(config).release()
            else assertThrows(IOException::class.java) { factory.createAdapter(config) }
        } finally {
            surface.release()
            texture.release()
        }
    }
}