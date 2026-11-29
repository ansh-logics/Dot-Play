// Core Audio helpers shared by AudioTapProbe.swift (the spike) and BeatTap.swift (the live
// beat engine): property reads, finding the WebKit helper that plays *our* audio, and building
// a process tap wrapped in a private aggregate device (macOS 14.2+).

import CoreAudio
import Darwin
import Foundation

func address(_ selector: AudioObjectPropertySelector,
             _ scope: AudioObjectPropertyScope = kAudioObjectPropertyScopeGlobal) -> AudioObjectPropertyAddress {
    AudioObjectPropertyAddress(mSelector: selector, mScope: scope, mElement: kAudioObjectPropertyElementMain)
}

func readUInt32(_ object: AudioObjectID, _ selector: AudioObjectPropertySelector,
                _ scope: AudioObjectPropertyScope = kAudioObjectPropertyScopeGlobal) -> UInt32? {
    var addr = address(selector, scope)
    var value: UInt32 = 0
    var size = UInt32(MemoryLayout<UInt32>.size)
    let status = AudioObjectGetPropertyData(object, &addr, 0, nil, &size, &value)
    return status == noErr ? value : nil
}

func readFloat64(_ object: AudioObjectID, _ selector: AudioObjectPropertySelector) -> Float64? {
    var addr = address(selector)
    var value: Float64 = 0
    var size = UInt32(MemoryLayout<Float64>.size)
    return AudioObjectGetPropertyData(object, &addr, 0, nil, &size, &value) == noErr ? value : nil
}

func readPID(_ object: AudioObjectID) -> pid_t? {
    var addr = address(kAudioProcessPropertyPID)
    var value: pid_t = 0
    var size = UInt32(MemoryLayout<pid_t>.size)
    return AudioObjectGetPropertyData(object, &addr, 0, nil, &size, &value) == noErr ? value : nil
}

func readString(_ object: AudioObjectID, _ selector: AudioObjectPropertySelector) -> String? {
    var addr = address(selector)
    var ref: Unmanaged<CFString>? = nil
    var size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
    let status = withUnsafeMutablePointer(to: &ref) { pointer in
        AudioObjectGetPropertyData(object, &addr, 0, nil, &size, pointer)
    }
    guard status == noErr, let ref else { return nil }
    return ref.takeRetainedValue() as String
}

func readObjectList(_ object: AudioObjectID, _ selector: AudioObjectPropertySelector) -> ([AudioObjectID], OSStatus) {
    var addr = address(selector)
    var size: UInt32 = 0
    var status = AudioObjectGetPropertyDataSize(object, &addr, 0, nil, &size)
    guard status == noErr else { return ([], status) }
    let count = Int(size) / MemoryLayout<AudioObjectID>.size
    guard count > 0 else { return ([], noErr) }
    var ids = [AudioObjectID](repeating: 0, count: count)
    status = ids.withUnsafeMutableBufferPointer { buffer in
        guard let base = buffer.baseAddress else { return kAudioHardwareUnspecifiedError }
        return AudioObjectGetPropertyData(object, &addr, 0, nil, &size, base)
    }
    guard status == noErr else { return ([], status) }
    return (Array(ids.prefix(Int(size) / MemoryLayout<AudioObjectID>.size)), noErr)
}

private typealias ResponsibleFn = @convention(c) (pid_t) -> pid_t

/// The private libquarantine/libsystem call that maps a helper (WebKit's GPU process) back to
/// the app it works for. Looked up at run time; nil when the symbol is missing.
private let responsibleFor: ResponsibleFn? = {
    // RTLD_DEFAULT is ((void *)-2).
    guard let symbol = dlsym(UnsafeMutableRawPointer(bitPattern: -2), "responsibility_get_pid_responsible_for_pid") else {
        return nil
    }
    return unsafeBitCast(symbol, to: ResponsibleFn.self)
}()

var hasResponsibilityLookup: Bool { responsibleFor != nil }

/// The process macOS holds responsible for `pid`, when the lookup exists.
func responsiblePid(for pid: pid_t) -> pid_t? {
    responsibleFor.map { $0(pid) }
}

struct AudioProcess {
    let object: AudioObjectID
    let pid: pid_t?
    let bundleID: String?
    let responsible: pid_t?
    let runningOutput: Bool

    var isWebKit: Bool { bundleID?.contains("WebKit") ?? false }

    /// A helper is ours when macOS holds us, or whoever is responsible for us, responsible for it:
    /// a release app is responsible for itself, but under `tauri dev` the app and its WebKit
    /// helpers all point at the launcher (the terminal), so both PIDs count.
    func isOurs(ourPid: pid_t, ourResponsible: pid_t?) -> Bool {
        guard let r = responsible else { return false }
        return r == ourPid || (ourResponsible != nil && r == ourResponsible)
    }
}

/// Every Core Audio process object, with its PID, bundle ID and responsible PID.
func listAudioProcesses() -> ([AudioProcess], OSStatus) {
    let (objects, status) = readObjectList(AudioObjectID(kAudioObjectSystemObject), kAudioHardwarePropertyProcessObjectList)
    let processes = objects.map { object in
        let pid = readPID(object)
        return AudioProcess(
            object: object,
            pid: pid,
            bundleID: readString(object, kAudioProcessPropertyBundleID),
            responsible: pid.flatMap { responsiblePid(for: $0) },
            runningOutput: (readUInt32(object, kAudioProcessPropertyIsRunningOutput) ?? 0) != 0
        )
    }
    return (processes, status)
}

/// A private, unmuted stereo-mixdown tap on one process. Returns the tap and its UUID.
@available(macOS 14.2, *)
func createProcessTap(_ process: AudioObjectID, name: String) -> (tap: AudioObjectID, uuid: String, status: OSStatus) {
    let description = CATapDescription(stereoMixdownOfProcesses: [process])
    description.muteBehavior = .unmuted
    description.isPrivate = true
    description.name = name
    var tapID = AudioObjectID(kAudioObjectUnknown)
    let status = AudioHardwareCreateProcessTap(description, &tapID)
    return (tapID, description.uuid.uuidString, status)
}

/// The tap's sample rate (48 kHz when unreadable) and whether it delivers float32.
@available(macOS 14.2, *)
func tapFormat(_ tap: AudioObjectID) -> (format: AudioStreamBasicDescription, sampleRate: Double, isFloat: Bool, status: OSStatus) {
    var format = AudioStreamBasicDescription()
    var addr = address(kAudioTapPropertyFormat)
    var size = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
    let status = AudioObjectGetPropertyData(tap, &addr, 0, nil, &size, &format)
    let sampleRate = status == noErr && format.mSampleRate > 0 ? format.mSampleRate : 48_000
    let isFloat = status != noErr
        || (format.mFormatID == kAudioFormatLinearPCM && format.mFormatFlags & kAudioFormatFlagIsFloat != 0 && format.mBitsPerChannel == 32)
    return (format, sampleRate, isFloat, status)
}

/// A private aggregate device whose only input is the tap, started with the device.
@available(macOS 14.2, *)
func createTapAggregate(tapUUID: String, name: String) -> (device: AudioObjectID, status: OSStatus) {
    let description: [String: Any] = [
        kAudioAggregateDeviceNameKey: name,
        kAudioAggregateDeviceUIDKey: UUID().uuidString,
        kAudioAggregateDeviceIsPrivateKey: true,
        kAudioAggregateDeviceIsStackedKey: false,
        kAudioAggregateDeviceTapAutoStartKey: true,
        kAudioAggregateDeviceSubDeviceListKey: [Any](),
        kAudioAggregateDeviceTapListKey: [
            [kAudioSubTapDriftCompensationKey: true, kAudioSubTapUIDKey: tapUUID],
        ],
    ]
    var deviceID = AudioObjectID(kAudioObjectUnknown)
    let status = AudioHardwareCreateAggregateDevice(description as CFDictionary, &deviceID)
    return (deviceID, status)
}
