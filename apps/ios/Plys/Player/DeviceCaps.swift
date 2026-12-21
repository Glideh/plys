import AVFoundation
import VideoToolbox

/// What this device plays without the server transcoding it. Every iPhone and iPad able to run the app decodes H.264
/// and HEVC in hardware up to 4K; AV1 only on recent chips. HDR is announced when the screen shows it, otherwise the
/// server tone maps.
func deviceCaps(maxBitrate: Int64) -> ClientCaps {
    var video = ["h264"]
    let hevc = VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC)
    if hevc { video.append("hevc") }
    if VTIsHardwareDecodeSupported(kCMVideoCodecType_AV1) { video.append("av1") }
    return ClientCaps(
        videoCodecs: video,
        // AVPlayer decodes these in HLS fMP4; Dolby is passed through over AirPlay and HDMI when the receiver takes it.
        audioCodecs: ["aac", "mp3", "ac3", "eac3", "flac"],
        hdr: hevc && AVPlayer.eligibleForHDRPlayback,
        maxHeight: hevc ? 2160 : 1080,
        maxBitrate: maxBitrate > 0 ? maxBitrate : nil
    )
}
