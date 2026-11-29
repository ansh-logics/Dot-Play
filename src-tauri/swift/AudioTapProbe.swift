// Spike: can dot-music hear its own YouTube playback through a Core Audio process tap
// (macOS 14.2+) and find beats in it? For src/audio_probe.rs.
//
// dot_audio_tap_probe(seconds) finds the WebKit process playing our audio, taps it for
// `seconds`, and returns a JSON report (freed with dot_alternates_free). Samples stay in memory
// for the analysis and are dropped afterwards: nothing is written to disk or sent anywhere.
// Every failure is reported as a field; nothing here force-unwraps.

import Accelerate
import AudioToolbox
import CoreAudio
import Darwin
import Foundation

private func probeReply(_ object: [String: Any]) -> UnsafeMutablePointer<CChar>? {
    let data = (try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys]))
        ?? Data("{\"ok\":false,\"notes\":[\"report could not be serialised\"]}".utf8)
    return strdup(String(decoding: data, as: UTF8.self))
}

/// 'nope' style four-character code for an OSStatus, when it is printable.
private func fourCC(_ status: OSStatus) -> String? {
    let value = UInt32(bitPattern: status)
    let bytes = [24, 16, 8, 0].map { UInt8((value >> UInt32($0)) & 0xFF) }
    guard bytes.allSatisfy({ $0 >= 32 && $0 < 127 }) else { return nil }
    return String(decoding: bytes, as: UTF8.self)
}

/// A finite Double for JSON (JSONSerialization rejects NaN and infinity).
private func finite(_ value: Double, digits: Double = 1_000_000) -> Any {
    value.isFinite ? (value * digits).rounded() / digits : NSNull()
}

private extension AudioProcess {
    var json: [String: Any] {
        [
            "objectId": Int(object),
            "pid": pid.map { Int($0) } ?? NSNull(),
            "bundleId": bundleID ?? NSNull(),
            "responsiblePid": responsible.map { Int($0) } ?? NSNull(),
            "runningOutput": runningOutput,
        ]
    }
}

/// Mono samples written by the IO block, read after the device stops.
private final class CaptureBuffer {
    let lock = NSLock()
    let capacity: Int
    let samples: UnsafeMutablePointer<Float>
    var count = 0
    var callbacks = 0
    var droppedFrames = 0
    var firstHostTime: UInt64 = 0
    var nonFloatBuffers = 0

    init(capacity: Int) {
        self.capacity = max(capacity, 1)
        samples = .allocate(capacity: self.capacity)
        samples.initialize(repeating: 0, count: self.capacity)
    }

    deinit { samples.deallocate() }

    /// Averages every channel of every buffer into mono. Works for interleaved (one buffer, N
    /// channels) and non-interleaved (N buffers, one channel each) float32 data.
    func append(_ list: UnsafePointer<AudioBufferList>, hostTime: UInt64, isFloat: Bool) {
        lock.lock()
        defer { lock.unlock() }
        callbacks += 1
        if firstHostTime == 0 { firstHostTime = hostTime }
        guard isFloat else { nonFloatBuffers += 1; return }
        let buffers = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: list))
        guard buffers.count > 0 else { return }
        var frames = Int.max
        for buffer in buffers {
            let channels = max(Int(buffer.mNumberChannels), 1)
            frames = min(frames, Int(buffer.mDataByteSize) / (MemoryLayout<Float>.size * channels))
        }
        guard frames > 0, frames != Int.max else { return }
        let room = capacity - count
        let take = min(frames, room)
        droppedFrames += frames - take
        guard take > 0 else { return }
        let out = samples + count
        var totalChannels = 0
        for buffer in buffers {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            let channels = max(Int(buffer.mNumberChannels), 1)
            totalChannels += channels
            for frame in 0..<take {
                var sum: Float = 0
                for channel in 0..<channels { sum += data[frame * channels + channel] }
                out[frame] += sum
            }
        }
        if totalChannels > 1 {
            var scale = 1 / Float(totalChannels)
            vDSP_vsmul(out, 1, &scale, out, 1, vDSP_Length(take))
        }
        count += take
    }
}

@_cdecl("dot_audio_tap_probe")
public func dot_audio_tap_probe(_ seconds: Int32) -> UnsafeMutablePointer<CChar>? {
    let duration = min(max(Int(seconds), 3), 30)
    var report: [String: Any] = [
        "ok": false,
        "macOS": ProcessInfo.processInfo.operatingSystemVersionString,
        "tapSupported": false,
        "ourPid": Int(getpid()),
        "totalProcessObjects": 0,
        "processes": [Any](),
        "target": NSNull(),
        "targetReason": NSNull(),
        "statuses": [String: Any](),
        "statusFourCC": [String: Any](),
        "capture": NSNull(),
        "analysis": NSNull(),
        "likelyPermissionDenied": false,
        "seconds": duration,
    ]
    var notes: [String] = []
    if #available(macOS 14.2, *) {
        report["tapSupported"] = true
        runProbe(seconds: duration, report: &report, notes: &notes)
    } else {
        notes.append("Process taps need macOS 14.2 or later.")
    }
    report["notes"] = notes
    return probeReply(report)
}

@available(macOS 14.2, *)
private func runProbe(seconds: Int, report: inout [String: Any], notes: inout [String]) {
    var statuses: [String: Any] = [:]
    var fourCCs: [String: Any] = [:]
    func record(_ name: String, _ status: OSStatus) {
        statuses[name] = Int(status)
        if status != noErr, let code = fourCC(status) { fourCCs[name] = code }
    }
    defer {
        report["statuses"] = statuses
        report["statusFourCC"] = fourCCs
    }

    // 1. Process discovery (helpers in AudioTapShared.swift).
    let ourPid = getpid()
    let (processes, listStatus) = listAudioProcesses()
    record("processObjectList", listStatus)
    report["totalProcessObjects"] = processes.count
    if !hasResponsibilityLookup {
        notes.append("responsibility_get_pid_responsible_for_pid is missing; responsiblePid is null.")
    }
    let ourResponsible = responsiblePid(for: ourPid)
    report["ourResponsiblePid"] = ourResponsible.map { Int($0) } ?? NSNull()
    let ours: (AudioProcess) -> Bool = { $0.isOurs(ourPid: ourPid, ourResponsible: ourResponsible) }
    let isWebKit: (AudioProcess) -> Bool = { $0.isWebKit }
    let related = processes.filter { isWebKit($0) || ours($0) || $0.pid == ourPid }
    report["processes"] = related.map(\.json)

    let target: AudioProcess
    if let found = related.first(where: { isWebKit($0) && ours($0) && $0.runningOutput }) {
        target = found
        report["targetReason"] = "our WebKit audio helper, running output"
    } else if let found = related.first(where: { isWebKit($0) && ours($0) }) {
        target = found
        report["targetReason"] = "our WebKit audio helper (not running output right now)"
        notes.append("Our WebKit audio helper is not running output at the moment: is a song audibly playing?")
    } else if let found = related.first(where: { ($0.bundleID?.contains("com.apple.WebKit.GPU") ?? false) && $0.runningOutput }) {
        target = found
        report["targetReason"] = "fallback: a com.apple.WebKit.GPU process running output (could belong to another app)"
        notes.append("Fell back to a WebKit GPU process that may belong to another app (e.g. Safari).")
    } else {
        notes.append("No audio process belongs to dot-music. Play a song and run again.")
        return
    }
    report["target"] = target.json

    // 2. Tap and private aggregate device.
    let (tapID, tapUUID, tapStatus) = createProcessTap(target.object, name: "dot-music beat probe")
    record("createProcessTap", tapStatus)
    guard tapStatus == noErr, tapID != kAudioObjectUnknown else {
        notes.append("AudioHardwareCreateProcessTap failed (\(tapStatus)).")
        if tapStatus == kAudioHardwareIllegalOperationError || tapStatus == kAudioDevicePermissionsError {
            report["likelyPermissionDenied"] = true
            notes.append("That status usually means System Audio Recording permission was refused.")
        }
        return
    }
    defer { record("destroyProcessTap", AudioHardwareDestroyProcessTap(tapID)) }

    let (format, sampleRate, isFloat, formatStatus) = tapFormat(tapID)
    record("tapFormat", formatStatus)
    if formatStatus != noErr || format.mSampleRate <= 0 {
        notes.append("Could not read the tap format; assuming 48 kHz float.")
    }
    if !isFloat { notes.append("Tap format is not float32; samples were not read.") }

    let (deviceID, aggregateStatus) = createTapAggregate(tapUUID: tapUUID, name: "dot-music beat probe")
    record("createAggregateDevice", aggregateStatus)
    guard aggregateStatus == noErr, deviceID != kAudioObjectUnknown else {
        notes.append("AudioHardwareCreateAggregateDevice failed (\(aggregateStatus)).")
        return
    }
    defer { record("destroyAggregateDevice", AudioHardwareDestroyAggregateDevice(deviceID)) }

    let buffer = CaptureBuffer(capacity: Int(sampleRate) * (seconds + 2))
    let queue = DispatchQueue(label: "dot-music.beat-probe")
    var procID: AudioDeviceIOProcID?
    let procStatus = AudioDeviceCreateIOProcIDWithBlock(&procID, deviceID, queue) { now, input, _, _, _ in
        buffer.append(input, hostTime: now.pointee.mHostTime, isFloat: isFloat)
    }
    record("createIOProc", procStatus)
    guard procStatus == noErr, let procID else {
        notes.append("AudioDeviceCreateIOProcIDWithBlock failed (\(procStatus)).")
        return
    }
    defer { record("destroyIOProc", AudioDeviceDestroyIOProcID(deviceID, procID)) }

    let startStatus = AudioDeviceStart(deviceID, procID)
    record("deviceStart", startStatus)
    if startStatus == noErr {
        Thread.sleep(forTimeInterval: TimeInterval(seconds))
        record("deviceStop", AudioDeviceStop(deviceID, procID))
    } else {
        notes.append("AudioDeviceStart failed (\(startStatus)).")
    }
    // Let a callback already on the queue finish before reading.
    queue.sync {}

    buffer.lock.lock()
    let frames = buffer.count
    let samples = Array(UnsafeBufferPointer(start: buffer.samples, count: frames))
    let callbacks = buffer.callbacks
    let dropped = buffer.droppedFrames
    let firstHostTime = buffer.firstHostTime
    buffer.lock.unlock()

    var peak: Float = 0
    var rms: Float = 0
    if frames > 0 {
        samples.withUnsafeBufferPointer { pointer in
            guard let base = pointer.baseAddress else { return }
            vDSP_maxmgv(base, 1, &peak, vDSP_Length(frames))
            vDSP_rmsqv(base, 1, &rms, vDSP_Length(frames))
        }
    }
    let silent = rms < 1e-4

    let latency = readUInt32(deviceID, kAudioDevicePropertyLatency, kAudioObjectPropertyScopeInput)
    let safety = readUInt32(deviceID, kAudioDevicePropertySafetyOffset, kAudioObjectPropertyScopeInput)
    let bufferFrames = readUInt32(deviceID, kAudioDevicePropertyBufferFrameSize)
    let latencyFrames = Double(latency ?? 0) + Double(safety ?? 0) + Double(bufferFrames ?? 0)

    report["capture"] = [
        "sampleRate": finite(sampleRate),
        "channels": Int(format.mChannelsPerFrame),
        "formatId": fourCC(OSStatus(bitPattern: format.mFormatID)) ?? String(format.mFormatID),
        "formatFlags": Int(format.mFormatFlags),
        "bitsPerChannel": Int(format.mBitsPerChannel),
        "interleaved": format.mFormatFlags & kAudioFormatFlagIsNonInterleaved == 0,
        "framesCaptured": frames,
        "framesDropped": dropped,
        "secondsCaptured": finite(Double(frames) / sampleRate, digits: 1000),
        "callbacks": callbacks,
        "firstCallbackHostTime": firstHostTime == 0 ? NSNull() : String(firstHostTime),
        "peak": finite(Double(peak)),
        "rms": finite(Double(rms), digits: 1e8),
        "silent": silent,
        "deviceLatencyFrames": latency.map { Int($0) } ?? NSNull(),
        "safetyOffsetFrames": safety.map { Int($0) } ?? NSNull(),
        "bufferFrameSize": bufferFrames.map { Int($0) } ?? NSNull(),
        "estimatedLatencyMs": finite(latencyFrames / sampleRate * 1000, digits: 100),
    ] as [String: Any]

    if callbacks == 0 {
        notes.append("The IO block never ran: the aggregate device delivered no audio.")
    }
    if silent {
        report["likelyPermissionDenied"] = true
        notes.append("The capture is silent. Most likely macOS denied System Audio Recording (taps then deliver zeros); allow dot-music in System Settings > Privacy & Security > Screen & System Audio Recording > System Audio Recording Only, and run again.")
        notes.append("A silent capture can also mean nothing was playing, or the song was paused or muted.")
    }

    // 3. Beat analysis (only worth doing on real audio).
    if !silent && frames > 0 {
        report["analysis"] = analyseBeats(samples, sampleRate: sampleRate)
        report["ok"] = true
    } else {
        report["ok"] = false
    }
}

/// Low-band spectral flux onsets and a median-interval BPM guess. Deliberately simple.
private func analyseBeats(_ samples: [Float], sampleRate: Double) -> [String: Any] {
    let window = 1024
    let hop = 512
    let half = window / 2
    guard samples.count >= window,
          let setup = vDSP_DFT_zrop_CreateSetup(nil, vDSP_Length(window), .FORWARD)
    else {
        return ["onsetCount": 0, "onsetTimes": [Any](), "bpmEstimate": NSNull(), "bpmConfidence": NSNull(),
                "error": "not enough audio or no FFT setup"]
    }
    defer { vDSP_DFT_DestroySetup(setup) }

    var hann = [Float](repeating: 0, count: window)
    vDSP_hann_window(&hann, vDSP_Length(window), Int32(vDSP_HANN_NORM))
    let maxBin = min(max(1, Int(150.0 * Double(window) / sampleRate)), half - 1)

    var frame = [Float](repeating: 0, count: window)
    var inReal = [Float](repeating: 0, count: half)
    var inImag = [Float](repeating: 0, count: half)
    var outReal = [Float](repeating: 0, count: half)
    var outImag = [Float](repeating: 0, count: half)

    var energy: [Float] = []
    var start = 0
    while start + window <= samples.count {
        samples.withUnsafeBufferPointer { source in
            guard let base = source.baseAddress else { return }
            vDSP_vmul(base + start, 1, hann, 1, &frame, 1, vDSP_Length(window))
        }
        // Pack even/odd samples into the split-complex input the real DFT expects.
        inReal.withUnsafeMutableBufferPointer { re in
            inImag.withUnsafeMutableBufferPointer { im in
                guard let reBase = re.baseAddress, let imBase = im.baseAddress else { return }
                var split = DSPSplitComplex(realp: reBase, imagp: imBase)
                frame.withUnsafeBytes { raw in
                    let complex = raw.bindMemory(to: DSPComplex.self)
                    if let complexBase = complex.baseAddress {
                        vDSP_ctoz(complexBase, 2, &split, 1, vDSP_Length(half))
                    }
                }
            }
        }
        vDSP_DFT_Execute(setup, inReal, inImag, &outReal, &outImag)
        // Bin 0 packs DC and Nyquist; skip it and sum bins 1...maxBin (up to ~150 Hz).
        var sum: Float = 0
        for bin in 1...maxBin {
            sum += (outReal[bin] * outReal[bin] + outImag[bin] * outImag[bin]).squareRoot()
        }
        energy.append(sum)
        start += hop
    }

    let hops = energy.count
    var flux = [Float](repeating: 0, count: hops)
    if hops > 1 {
        for i in 1..<hops { flux[i] = max(0, energy[i] - energy[i - 1]) }
    }
    let meanFlux = hops > 0 ? flux.reduce(0, +) / Float(hops) : 0
    let delta = 0.05 * meanFlux + 1e-6

    var threshold = [Float](repeating: 0, count: hops)
    for i in 0..<hops {
        let lo = max(0, i - 8)
        let hi = min(hops - 1, i + 8)
        let neighbourhood = flux[lo...hi].sorted()
        threshold[i] = neighbourhood[neighbourhood.count / 2] * 1.5 + delta
    }

    let hopSeconds = Double(hop) / sampleRate
    var onsets: [Double] = []
    if hops >= 3 {
        for i in 1..<(hops - 1) where flux[i] > threshold[i] && flux[i] >= flux[i - 1] && flux[i] > flux[i + 1] {
            let time = Double(i) * hopSeconds
            if let last = onsets.last, time - last < 0.1 { continue }
            onsets.append(time)
        }
    }

    var bpm: Any = NSNull()
    var confidence: Any = NSNull()
    var medianInterval: Any = NSNull()
    if onsets.count >= 8 {
        let intervals = zip(onsets.dropFirst(), onsets).map { $0 - $1 }
        let sorted = intervals.sorted()
        let median = sorted[sorted.count / 2]
        if median > 0 {
            var estimate = 60 / median
            while estimate < 70 { estimate *= 2 }
            while estimate > 180 { estimate /= 2 }
            let matching = intervals.filter { interval in
                [1.0, 2.0, 0.5].contains { multiple in abs(interval - median * multiple) <= 0.12 * median * multiple }
            }.count
            bpm = finite(estimate, digits: 10)
            confidence = finite(Double(matching) / Double(intervals.count), digits: 1000)
            medianInterval = finite(median, digits: 1000)
        }
    }

    return [
        "hopSize": hop,
        "windowSize": window,
        "lowBandMaxHz": finite(Double(maxBin) * sampleRate / Double(window), digits: 10),
        "hops": hops,
        "onsetCount": onsets.count,
        "onsetTimes": onsets.prefix(24).map { finite($0, digits: 1000) },
        "medianIntervalSeconds": medianInterval,
        "bpmEstimate": bpm,
        "bpmConfidence": confidence,
    ]
}
