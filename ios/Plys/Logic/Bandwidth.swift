import Foundation

// Bandwidth handling of the player, the same as the web player's (web/src/utils/bandwidth.ts) and the Android apps'.
// The user picks a limit, or lets the player adapt (auto): the throughput of the downloaded segments gives the
// available bandwidth, and when playback stalls on a stream heavier than it, the stream restarts within the
// detected bandwidth.

/// Limits offered, in bits per second; 0 plays the original quality.
let bandwidthLimits: [Int64] = [0, 20_000_000, 12_000_000, 8_000_000, 4_000_000, 2_000_000, 1_000_000]

/// Share of the detected bandwidth given to the stream, leaving room for its peaks.
let autoHeadroom = 0.75
/// A limit above this is no limit: the server copies such files anyway.
private let autoCeiling: Int64 = 60_000_000
/// Below this, the server would only keep its minimal picture.
private let autoFloor: Int64 = 500_000

/// What auto mode remembers on this device: the last detected bandwidth and the limit it settled on.
struct AutoBandwidth: Equatable {
    var estimate: Int64 = 0
    var limit: Int64 = 0
}

/// The limit fitting a detected bandwidth, 0 when it is high enough for any file.
func limitFor(_ estimate: Int64) -> Int64 {
    let limit = Int64((Double(estimate) * autoHeadroom / 100_000).rounded()) * 100_000
    if limit >= autoCeiling { return 0 }
    return max(limit, autoFloor)
}

/// The limit an auto session starts with. Without a stall on this device, none. Once limited, the limit follows the
/// bandwidth detected since, so it rises again when the connection gets better.
func autoStartLimit(_ state: AutoBandwidth) -> Int64 {
    guard state.limit > 0 else { return 0 }
    return state.estimate > 0 ? limitFor(Int64(max(Double(state.estimate), Double(state.limit) / autoHeadroom))) : state.limit
}

/// The limit sent to the server for a choice: nil is auto, 0 the original quality.
func maxBitrateFor(_ choice: Int64?, state: AutoBandwidth) -> Int64 {
    choice ?? autoStartLimit(state)
}

/// After a stall in auto mode: the new limit when the stream is heavier than the detected bandwidth, or nil when the
/// stall has another cause (slow transcoding, server) and lowering the quality would not help.
func limitAfterStall(estimate: Int64, streamBitrate: Int64, currentLimit: Int64) -> Int64? {
    guard estimate > 0, streamBitrate > 0, Double(estimate) < Double(streamBitrate) * 1.1 else { return nil }
    let limit = limitFor(estimate)
    if limit == 0 { return nil }
    // A stream already at the lowest limits cannot be helped either.
    if currentLimit > 0 && limit >= currentLimit { return nil }
    return limit
}

/// Throughput of the downloads, in bits per second. Like the web player, it keeps a fast and a slow average and
/// trusts the lower one, so a drop is seen at once and a single fast download does not hide it.
struct BandwidthMeter {
    private var fast = 0.0
    private var slow = 0.0
    private(set) var samples = 0

    /// Adds a measured throughput in bits per second.
    mutating func add(bitsPerSecond bps: Double) {
        guard bps > 0, bps.isFinite else { return }
        fast = samples > 0 ? 0.5 * fast + 0.5 * bps : bps
        slow = samples > 0 ? 0.85 * slow + 0.15 * bps : bps
        samples += 1
    }

    /// 0 until enough downloads were measured.
    var estimate: Int64 { samples >= 2 ? Int64(min(fast, slow)) : 0 }
}

/// Reads a stored choice; an unknown value falls back to auto.
func bandwidthChoice(_ stored: String?) -> Int64? {
    guard let stored, let value = Int64(stored), bandwidthLimits.contains(value) else { return nil }
    return value
}

/// The bandwidth choice and what auto mode learned, kept in this device's preferences.
struct BandwidthStore {
    var defaults: UserDefaults = .standard

    func choice() -> Int64? { bandwidthChoice(defaults.string(forKey: "bandwidth")) }

    func saveChoice(_ choice: Int64?) {
        defaults.set(choice.map(String.init) ?? "auto", forKey: "bandwidth")
    }

    func auto() -> AutoBandwidth {
        AutoBandwidth(estimate: max(0, Int64(defaults.integer(forKey: "bandwidth_estimate"))),
                      limit: max(0, Int64(defaults.integer(forKey: "bandwidth_auto_limit"))))
    }

    func saveAuto(_ state: AutoBandwidth) {
        defaults.set(Int(state.estimate), forKey: "bandwidth_estimate")
        defaults.set(Int(state.limit), forKey: "bandwidth_auto_limit")
    }
}
