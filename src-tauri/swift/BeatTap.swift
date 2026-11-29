// Live beat sync (macOS 14.2+): a long-running process tap on our own WebKit audio helper,
// for src/beat_engine.rs.
//
// The IO block only mixes the tapped audio to mono and copies it into a fixed ring buffer. A
// serial analysis queue cuts it into 512-sample hops, measures four band levels with an FFT
// and hands each hop to Rust. Raw audio never leaves this file and is never stored or sent.

import Accelerate
import AudioToolbox
import CoreAudio
import Darwin
import Foundation

/// (ctx, hopTime, bass, mid, high, punch, outputLatencySeconds, sampleRate)
public typealias BeatHopCallback = @convention(c) (UnsafeMutableRawPointer?, Double, Float, Float, Float, Float, Double, Double) -> Void

private let hopSize = 512
private let windowSize = 2048
/// No new frames for this long means the tap went quiet: rebuild it. Also the retry interval.
private let retargetAfter = 3.0

private let timebase: mach_timebase_info_data_t = {
    var info = mach_timebase_info_data_t()
    mach_timebase_info(&info)
    return info
}()

/// Host time (mach_absolute_time units) in seconds.
private func hostSeconds(_ ticks: UInt64) -> Double {
    Double(ticks) * Double(timebase.numer) / Double(timebase.denom) / 1e9
}

/// Now, on the same clock as each hop's time.
@_cdecl("dot_beat_now")
public func dot_beat_now() -> Double {
    hostSeconds(mach_absolute_time())
}

/// Mono samples from the IO block, waiting for the analysis queue. Fixed size, so writing never
/// allocates; an unfair lock guards it and is only held for short copies.
private final class MonoRing {
    let capacity = 1 << 14
    private let samples: UnsafeMutablePointer<Float>
    private let lock: os_unfair_lock_t
    /// Samples ever written, and the sample index and host time of the newest IO block.
    private var written = 0
    private var anchorSample = 0
    private var anchorHost: UInt64 = 0

    init() {
        samples = .allocate(capacity: capacity)
        samples.initialize(repeating: 0, count: capacity)
        lock = .allocate(capacity: 1)
        lock.initialize(to: os_unfair_lock())
    }

    deinit {
        samples.deallocate()
        lock.deallocate()
    }

    /// From the IO block: averages every channel of every buffer into mono. Works for interleaved
    /// (one buffer, N channels) and non-interleaved (N buffers, one channel each) float32 data.
    func write(_ list: UnsafePointer<AudioBufferList>, hostTime: UInt64) {
        let buffers = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: list))
        var frames = Int.max
        var totalChannels = 0
        for buffer in buffers where buffer.mData != nil {
            let channels = max(Int(buffer.mNumberChannels), 1)
            frames = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * channels))
            totalChannels += channels
        }
        guard totalChannels > 0, frames > 0 else { return }
        frames = min(frames, capacity)
        let mask = capacity - 1
        let scale = 1 / Float(totalChannels)

        os_unfair_lock_lock(lock)
        defer { os_unfair_lock_unlock(lock) }
        anchorSample = written
        anchorHost = hostTime
        for frame in 0..<frames { samples[(written + frame) & mask] = 0 }
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let channels = max(Int(buffer.mNumberChannels), 1)
            for frame in 0..<frames {
                var sum: Float = 0
                for channel in 0..<channels { sum += data[frame * channels + channel] }
                samples[(written + frame) & mask] += sum * scale
            }
        }
        written += frames
    }

    func position() -> (written: Int, anchorSample: Int, anchorHost: UInt64) {
        os_unfair_lock_lock(lock)
        defer { os_unfair_lock_unlock(lock) }
        return (written, anchorSample, anchorHost)
    }

    /// Copies the `count` samples that end at sample index `end`; false if they aren't here
    /// (yet, or any more).
    func copy(end: Int, count: Int, into out: UnsafeMutablePointer<Float>) -> Bool {
        os_unfair_lock_lock(lock)
        defer { os_unfair_lock_unlock(lock) }
        let start = end - count
        guard start >= 0, end <= written, start >= written - capacity else { return false }
        let mask = capacity - 1
        for i in 0..<count { out[i] = samples[(start + i) & mask] }
        return true
    }

    /// Only while no IO block can run.
    func reset() {
        os_unfair_lock_lock(lock)
        defer { os_unfair_lock_unlock(lock) }
        written = 0
        anchorSample = 0
        anchorHost = 0
    }
}

/// Default output device latency + safety offset + buffer, in seconds (0 when unreadable).
private func readOutputLatency() -> Double {
    guard let device = readUInt32(AudioObjectID(kAudioObjectSystemObject), kAudioHardwarePropertyDefaultOutputDevice),
          device != kAudioObjectUnknown,
          let rate = readFloat64(device, kAudioDevicePropertyNominalSampleRate), rate > 0
    else { return 0 }
    let frames = Double(readUInt32(device, kAudioDevicePropertyLatency, kAudioObjectPropertyScopeOutput) ?? 0)
        + Double(readUInt32(device, kAudioDevicePropertySafetyOffset, kAudioObjectPropertyScopeOutput) ?? 0)
        + Double(readUInt32(device, kAudioDevicePropertyBufferFrameSize) ?? 0)
    return frames / rate
}

/// One running session. Everything except the IO block runs on the analysis queue.
@available(macOS 14.2, *)
private final class BeatTapEngine {
    private let ctx: UnsafeMutableRawPointer?
    private let callback: BeatHopCallback
    private let ring = MonoRing()
    private let ioQueue = DispatchQueue(label: "dot-music.beat-tap.io", qos: .userInteractive)
    private var timer: DispatchSourceTimer?

    // The current tap; unknown/nil while detached.
    private var tapID = AudioObjectID(kAudioObjectUnknown)
    private var deviceID = AudioObjectID(kAudioObjectUnknown)
    private var procID: AudioDeviceIOProcID?
    /// PID of the WebKit helper being tapped.
    private var targetPid: pid_t?
    private var sampleRate = 48_000.0
    /// FFT bins of the bass, mid, high and punch bands at the current sample rate.
    private var bands: [Range<Int>] = []

    // Analysis buffers, allocated once.
    private let fft: vDSP_DFT_Setup
    private let window: [Float]
    private let windowSum: Float
    private var frame = [Float](repeating: 0, count: windowSize)
    private var windowed = [Float](repeating: 0, count: windowSize)
    private var inReal = [Float](repeating: 0, count: windowSize / 2)
    private var inImag = [Float](repeating: 0, count: windowSize / 2)
    private var outReal = [Float](repeating: 0, count: windowSize / 2)
    private var outImag = [Float](repeating: 0, count: windowSize / 2)

    /// Sample index where the next hop's window ends.
    private var nextHopEnd = windowSize
    private var lastWritten = 0
    /// When samples last arrived (or the tap was built), and when we last tried to build one.
    private var lastProgress = 0.0
    private var lastAttempt = 0.0
    private var outputLatency = 0.0
    private var lastLatencyRead = -Double.infinity

    init?(ctx: UnsafeMutableRawPointer?, callback: BeatHopCallback) {
        guard let fft = vDSP_DFT_zrop_CreateSetup(nil, vDSP_Length(windowSize), .FORWARD) else { return nil }
        self.ctx = ctx
        self.callback = callback
        self.fft = fft
        var hann = [Float](repeating: 0, count: windowSize)
        vDSP_hann_window(&hann, vDSP_Length(windowSize), Int32(vDSP_HANN_DENORM))
        var sum: Float = 0
        vDSP_sve(hann, 1, &sum, vDSP_Length(windowSize))
        window = hann
        windowSum = sum
    }

    deinit { vDSP_DFT_DestroySetup(fft) }

    /// Finds our WebKit audio helper and taps it. 0, or a code from dot_beat_tap_start.
    /// On failure the caller tears down whatever was built (detach).
    /// Our own WebKit audio helpers, as Core Audio sees them now.
    private func ourHelpers() -> [AudioProcess] {
        let ourPid = getpid()
        let ourResponsible = responsiblePid(for: ourPid)
        return listAudioProcesses().0.filter { $0.isWebKit && $0.isOurs(ourPid: ourPid, ourResponsible: ourResponsible) }
    }

    func attach() -> Int32 {
        let ours = ourHelpers()
        // Only ever our own helper: no fallback to another app's.
        guard let target = ours.first(where: { $0.runningOutput }) ?? ours.first else { return -2 }
        targetPid = target.pid

        let (tap, tapUUID, tapStatus) = createProcessTap(target.object, name: "dot-music beat sync")
        guard tapStatus == noErr, tap != kAudioObjectUnknown else { return -3 }
        tapID = tap
        let format = tapFormat(tap)
        guard format.isFloat else { return -3 }
        sampleRate = format.sampleRate

        let (device, deviceStatus) = createTapAggregate(tapUUID: tapUUID, name: "dot-music beat sync")
        guard deviceStatus == noErr, device != kAudioObjectUnknown else { return -4 }
        deviceID = device

        let ring = self.ring
        var proc: AudioDeviceIOProcID?
        let procStatus = AudioDeviceCreateIOProcIDWithBlock(&proc, device, ioQueue) { now, input, inputTime, _, _ in
            // Realtime path: copy into the ring and nothing else.
            let valid = inputTime.pointee.mFlags.contains(.hostTimeValid)
            ring.write(input, hostTime: valid ? inputTime.pointee.mHostTime : now.pointee.mHostTime)
        }
        guard procStatus == noErr, let proc else { return -4 }
        procID = proc
        guard AudioDeviceStart(device, proc) == noErr else { return -4 }

        bands = [(40.0, 120.0), (120.0, 2000.0), (2000.0, 8000.0), (120.0, 250.0)].map { binRange($0.0, $0.1) }
        nextHopEnd = windowSize
        lastWritten = 0
        lastProgress = dot_beat_now()
        return 0
    }

    /// Stops and destroys the IO block, aggregate device and tap. Safe to call twice.
    func detach() {
        if let procID {
            _ = AudioDeviceStop(deviceID, procID)
            _ = AudioDeviceDestroyIOProcID(deviceID, procID)
        }
        procID = nil
        if deviceID != kAudioObjectUnknown { _ = AudioHardwareDestroyAggregateDevice(deviceID) }
        deviceID = AudioObjectID(kAudioObjectUnknown)
        if tapID != kAudioObjectUnknown { _ = AudioHardwareDestroyProcessTap(tapID) }
        tapID = AudioObjectID(kAudioObjectUnknown)
        // Let an IO block already queued finish before the ring is reused.
        ioQueue.sync {}
        ring.reset()
    }

    func startTimer(on queue: DispatchQueue) {
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: .milliseconds(5), leeway: .milliseconds(1))
        timer.setEventHandler { [weak self] in self?.tick() }
        timer.resume()
        self.timer = timer
    }

    func shutdown() {
        timer?.cancel()
        timer = nil
        detach()
    }

    /// Bins whose centre frequency is in lo..<hi Hz (at least one; bin 0 packs DC and Nyquist).
    private func binRange(_ lo: Double, _ hi: Double) -> Range<Int> {
        let perHz = Double(windowSize) / sampleRate
        let half = windowSize / 2
        let first = min(max(1, Int((lo * perHz).rounded(.up))), half - 1)
        let end = min(max(first + 1, Int((hi * perHz).rounded(.up))), half)
        return first..<end
    }

    private func tick() {
        let now = dot_beat_now()
        if now - lastLatencyRead >= 2 {
            outputLatency = readOutputLatency()
            lastLatencyRead = now
        }
        guard procID != nil else {
            // Detached: look for our audio again every few seconds.
            if now - lastAttempt >= retargetAfter {
                lastAttempt = now
                if attach() != 0 { detach() }
            }
            return
        }
        let position = ring.position()
        if position.written != lastWritten {
            lastWritten = position.written
            lastProgress = now
        } else if now - lastProgress >= retargetAfter {
            // Nothing for a while. If our helper is still there and no other one of ours is playing,
            // the song is just paused: keep the tap. Otherwise WebKit replaced its helper: rebuild.
            let ours = ourHelpers()
            let stillThere = ours.contains { $0.pid == targetPid }
            let otherPlaying = ours.contains { $0.pid != targetPid && $0.runningOutput }
            lastProgress = now
            if !stillThere || otherPlaying {
                detach()
                lastAttempt = now
                if attach() != 0 { detach() }
                return
            }
        }
        analyse(position)
    }

    /// Runs every complete hop and hands it to Rust.
    private func analyse(_ position: (written: Int, anchorSample: Int, anchorHost: UInt64)) {
        // Fell behind the ring (the Mac slept, say): skip to the newest audio.
        if nextHopEnd - windowSize < position.written - ring.capacity {
            nextHopEnd = position.written
        }
        while nextHopEnd <= position.written {
            let end = nextHopEnd
            let copied = frame.withUnsafeMutableBufferPointer { buffer in
                buffer.baseAddress.map { ring.copy(end: end, count: windowSize, into: $0) } ?? false
            }
            guard copied else {
                nextHopEnd = max(windowSize, ring.position().written)
                return
            }
            let (bass, mid, high, punch) = bandLevels()
            // A hop's time is its window's centre, where the Hann window weighs the audio most.
            let centre = end - windowSize / 2
            let time = hostSeconds(position.anchorHost) + Double(centre - position.anchorSample) / sampleRate
            callback(ctx, time, bass, mid, high, punch, outputLatency, sampleRate)
            nextHopEnd += hopSize
        }
    }

    /// RMS-like amplitude per band: about 1.0 for a full-scale sine, roughly 0..1 for music.
    private func bandLevels() -> (Float, Float, Float, Float) {
        let half = windowSize / 2
        vDSP_vmul(frame, 1, window, 1, &windowed, 1, vDSP_Length(windowSize))
        // Pack even/odd samples into the split-complex input the real DFT expects.
        inReal.withUnsafeMutableBufferPointer { re in
            inImag.withUnsafeMutableBufferPointer { im in
                guard let reBase = re.baseAddress, let imBase = im.baseAddress else { return }
                var split = DSPSplitComplex(realp: reBase, imagp: imBase)
                windowed.withUnsafeBytes { raw in
                    if let complex = raw.bindMemory(to: DSPComplex.self).baseAddress {
                        vDSP_ctoz(complex, 2, &split, 1, vDSP_Length(half))
                    }
                }
            }
        }
        vDSP_DFT_Execute(fft, inReal, inImag, &outReal, &outImag)
        // vDSP's real DFT is twice the textbook one, so sqrt(mean |X|^2) * 2 / windowSum
        // becomes sqrt(mean |out|^2) / windowSum.
        let level = { (bins: Range<Int>) -> Float in
            var power: Float = 0
            for bin in bins { power += self.outReal[bin] * self.outReal[bin] + self.outImag[bin] * self.outImag[bin] }
            return (power / Float(bins.count)).squareRoot() / self.windowSum
        }
        guard bands.count == 4 else { return (0, 0, 0, 0) }
        return (level(bands[0]), level(bands[1]), level(bands[2]), level(bands[3]))
    }
}

/// Whether this Mac can tap a process (macOS 14.2+).
@_cdecl("dot_beat_tap_supported")
public func dot_beat_tap_supported() -> Bool {
    if #available(macOS 14.2, *) { return true }
    return false
}

/// The running session (a BeatTapEngine); only touched on `beatQueue`.
private var running: AnyObject?
private let beatQueue = DispatchQueue(label: "dot-music.beat-tap.analysis", qos: .userInteractive)

/// Starts tapping our own playback. 0 on success; -1 macOS older than 14.2, -2 no audio process
/// of ours, -3 tap creation failed, -4 aggregate device or IO block failed, -5 already running.
/// `cb` is called on the analysis queue once per hop; it must not call dot_beat_tap_stop.
@_cdecl("dot_beat_tap_start")
public func dot_beat_tap_start(_ ctx: UnsafeMutableRawPointer?, _ cb: BeatHopCallback) -> Int32 {
    guard #available(macOS 14.2, *) else { return -1 }
    return beatQueue.sync {
        if running != nil { return -5 }
        guard let engine = BeatTapEngine(ctx: ctx, callback: cb) else { return -4 }
        let code = engine.attach()
        guard code == 0 else {
            engine.detach()
            return code
        }
        engine.startTimer(on: beatQueue)
        running = engine
        return 0
    }
}

/// Stops and tears everything down. Does nothing when not running. No callback runs after it returns.
@_cdecl("dot_beat_tap_stop")
public func dot_beat_tap_stop() {
    guard #available(macOS 14.2, *) else { return }
    beatQueue.sync {
        (running as? BeatTapEngine)?.shutdown()
        running = nil
    }
}
