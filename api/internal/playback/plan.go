// Package playback turns a media file into an HLS stream, copying what the client can play and
// transcoding the rest, on the GPU when one is available.
package playback

import (
	"fmt"
	"path/filepath"
	"slices"
	"strconv"
	"strings"

	"toto/api/internal/scanner"
)

const (
	SegmentSeconds  = 4
	maxOutputHeight = 1080
	// copySeekNudge is added to a keyframe start when a stream is copied. With B-frames, ffmpeg seeks 3/23 s
	// before -ss; asked for the keyframe itself, it lands on the previous one, so the copied stream starts
	// seconds earlier than the session while decoded streams start on time.
	copySeekNudge = 0.2
)

// Accel is the hardware acceleration used for transcoding.
type Accel string

const (
	AccelQSV   Accel = "qsv"
	AccelVAAPI Accel = "vaapi"
	AccelNone  Accel = "none"
)

// ClientCaps lists what the client can decode, as reported by the browser (MediaSource) or the mobile app.
type ClientCaps struct {
	VideoCodecs         []string `json:"videoCodecs"`
	AudioCodecs         []string `json:"audioCodecs"`
	HDR                 bool     `json:"hdr"`
	MaxHeight           int      `json:"maxHeight"`
	PreferredAudioCodec string   `json:"preferredAudioCodec,omitempty"`
	// MaxBitrate caps the stream, in bits per second, for slow links; 0 means no limit.
	MaxBitrate int64 `json:"maxBitrate,omitempty"`
	// MaxAudioChannels caps the audio channels, for players that cannot decode multichannel audio (the Google Cast
	// receiver fails on 5.1 AAC); 0 means no limit.
	MaxAudioChannels int `json:"maxAudioChannels,omitempty"`
	// SegmentFormat is SegmentMPEGTS for players that do not know fragmented MP4 segments or HLS (DLNA renderers such
	// as Samsung TVs, which get the segments as one stream); empty or SegmentFMP4 otherwise.
	SegmentFormat string `json:"segmentFormat,omitempty"`
	// IgnoresRotation is set by players that show a copied video unrotated (many Android TV decoders ignore
	// the display rotation of the stream): rotated videos are then transcoded upright.
	IgnoresRotation bool `json:"ignoresRotation,omitempty"`
}

// Container of the HLS segments.
const (
	SegmentFMP4   = "fmp4"
	SegmentMPEGTS = "mpegts"
)

// Video codecs that fit in fMP4 HLS segments and can therefore be copied.
var copyableVideo = []string{"h264", "hevc", "av1"}

// Audio codecs that fit in fMP4; the client must also support them.
var copyableAudio = []string{"aac", "mp3", "opus", "flac", "ac3", "eac3", "alac"}

// Codecs copied in MPEG-TS segments, which players other than ours only expect to hold these.
var (
	copyableVideoTS = []string{"h264", "hevc"}
	copyableAudioTS = []string{"aac", "mp3", "ac3", "eac3"}
)

// GPUs decode these codecs; others (MPEG-4 Part 2, VC-1...) are decoded on the CPU and uploaded.
var hwDecodable = []string{"h264", "hevc", "av1", "vp9", "mpeg2video"}

type Source struct {
	Path     string
	Duration float64
	// Bitrate is the overall bitrate of the file in bits per second, 0 when unknown.
	Bitrate int64
	Video   *scanner.Stream
	Audio   *scanner.Stream
	// Subtitle is set only for image subtitles, which must be burned into the picture.
	Subtitle *scanner.Stream
	// TextSubtitle is converted to WebVTT next to the segments while the stream is produced.
	TextSubtitle *scanner.Stream
}

type Plan struct {
	CopyVideo     bool `json:"copyVideo"`
	CopyAudio     bool `json:"copyAudio"`
	Tonemap       bool `json:"tonemap"`
	BurnSubtitle  bool `json:"burnSubtitle"`
	Width         int  `json:"width,omitempty"`
	Height        int  `json:"height,omitempty"`
	AudioChannels int  `json:"audioChannels,omitempty"`
	// AudioCodec is only set when transcoding to something other than AAC.
	AudioCodec string `json:"audioCodec,omitempty"`
	// VideoBitrate caps the transcoded video in bits per second to honour the client's bandwidth limit;
	// 0 encodes at constant quality.
	VideoBitrate int64 `json:"videoBitrate,omitempty"`
	// Rotation is the source display rotation that the transcode applies to the picture, which is then
	// upright: Width and Height are those of the rotated picture.
	Rotation int `json:"rotation,omitempty"`
	// SegmentFormat is only set for MPEG-TS segments, instead of fragmented MP4.
	SegmentFormat string `json:"segmentFormat,omitempty"`
}

type Reason string

const (
	ReasonImageSubtitle       Reason = "image_subtitle"
	ReasonVideoContainerCodec Reason = "video_container_codec"
	ReasonVideoClientCodec    Reason = "video_client_codec"
	ReasonH264HighBitDepth    Reason = "h264_high_bit_depth"
	ReasonHDRUnsupported      Reason = "hdr_unsupported"
	ReasonHeightLimit         Reason = "height_limit"
	ReasonAudioContainerCodec Reason = "audio_container_codec"
	ReasonAudioClientCodec    Reason = "audio_client_codec"
	ReasonPreferredSurround   Reason = "preferred_surround"
	ReasonBitrateLimit        Reason = "bitrate_limit"
	ReasonRotation            Reason = "rotation"
	ReasonAudioChannelLimit   Reason = "audio_channel_limit"
)

const (
	// minVideoBitrate keeps a watchable picture however low the requested limit is.
	minVideoBitrate = 300_000
	// Below this limit, surround or lossless audio would take too large a share of the bandwidth.
	lightAudioLimit = 4_000_000
)

func IsHDR(v *scanner.Stream) bool {
	return v != nil && (v.ColorTransfer == "smpte2084" || v.ColorTransfer == "arib-std-b67")
}

func is10Bit(v *scanner.Stream) bool {
	return strings.Contains(v.PixFmt, "10") || strings.Contains(v.PixFmt, "12")
}

// Decide copies streams the client can play and transcodes the others.
func Decide(src Source, caps ClientCaps) Plan {
	p, _ := decide(src, caps)
	return p
}

func decide(src Source, caps ClientCaps) (Plan, []Reason) {
	var p Plan
	var reasons []Reason
	videoCodecs, audioCodecs := copyableVideo, copyableAudio
	if caps.SegmentFormat == SegmentMPEGTS {
		p.SegmentFormat = SegmentMPEGTS
		videoCodecs, audioCodecs = copyableVideoTS, copyableAudioTS
	}
	add := func(blocked bool, reason Reason) {
		if blocked {
			reasons = append(reasons, reason)
		}
	}
	// A file of unknown bitrate is trusted to fit, as before the limit existed.
	overBudget := caps.MaxBitrate > 0 && src.Bitrate > caps.MaxBitrate
	if v := src.Video; v != nil {
		add(src.Subtitle != nil, ReasonImageSubtitle)
		add(!slices.Contains(videoCodecs, v.Codec), ReasonVideoContainerCodec)
		add(!slices.Contains(caps.VideoCodecs, v.Codec), ReasonVideoClientCodec)
		add(v.Codec == "h264" && is10Bit(v), ReasonH264HighBitDepth)
		add(IsHDR(v) && !caps.HDR, ReasonHDRUnsupported)
		add(caps.MaxHeight != 0 && v.Height > caps.MaxHeight, ReasonHeightLimit)
		add(overBudget, ReasonBitrateLimit)
		add(v.Rotation != 0 && caps.IgnoresRotation, ReasonRotation)
		p.CopyVideo = len(reasons) == 0
		if !p.CopyVideo {
			p.Tonemap = IsHDR(v)
			p.BurnSubtitle = src.Subtitle != nil
			p.Rotation = v.Rotation
			p.Width, p.Height = videoSize(v, caps.MaxHeight)
		}
	}
	if a := src.Audio; a != nil {
		tooManyChannels := caps.MaxAudioChannels > 0 && a.Channels > caps.MaxAudioChannels
		preferSurround := a.Channels > 2 && (caps.MaxAudioChannels == 0 || caps.MaxAudioChannels > 2) && slices.Contains([]string{"ac3", "eac3"}, caps.PreferredAudioCodec) && slices.Contains(caps.AudioCodecs, caps.PreferredAudioCodec)
		videoReasons := len(reasons)
		add(!slices.Contains(audioCodecs, a.Codec), ReasonAudioContainerCodec)
		add(!slices.Contains(caps.AudioCodecs, a.Codec), ReasonAudioClientCodec)
		add(preferSurround && a.Codec != "ac3" && a.Codec != "eac3", ReasonPreferredSurround)
		heavyAudio := overBudget && caps.MaxBitrate < lightAudioLimit && (a.Channels > 2 || slices.Contains([]string{"flac", "alac", "truehd", "dts", "pcm_s16le", "pcm_s24le"}, a.Codec))
		add(heavyAudio, ReasonBitrateLimit)
		add(tooManyChannels, ReasonAudioChannelLimit)
		p.CopyAudio = len(reasons) == videoReasons
		if !p.CopyAudio {
			p.AudioChannels = min(max(a.Channels, 2), 6)
			if caps.MaxAudioChannels > 0 {
				p.AudioChannels = min(p.AudioChannels, caps.MaxAudioChannels)
			}
			if heavyAudio {
				// Stereo AAC leaves the bandwidth to the picture.
				p.AudioChannels = 2
			} else if preferSurround {
				p.AudioCodec = caps.PreferredAudioCodec
			} else if !slices.Contains(caps.AudioCodecs, "aac") && slices.Contains(caps.AudioCodecs, "flac") && p.SegmentFormat != SegmentMPEGTS {
				p.AudioCodec = "flac"
			}
		}
	}
	if v := src.Video; v != nil && !p.CopyVideo && caps.MaxBitrate > 0 {
		p.VideoBitrate = max(caps.MaxBitrate-p.audioBitrate(src.Audio), minVideoBitrate)
		limit := heightForBitrate(p.VideoBitrate)
		if caps.MaxHeight > 0 {
			limit = min(limit, caps.MaxHeight)
		}
		p.Width, p.Height = videoSize(v, limit)
	}
	return p, reasons
}

// videoSize is the transcoded picture size. A video turned a quarter is limited on its coded size, so that a
// portrait 1080p video keeps its 1080x1920 pixels, then the sides are swapped since the picture is sent upright.
func videoSize(v *scanner.Stream, limit int) (int, int) {
	w, h := outputSize(v.Width, v.Height, limit)
	if v.Rotation == 90 || v.Rotation == 270 {
		return h, w
	}
	return w, h
}

// heightForBitrate picks the picture height that still looks sharp at a video bitrate.
func heightForBitrate(bitrate int64) int {
	switch {
	case bitrate >= 6_000_000:
		return 1080
	case bitrate >= 3_000_000:
		return 720
	case bitrate >= 1_200_000:
		return 480
	default:
		return 360
	}
}

// audioBitrate estimates the audio share of the stream in bits per second.
func (p Plan) audioBitrate(a *scanner.Stream) int64 {
	if a == nil {
		return 0
	}
	codec, channels := p.audioEncoder(), p.AudioChannels
	if p.CopyAudio {
		codec, channels = a.Codec, a.Channels
	}
	switch codec {
	case "flac", "alac", "truehd", "dts", "pcm_s16le", "pcm_s24le":
		return 1_500_000
	case "ac3", "eac3":
		return 640_000
	}
	if channels > 2 {
		return 384_000
	}
	return 192_000
}

// StreamBitrate is the expected bitrate of the stream in bits per second, 0 when it cannot be known before
// encoding (constant quality transcode).
func (p Plan) StreamBitrate(src Source) int64 {
	switch {
	case src.Video == nil || p.CopyVideo:
		if src.Video == nil && !p.CopyAudio {
			return p.audioBitrate(src.Audio)
		}
		return src.Bitrate
	case p.VideoBitrate > 0:
		return p.VideoBitrate + p.audioBitrate(src.Audio)
	}
	return 0
}

func (p Plan) audioEncoder() string {
	if p.AudioCodec == "ac3" || p.AudioCodec == "eac3" || p.AudioCodec == "flac" {
		return p.AudioCodec
	}
	return "aac"
}

// outputSize caps the height at 1080 (or the client limit) and keeps the aspect ratio with even dimensions.
func outputSize(w, h, clientMax int) (int, int) {
	limit := maxOutputHeight
	if clientMax > 0 && clientMax < limit {
		limit = clientMax
	}
	if w <= 0 || h <= 0 {
		return 1920 * limit / 1080 / 2 * 2, limit
	}
	if h <= limit {
		return w / 2 * 2, h / 2 * 2
	}
	return (w*limit/h + 1) / 2 * 2, limit
}

type Encoder struct {
	Accel         Accel
	Device        string
	HEVCVAAPI     bool
	VAAPITonemap  bool
	VulkanTonemap bool
}

type ProcessingDevice string

const (
	ProcessingCPU    ProcessingDevice = "cpu"
	ProcessingQSV    ProcessingDevice = "qsv"
	ProcessingVAAPI  ProcessingDevice = "vaapi"
	ProcessingVulkan ProcessingDevice = "vulkan"
)

type VideoPipeline struct {
	Decode       ProcessingDevice `json:"decode"`
	ToneMap      ProcessingDevice `json:"toneMap,omitempty"`
	BurnSubtitle ProcessingDevice `json:"burnSubtitle,omitempty"`
	Scale        ProcessingDevice `json:"scale"`
	Encode       ProcessingDevice `json:"encode"`

	hdrGPU   bool
	vaapiHDR bool
	hwFrames bool
	encoder  Accel
	filter   Accel
}

func gpuHDR(p Plan, src Source, enc Encoder) bool {
	return p.Tonemap && !p.BurnSubtitle && p.Rotation == 0 && src.Video != nil && src.Video.Codec == "hevc" &&
		enc.HEVCVAAPI && ((enc.VAAPITonemap && src.Video.HasMasteringDisplay) || enc.VulkanTonemap) &&
		(enc.Accel == AccelQSV || enc.Accel == AccelVAAPI)
}

// VideoPipeline is the single source of truth for both the FFmpeg arguments and the admin diagnostics.
func (enc Encoder) VideoPipeline(p Plan, src Source) *VideoPipeline {
	if src.Video == nil || p.CopyVideo {
		return nil
	}

	pipeline := &VideoPipeline{
		Decode:  ProcessingCPU,
		hdrGPU:  gpuHDR(p, src, enc),
		filter:  enc.Accel,
		encoder: enc.Accel,
	}
	pipeline.vaapiHDR = pipeline.hdrGPU && enc.VAAPITonemap && src.Video.HasMasteringDisplay
	// FFmpeg rotates the picture upright (autorotate) only for frames decoded on the CPU; on GPU frames it
	// would keep the rotation as metadata, which the players that asked for the transcode ignore.
	hwDecode := slices.Contains(hwDecodable, src.Video.Codec) && !p.BurnSubtitle && p.Rotation == 0

	switch {
	case pipeline.hdrGPU:
		pipeline.Decode = ProcessingVAAPI
	case enc.Accel == AccelQSV && hwDecode && src.Video.Codec != "hevc" && !p.Tonemap:
		pipeline.Decode = ProcessingQSV
	case enc.Accel == AccelVAAPI && hwDecode && !p.Tonemap:
		pipeline.Decode = ProcessingVAAPI
	}
	pipeline.hwFrames = pipeline.Decode != ProcessingCPU

	if p.Tonemap {
		pipeline.ToneMap = ProcessingCPU
		if pipeline.hdrGPU {
			pipeline.ToneMap = ProcessingVulkan
			if pipeline.vaapiHDR {
				pipeline.ToneMap = ProcessingVAAPI
			}
		}
	}
	if p.BurnSubtitle {
		pipeline.BurnSubtitle = ProcessingCPU
	}

	switch {
	case pipeline.hdrGPU:
		pipeline.Scale = pipeline.ToneMap
	case p.Tonemap:
		// Software tone mapping scales to the output size before processing HDR pixels.
		pipeline.Scale = ProcessingCPU
	default:
		switch enc.Accel {
		case AccelQSV:
			pipeline.Scale = ProcessingQSV
		case AccelVAAPI:
			pipeline.Scale = ProcessingVAAPI
		default:
			pipeline.Scale = ProcessingCPU
		}
	}

	switch enc.Accel {
	case AccelQSV:
		pipeline.Encode = ProcessingQSV
	case AccelVAAPI:
		pipeline.Encode = ProcessingVAAPI
	default:
		pipeline.Encode = ProcessingCPU
	}
	if pipeline.hdrGPU {
		pipeline.Encode = ProcessingVAAPI
		pipeline.encoder = AccelVAAPI
	}
	return pipeline
}

func (enc Encoder) VideoAccel(p Plan, src Source) Accel {
	if gpuHDR(p, src, enc) {
		return AccelVAAPI
	}
	return enc.Accel
}

// Args builds the ffmpeg command line writing an fMP4 HLS stream into outDir, starting at start seconds.
func Args(p Plan, src Source, start float64, enc Encoder, outDir string) []string {
	args := []string{"-hide_banner", "-loglevel", "error", "-nostdin", "-y"}

	transcode := src.Video != nil && !p.CopyVideo
	pipeline := enc.VideoPipeline(p, src)
	hdrGPU := pipeline != nil && pipeline.hdrGPU
	vaapiHDR := pipeline != nil && pipeline.vaapiHDR
	hwFrames := pipeline != nil && pipeline.hwFrames
	if transcode {
		switch {
		case hdrGPU:
			args = append(args, "-init_hw_device", "vaapi=va:"+enc.Device, "-filter_hw_device", "va")
			if !vaapiHDR {
				args = append(args, "-init_hw_device", "vulkan=vk@va")
			}
			args = append(args,
				"-hwaccel", "vaapi", "-hwaccel_device", "va", "-hwaccel_output_format", "vaapi")
		case pipeline.encoder == AccelQSV:
			args = append(args, "-init_hw_device", "vaapi=va:"+enc.Device, "-init_hw_device", "qsv=qs@va", "-filter_hw_device", "qs")
			// Never use the QSV HEVC decoder: it can corrupt pixels and timestamps on Intel drivers.
			if pipeline.Decode == ProcessingQSV {
				args = append(args, "-hwaccel", "qsv", "-hwaccel_output_format", "qsv")
			}
		case pipeline.encoder == AccelVAAPI:
			args = append(args, "-init_hw_device", "vaapi=va:"+enc.Device, "-filter_hw_device", "va")
			// VAAPI tone mapping needs mastering metadata; other HDR routes use the validated GPU path above.
			if pipeline.Decode == ProcessingVAAPI {
				args = append(args, "-hwaccel", "vaapi", "-hwaccel_device", "va", "-hwaccel_output_format", "vaapi")
			}
		}
	}

	nudge := 0.0
	if start > 0 {
		if p.CopyVideo || p.CopyAudio {
			nudge = copySeekNudge
		}
		args = append(args, "-ss", formatSeconds(start+nudge))
	}
	args = append(args, "-i", src.Path)

	if src.Video != nil {
		input := fmt.Sprintf("0:%d", src.Video.Index)
		switch {
		case p.CopyVideo:
			args = append(args, "-map", input, "-c:v", "copy")
			if src.Video.Codec == "hevc" && p.SegmentFormat != SegmentMPEGTS {
				// Safari only plays HEVC in fMP4 when tagged hvc1.
				args = append(args, "-tag:v", "hvc1")
			}
		case p.BurnSubtitle:
			graph := fmt.Sprintf("[%s][0:%d]overlay=eof_action=pass,%s[v]", input, src.Subtitle.Index, videoFilter(p, src.Video, pipeline.filter, false))
			args = append(args, "-filter_complex", graph, "-map", "[v]")
		case hdrGPU:
			args = append(args, "-map", input, "-vf", gpuHDRFilter(p, enc, vaapiHDR))
		default:
			filter := videoFilter(p, src.Video, pipeline.filter, hwFrames)
			if hwFrames && pipeline.filter == AccelQSV && src.Video.Codec == "hevc" {
				filter = "hwmap=derive_device=qsv,format=qsv," + filter
			}
			args = append(args, "-map", input, "-vf", filter)
		}
		if transcode {
			args = append(args, encoderArgs(pipeline.encoder, p.VideoBitrate)...)
			if hdrGPU {
				// The output is SDR; remove source HDR SEI after encoding rather than inserting a CPU
				// metadata filter between Vulkan and VAAPI frames.
				args = append(args, "-bsf:v", "filter_units=remove_types=6")
			}
			args = append(args, "-force_key_frames", fmt.Sprintf("expr:gte(t,n_forced*%d)", SegmentSeconds))
			if p.Tonemap {
				args = append(args, "-color_primaries", "bt709", "-color_trc", "bt709")
				if vaapiHDR {
					args = append(args, "-color_range", "tv")
				} else {
					args = append(args, "-colorspace", "bt709")
					args = append(args, "-color_range", "tv")
				}
			}
		}
	}

	if src.Audio != nil {
		args = append(args, "-map", fmt.Sprintf("0:%d", src.Audio.Index))
		switch codec := p.audioEncoder(); {
		case p.CopyAudio:
			args = append(args, "-c:a", "copy")
		case codec == "ac3" || codec == "eac3":
			args = append(args, "-c:a", codec, "-b:a", "640k", "-ac", strconv.Itoa(p.AudioChannels))
		case codec == "flac":
			args = append(args, "-c:a", codec, "-ac", strconv.Itoa(p.AudioChannels))
		default:
			bitrate := "192k"
			if p.AudioChannels > 2 {
				bitrate = "384k"
			}
			args = append(args, "-c:a", codec, "-b:a", bitrate, "-ac", strconv.Itoa(p.AudioChannels))
		}
	}

	args = append(args,
		"-sn", "-dn", "-map_chapters", "-1",
		"-max_muxing_queue_size", "4096",
		"-f", "hls",
		"-hls_time", strconv.Itoa(SegmentSeconds),
		"-hls_list_size", "0",
		"-hls_playlist_type", "event",
		"-hls_flags", "independent_segments+temp_file",
	)
	if p.SegmentFormat == SegmentMPEGTS {
		args = append(args, "-hls_segment_type", "mpegts", "-hls_segment_filename", filepath.Join(outDir, "seg_%05d.ts"))
	} else {
		args = append(args,
			"-hls_segment_type", "fmp4",
			"-hls_fmp4_init_filename", "init.mp4",
			// Without edit lists, each track's timestamps carry its real start. Otherwise ffmpeg rebases every
			// track to zero and relies on the edit list to restore the gap between them (the B-frame delay of the
			// video, plus any audio delay of the source). MSE and ExoPlayer ignore that edit list in fMP4, so the
			// sound played ahead of the picture.
			"-hls_segment_options", "use_editlist=0",
			"-hls_segment_filename", filepath.Join(outDir, "seg_%05d.m4s"),
		)
	}
	args = append(args, filepath.Join(outDir, "index.m3u8"))
	// Timestamps restart at zero after -ss, so these cues already match the stream clock. The stream starts
	// on the keyframe, before the nudged -ss, so the cues are shifted by the nudge.
	if src.TextSubtitle != nil {
		args = append(args, "-map", fmt.Sprintf("0:%d", src.TextSubtitle.Index), "-c:s", "webvtt", "-flush_packets", "1")
		if nudge > 0 {
			args = append(args, "-output_ts_offset", formatSeconds(nudge))
		}
		args = append(args, "-f", "webvtt", filepath.Join(outDir, LiveSubtitleFile))
	}
	return args
}

const LiveSubtitleFile = "subs.vtt"

// Software tone mapping: linearize, map with Hable, convert back to BT.709.
const hdrMetadataCleanup = "sidedata=mode=delete:type=MASTERING_DISPLAY_METADATA,sidedata=mode=delete:type=CONTENT_LIGHT_LEVEL," +
	"sidedata=mode=delete:type=DYNAMIC_HDR_PLUS,sidedata=mode=delete:type=DYNAMIC_HDR_VIVID," +
	"sidedata=mode=delete:type=DOVI_RPU_BUFFER,sidedata=mode=delete:type=DOVI_METADATA"

const cpuTonemap = "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv," + hdrMetadataCleanup

func gpuHDRFilter(p Plan, enc Encoder, vaapiHDR bool) string {
	if vaapiHDR {
		return fmt.Sprintf("tonemap_vaapi=format=nv12:matrix=bt709:primaries=bt709:transfer=bt709,"+
			"scale_vaapi=w=%d:h=%d:format=nv12:out_color_matrix=bt709:out_color_primaries=bt709:"+
			"out_color_transfer=bt709:out_range=tv", p.Width, p.Height)
	}
	filter := fmt.Sprintf("hwmap=derive_device=vulkan,libplacebo=w=%d:h=%d:format=nv12:"+
		"colorspace=bt709:color_primaries=bt709:color_trc=bt709:range=tv:tonemapping=hable,"+
		"hwmap=derive_device=vaapi,format=vaapi", p.Width, p.Height)
	return filter
}

// cpuTonemapAt downscales to the output size before tone mapping. The tone mapping works on float RGB, so
// running it on a 4K picture instead of 1080p costs four times as much and cannot keep up with playback.
func cpuTonemapAt(p Plan) string {
	return fmt.Sprintf("scale=%d:%d,%s", p.Width, p.Height, cpuTonemap)
}

// videoFilter scales, tone maps when needed and converts to 8-bit 4:2:0 on the device of the encoder.
// hwFrames tells whether decoded frames already live on the GPU.
func videoFilter(p Plan, v *scanner.Stream, accel Accel, hwFrames bool) string {
	size := fmt.Sprintf("w=%d:h=%d", p.Width, p.Height)
	var chain []string
	switch accel {
	case AccelQSV:
		if !hwFrames {
			upload := "nv12"
			if p.Tonemap {
				chain = append(chain, cpuTonemapAt(p))
			} else if is10Bit(v) {
				upload = "p010"
			}
			chain = append(chain, "format="+upload, "hwupload=extra_hw_frames=64")
		}
		chain = append(chain, "vpp_qsv="+size+":format=nv12")
	case AccelVAAPI:
		if !hwFrames {
			if p.Tonemap {
				chain = append(chain, cpuTonemapAt(p))
			}
			chain = append(chain, "format=nv12", "hwupload")
		}
		chain = append(chain, "scale_vaapi="+size+":format=nv12")
	default:
		if p.Tonemap {
			chain = append(chain, cpuTonemapAt(p))
		} else {
			chain = append(chain, fmt.Sprintf("scale=%d:%d", p.Width, p.Height))
		}
		chain = append(chain, "format=yuv420p")
	}
	return strings.Join(chain, ",")
}

// encoderArgs encodes at constant quality, or within bitrate (bits per second) when it is set.
func encoderArgs(accel Accel, bitrate int64) []string {
	rate := func(v int64) string { return strconv.FormatInt(v, 10) }
	switch accel {
	case AccelQSV:
		args := []string{"-c:v", "h264_qsv", "-preset", "veryfast"}
		if bitrate > 0 {
			args = append(args, "-b:v", rate(bitrate), "-maxrate", rate(bitrate), "-bufsize", rate(2*bitrate))
		} else {
			args = append(args, "-global_quality", "24")
		}
		return append(args, "-profile:v", "high", "-forced_idr", "1")
	case AccelVAAPI:
		args := []string{"-c:v", "h264_vaapi"}
		if bitrate > 0 {
			args = append(args, "-rc_mode", "VBR", "-b:v", rate(bitrate), "-maxrate", rate(bitrate), "-bufsize", rate(2*bitrate))
		} else {
			args = append(args, "-qp", "24")
		}
		return append(args, "-profile:v", "high")
	default:
		maxrate, bufsize := "12M", "24M"
		if bitrate > 0 {
			maxrate, bufsize = rate(bitrate), rate(2*bitrate)
		}
		return []string{"-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-maxrate", maxrate, "-bufsize", bufsize, "-profile:v", "high"}
	}
}

func formatSeconds(s float64) string {
	return strconv.FormatFloat(s, 'f', 3, 64)
}
