import { useEffect, useSyncExternalStore } from "react"
import { convertFileSrc, invoke } from "@tauri-apps/api/core"
import { listen, type UnlistenFn } from "@tauri-apps/api/event"
import { isTauriEnvironment, type SearchResult } from "./search"
import { chosenSaveDir, getDownloadFolder, readDownloadSettings } from "./downloadSettings"

export type QualityTier = "standard" | "lossless" | "hi_res_lossless"

export interface TrackRef {
  id: string
  title: string
  artist: string
  album?: string | null
  durationMs?: number | null
  isrc?: string | null
  directUrl?: string | null
}

export type DownloadError =
  | { kind: "not_found" }
  | { kind: "quality_unavailable" }
  | { kind: "rate_limited"; message?: { retry_after_secs?: number | null } }
  | { kind: "auth_required" }
  | { kind: "timeout" }
  | { kind: "network"; message: string }
  | { kind: "io"; message: string }
  | { kind: "verification"; message: string }
  | { kind: "invalid_input"; message: string }
  | { kind: "cancelled" }

export interface AudioHeaderInfo {
  container: string
  sampleRate: number
  bitDepth: number
  channels: number
  totalSamples: number | null
  detectedTier: QualityTier
}

export interface VerificationResult {
  valid: boolean
  meetsTargetQuality: boolean
  header: AudioHeaderInfo | null
  reason: string | null
}

export type DownloadStatus =
  | { state: "queued" }
  | { state: "resolving" }
  | { state: "downloading"; bytes_received: number; total_bytes: number | null }
  | { state: "verifying" }
  | { state: "completed"; file_path: string; verification: VerificationResult }
  | { state: "failed"; error: DownloadError }
  | { state: "cancelled" }

export interface DownloadJob {
  jobId: string
  track: TrackRef
  targetQuality: QualityTier
  providerId: string | null
  status: DownloadStatus
}

export interface DownloadedTrack {
  trackId: string
  title: string
  artist: string
  album: string | null
  durationMs: number | null
  providerId: string
  filePath: string
  quality: QualityTier
  sampleRate: number | null
  bitDepth: number | null
  fileBytes: number
  verified: boolean
  downloadedAtUnix: number
}

export interface ProviderInfo {
  id: string
  displayName: string
  supportedQualities: QualityTier[]
}

export interface YtDlpStatus {
  installed: boolean
  path: string | null
  managed: boolean
}

export async function getYtDlpStatus(): Promise<YtDlpStatus> {
  if (!isTauriEnvironment()) return { installed: false, path: null, managed: false }
  try {
    return await invoke<YtDlpStatus>("downloads_yt_dlp_status")
  } catch {
    return { installed: false, path: null, managed: false }
  }
}

export async function installYtDlp(): Promise<YtDlpStatus> {
  return await invoke<YtDlpStatus>("downloads_install_yt_dlp")
}

export async function removeYtDlp(): Promise<YtDlpStatus> {
  return await invoke<YtDlpStatus>("downloads_remove_yt_dlp")
}

export interface QueueSnapshot {
  maxConcurrency: number
  jobs: DownloadJob[]
}

export interface TrackDownloadState {
  phase: "idle" | "active" | "completed" | "failed"
  jobId?: string
  progress?: number | null
  filePath?: string
  sampleRate?: number | null
  bitDepth?: number | null
  qualityTier?: QualityTier
  verified?: boolean
  errorMessage?: string
}

export interface DownloadsSnapshot {
  jobs: DownloadJob[]
  offline: DownloadedTrack[]
  providers: ProviderInfo[]
  maxConcurrency: number
  loading: boolean
}

const IDLE_STATE: TrackDownloadState = { phase: "idle" }
const PROGRESS_EVENT = "downloads://progress"

const STATUS_RANK: Record<DownloadStatus["state"], number> = {
  queued: 0,
  resolving: 1,
  downloading: 2,
  verifying: 3,
  completed: 4,
  failed: 4,
  cancelled: 4,
}

const states = new Map<string, TrackDownloadState>()
const jobsById = new Map<string, DownloadJob>()
let jobOrder: string[] = []
let offlineList: DownloadedTrack[] = []
let providerList: ProviderInfo[] = []
let maxConcurrency = 2
let isLoading = false
let snapshotCache: DownloadsSnapshot = {
  jobs: [],
  offline: [],
  providers: [],
  maxConcurrency: 2,
  loading: false,
}

const listeners = new Set<() => void>()
/** Told once when a job finishes (cover and lyrics are saved then). */
const completedListeners = new Set<(job: DownloadJob) => void>()
/** Told when a downloaded song is deleted (its cover and lyrics go too). */
const removedListeners = new Set<(entry: DownloadedTrack) => void>()
/** Saved cover files by track id (set by the cover-and-lyrics saver). */
const localCovers = new Map<string, string>()
/** Failed jobs the user dismissed from the Downloads page; kept hidden on later refreshes. */
const dismissedJobs = new Set<string>()
let initialized = false
let initializing: Promise<void> | null = null
let unlistenProgress: UnlistenFn | null = null
let savedConcurrencyApplied = false

function rebuildSnapshot() {
  const jobs = jobOrder
    .map((id) => jobsById.get(id))
    .filter((job): job is DownloadJob => job !== undefined)
    .reverse()
  snapshotCache = {
    jobs,
    offline: offlineList,
    providers: providerList,
    maxConcurrency,
    loading: isLoading,
  }
}

const notify = () => {
  rebuildSnapshot()
  listeners.forEach((fn) => fn())
}

const subscribe = (fn: () => void) => {
  listeners.add(fn)
  return () => listeners.delete(fn)
}

export function trackToDownloadRef(track: SearchResult): TrackRef {
  return {
    id: track.videoId,
    title: track.title,
    artist: track.artist,
  }
}

export function formatDownloadError(error: DownloadError): string {
  switch (error.kind) {
    case "not_found":
      return "No download source available for this track"
    case "quality_unavailable":
      return "Hi-Res quality isn't available from your providers"
    case "rate_limited":
      return "Provider rate limited. Try again shortly"
    case "auth_required":
      return "Provider sign-in required"
    case "timeout":
      return "Download timed out"
    case "network":
      return `Network error: ${error.message}`
    case "io":
      return `File error: ${error.message}`
    case "verification":
      return `Verification failed: ${error.message}`
    case "invalid_input":
      return error.message
    case "cancelled":
      return "Download cancelled"
  }
}

export function formatQualityLabel(sampleRate?: number | null, bitDepth?: number | null): string | null {
  if (!sampleRate || !bitDepth) return null
  const khz = Number.isInteger(sampleRate / 1000) ? `${sampleRate / 1000}` : `${(sampleRate / 1000).toFixed(1)}`
  return `${bitDepth}-bit / ${khz} kHz`
}

export function formatTierLabel(tier: QualityTier): string {
  switch (tier) {
    case "hi_res_lossless":
      return "Hi-Res Lossless"
    case "lossless":
      return "Lossless"
    case "standard":
      return "Standard"
  }
}

export function providerDisplayName(
  providerId: string | null | undefined,
  providers: ProviderInfo[],
): string | null {
  if (!providerId) return null
  const found = providers.find((p) => p.id === providerId)
  if (found) return found.displayName
  return providerId
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B"
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

export function formatHeaderDuration(header: AudioHeaderInfo | null): string | null {
  if (!header || !header.totalSamples || header.sampleRate <= 0) return null
  const totalSeconds = Math.floor(header.totalSamples / header.sampleRate)
  const mins = Math.floor(totalSeconds / 60)
  const secs = totalSeconds % 60
  return `${mins}:${String(secs).padStart(2, "0")}`
}

function setTrackState(trackId: string, next: TrackDownloadState) {
  states.set(trackId, next)
}

function applyOfflineTrack(entry: DownloadedTrack) {
  setTrackState(entry.trackId, {
    phase: "completed",
    filePath: entry.filePath,
    sampleRate: entry.sampleRate,
    bitDepth: entry.bitDepth,
    qualityTier: entry.quality,
    verified: entry.verified,
  })
}

function statusToTrackState(job: DownloadJob): TrackDownloadState {
  const { status } = job
  switch (status.state) {
    case "queued":
    case "resolving":
    case "verifying":
      return { phase: "active", jobId: job.jobId, progress: null }
    case "downloading": {
      const progress =
        status.total_bytes && status.total_bytes > 0
          ? Math.min(1, Math.max(0, status.bytes_received / status.total_bytes))
          : null
      return { phase: "active", jobId: job.jobId, progress }
    }
    case "completed": {
      const header = status.verification.header
      return {
        phase: "completed",
        jobId: job.jobId,
        filePath: status.file_path,
        sampleRate: header?.sampleRate ?? null,
        bitDepth: header?.bitDepth ?? null,
        qualityTier: header?.detectedTier,
        verified: status.verification.valid && status.verification.meetsTargetQuality,
      }
    }
    case "failed":
      return {
        phase: "failed",
        jobId: job.jobId,
        errorMessage: formatDownloadError(status.error),
      }
    case "cancelled":
      return IDLE_STATE
  }
}

/**
 * Applies a job update monotonically per `jobId`.
 * Prevents a stale `queued` return value from `invoke("downloads_enqueue")`
 * from overwriting a newer `resolving`/`downloading`/`failed`/`completed` event
 * that arrived over `downloads://progress` first.
 */
export function applyJobUpdate(job: DownloadJob): boolean {
  const trackId = job.track.id
  if (!trackId || dismissedJobs.has(job.jobId)) return false

  const existing = jobsById.get(job.jobId)
  if (existing) {
    const prevRank = STATUS_RANK[existing.status.state]
    const nextRank = STATUS_RANK[job.status.state]
    if (nextRank < prevRank) return false
    if (
      existing.status.state === "downloading" &&
      job.status.state === "downloading" &&
      job.status.bytes_received < existing.status.bytes_received
    ) {
      return false
    }
  } else {
    jobOrder.push(job.jobId)
  }

  const justCompleted = job.status.state === "completed" && existing?.status.state !== "completed"
  // A finished, failed or cancelled song no longer needs resuming after a restart.
  if (job.status.state === "completed" || job.status.state === "failed" || job.status.state === "cancelled") {
    forgetPending(trackId)
  }
  jobsById.set(job.jobId, job)
  setTrackState(trackId, statusToTrackState(job))
  notify()
  if (justCompleted) completedListeners.forEach((fn) => fn(job))

  if (job.status.state === "completed" && isTauriEnvironment()) {
    void refreshOfflineIndex()
  }
  return true
}

async function refreshOfflineIndex() {
  if (!isTauriEnvironment()) return
  try {
    const offline = await invoke<DownloadedTrack[]>("downloads_list_offline")
    offlineList = offline
    for (const entry of offline) {
      const current = states.get(entry.trackId)
      if (!current || current.phase !== "active") {
        applyOfflineTrack(entry)
      }
    }
    notify()
  } catch {
    // Keep previous state on transient errors.
  }
}

/** Refreshes live queue snapshot, offline index, and compiled-in providers from Rust. */
export async function refreshDownloads(): Promise<void> {
  if (!isTauriEnvironment()) return
  isLoading = true
  notify()
  try {
    await ensureListener()
    await applySavedConcurrency()
    const [queue, offline, providers] = await Promise.all([
      invoke<QueueSnapshot>("downloads_get_queue"),
      invoke<DownloadedTrack[]>("downloads_list_offline"),
      invoke<ProviderInfo[]>("downloads_list_providers"),
    ])
    maxConcurrency = queue.maxConcurrency
    providerList = providers
    offlineList = offline

    for (const job of queue.jobs) {
      if (dismissedJobs.has(job.jobId)) continue
      if (!jobsById.has(job.jobId)) {
        jobOrder.push(job.jobId)
        jobsById.set(job.jobId, job)
      } else {
        const existing = jobsById.get(job.jobId)!
        if (STATUS_RANK[job.status.state] >= STATUS_RANK[existing.status.state]) {
          jobsById.set(job.jobId, job)
        }
      }
      setTrackState(job.track.id, statusToTrackState(jobsById.get(job.jobId)!))
    }

    for (const entry of offline) {
      const current = states.get(entry.trackId)
      if (!current || current.phase !== "active") {
        applyOfflineTrack(entry)
      }
    }
    initialized = true
  } catch {
    // Keep existing snapshot untouched on failure.
  } finally {
    isLoading = false
    notify()
  }
}

/** Pushes the saved "Downloads at once" choice to the backend once per launch. */
async function applySavedConcurrency() {
  if (savedConcurrencyApplied || !isTauriEnvironment()) return
  savedConcurrencyApplied = true
  const wanted = readDownloadSettings().concurrency
  try {
    const applied = await invoke<number>("downloads_set_max_concurrency", { maxConcurrency: wanted })
    if (typeof applied === "number") {
      maxConcurrency = applied
      notify()
    }
  } catch {
    // Keep the backend default.
  }
}

async function ensureListener() {
  if (!isTauriEnvironment() || unlistenProgress) return
  unlistenProgress = await listen<DownloadJob>(PROGRESS_EVENT, (event) => {
    applyJobUpdate(event.payload)
  })
}

async function ensureInitialized() {
  if (!isTauriEnvironment() || initialized) return
  if (initializing) return initializing
  initializing = refreshDownloads().finally(() => {
    initializing = null
  })
  return initializing
}

/** Shared offline download state for a single track (player pill, sidebar, menu). */
export function useTrackDownloadState(trackId: string | undefined): TrackDownloadState {
  const state = useSyncExternalStore(subscribe, () =>
    trackId ? (states.get(trackId) ?? IDLE_STATE) : IDLE_STATE,
  )
  useEffect(() => {
    if (trackId && isTauriEnvironment()) void ensureInitialized()
  }, [trackId])
  return state
}

/** Full reactive snapshot for the Downloads page. */
export function useDownloadsSnapshot(): DownloadsSnapshot {
  const snapshot = useSyncExternalStore(subscribe, () => snapshotCache)
  useEffect(() => {
    if (isTauriEnvironment()) void refreshDownloads()
  }, [])
  return snapshot
}

/** Queues an offline high-res download for a canonical `TrackRef`. */
export async function enqueueTrackRef(
  ref: TrackRef,
  quality: QualityTier = readDownloadSettings().quality,
  allowQualityFallback = readDownloadSettings().allowLower,
  providerId: string | null = readDownloadSettings().preferredProvider,
): Promise<DownloadJob | null> {
  if (!isTauriEnvironment() || !ref.id) return null
  await ensureInitialized()
  setTrackState(ref.id, { phase: "active", progress: null })
  notify()
  try {
    const saveDir = chosenSaveDir()
    const chosenProvider = providerId?.trim() || null
    const job = await invoke<DownloadJob>("downloads_enqueue", {
      track: ref,
      quality,
      allowQualityFallback,
      ...(saveDir ? { saveDir } : {}),
      ...(chosenProvider ? { providerId: chosenProvider } : {}),
    })
    rememberPending(ref, quality, allowQualityFallback)
    applyJobUpdate(job)
    return jobsById.get(job.jobId) ?? job
  } catch (error) {
    setTrackState(ref.id, {
      phase: "failed",
      errorMessage: error instanceof Error ? error.message : String(error),
    })
    notify()
    return null
  }
}

/** Queues an offline high-res download for a `SearchResult`. */
export function enqueueDownload(
  track: SearchResult,
  quality: QualityTier = readDownloadSettings().quality,
  allowQualityFallback = readDownloadSettings().allowLower,
  providerId: string | null = readDownloadSettings().preferredProvider,
): Promise<DownloadJob | null> {
  rememberDownloadArt(track.videoId, track.thumbnailUrl)
  return enqueueTrackRef(trackToDownloadRef(track), quality, allowQualityFallback, providerId)
}

/** Changes how many downloads run at once (clamped by the queue to 1..4). */
export async function setDownloadConcurrency(value: number): Promise<number> {
  const clamped = Math.min(4, Math.max(1, Math.round(value)))
  maxConcurrency = clamped
  notify()
  if (!isTauriEnvironment()) return clamped
  try {
    maxConcurrency = await invoke<number>("downloads_set_max_concurrency", { maxConcurrency: clamped })
  } catch {
    // Keep the local choice; the backend falls back to its default.
  }
  notify()
  return maxConcurrency
}

/** Cancels an active or queued download job by id. */
export async function cancelDownload(jobId: string): Promise<boolean> {
  if (!isTauriEnvironment() || !jobId) return false
  try {
    return await invoke<boolean>("downloads_cancel", { jobId })
  } catch {
    return false
  }
}

/** Removes an offline track from the index (and optionally deletes its file). */
export async function removeOfflineTrack(trackId: string, deleteFile: boolean): Promise<void> {
  if (!isTauriEnvironment()) return
  const entry = offlineList.find((item) => item.trackId === trackId)
  await invoke("downloads_remove_offline", { trackId, deleteFile })
  offlineList = offlineList.filter((item) => item.trackId !== trackId)
  if (entry) removedListeners.forEach((fn) => fn(entry))
  if (states.get(trackId)?.phase === "completed") {
    states.delete(trackId)
  }
  notify()
}

/** Re-verifies a saved file's FLAC/WAV header live from disk. */
export async function verifyOfflineFile(
  filePath: string,
  targetQuality: QualityTier,
): Promise<VerificationResult | null> {
  if (!isTauriEnvironment()) return null
  return invoke<VerificationResult>("downloads_verify_file", { filePath, targetQuality })
}

// ---------- Downloads page: artwork, page model, retry and dismiss ----------

const ART_KEY = "dot_download_art_v1"
const YOUTUBE_ID = /^[A-Za-z0-9_-]{11}$/
let artCache: Record<string, string> | null = null

function readArt(): Record<string, string> {
  if (artCache) return artCache
  let parsed: unknown = null
  try {
    const raw = typeof localStorage !== "undefined" ? localStorage.getItem(ART_KEY) : null
    parsed = raw ? JSON.parse(raw) : null
  } catch {
    parsed = null
  }
  artCache = parsed && typeof parsed === "object" && !Array.isArray(parsed) ? (parsed as Record<string, string>) : {}
  return artCache
}

/** Keeps a track's cover URL so the Downloads page can show it (the backend stores no artwork). */
export function rememberDownloadArt(trackId: string | undefined, url: string | undefined): void {
  if (!trackId || !url) return
  const art = readArt()
  if (Object.prototype.hasOwnProperty.call(art, trackId) && art[trackId] === url) return
  artCache = { ...art, [trackId]: url }
  try {
    localStorage.setItem(ART_KEY, JSON.stringify(artCache))
  } catch {
    // Storage full or unavailable: the cover is only kept for this session.
  }
}

/** Cover for a downloaded track: its saved file, the remembered one, the YouTube frame for a video id, else "". */
export function downloadArtFor(trackId: string): string {
  const local = localCovers.get(trackId)
  if (local) return convertFileSrc(local)
  return remoteArtFor(trackId)
}

/** The cover's web address for a track (never the saved file), or "". */
export function remoteArtFor(trackId: string): string {
  const art = readArt()
  if (Object.prototype.hasOwnProperty.call(art, trackId) && typeof art[trackId] === "string") {
    return art[trackId]
  }
  return YOUTUBE_ID.test(trackId) ? `https://i.ytimg.com/vi/${trackId}/hqdefault.jpg` : ""
}

export type DownloadPhase = "waiting" | "starting" | "downloading" | "finishing"

export interface ActiveDownloadRow {
  job: DownloadJob
  phase: DownloadPhase
  /** 0..1 while bytes are flowing and the size is known, otherwise null. */
  progress: number | null
  bytesReceived: number
  totalBytes: number | null
}

export interface FailedDownloadRow {
  job: DownloadJob
  message: string
}

export interface DownloadsPageModel {
  active: ActiveDownloadRow[]
  failed: FailedDownloadRow[]
  saved: DownloadedTrack[]
  savedBytes: number
}

/** Short words for a running job's step; no source or quality details. */
export function downloadPhaseLabel(phase: DownloadPhase): string {
  switch (phase) {
    case "waiting":
      return "Waiting"
    case "starting":
      return "Starting"
    case "downloading":
      return "Downloading"
    case "finishing":
      return "Finishing"
  }
}

function activeRow(job: DownloadJob): ActiveDownloadRow | null {
  const { status } = job
  switch (status.state) {
    case "queued":
      return { job, phase: "waiting", progress: null, bytesReceived: 0, totalBytes: null }
    case "resolving":
      return { job, phase: "starting", progress: null, bytesReceived: 0, totalBytes: null }
    case "downloading": {
      const total = status.total_bytes && status.total_bytes > 0 ? status.total_bytes : null
      return {
        job,
        phase: "downloading",
        progress: total ? Math.min(1, Math.max(0, status.bytes_received / total)) : null,
        bytesReceived: status.bytes_received,
        totalBytes: total,
      }
    }
    case "verifying":
      return { job, phase: "finishing", progress: 1, bytesReceived: 0, totalBytes: null }
    default:
      return null
  }
}

/**
 * What the Downloads page shows, from the newest-first job list and the offline index:
 * - active: running jobs in queue order (oldest first);
 * - failed: the newest failure per track, unless that track is running again or already saved;
 * - saved: offline tracks, newest download first.
 * Completed and cancelled jobs are not listed (completed ones are in `saved`).
 */
export function buildDownloadsPage(jobs: DownloadJob[], offline: DownloadedTrack[]): DownloadsPageModel {
  const active: ActiveDownloadRow[] = []
  for (const job of jobs) {
    const row = activeRow(job)
    if (row) active.push(row)
  }
  active.reverse()

  const savedIds = new Set(offline.map((t) => t.trackId))
  const runningIds = new Set(active.map((row) => row.job.track.id))
  const failedIds = new Set<string>()
  const failed: FailedDownloadRow[] = []
  for (const job of jobs) {
    if (job.status.state !== "failed") continue
    const id = job.track.id
    if (savedIds.has(id) || runningIds.has(id) || failedIds.has(id)) continue
    failedIds.add(id)
    failed.push({ job, message: formatDownloadError(job.status.error) })
  }

  const saved = [...offline].sort((a, b) => b.downloadedAtUnix - a.downloadedAtUnix)
  const savedBytes = saved.reduce((sum, t) => sum + (Number.isFinite(t.fileBytes) ? t.fileBytes : 0), 0)
  return { active, failed, saved, savedBytes }
}

/** Hides a finished (failed) job from the Downloads page and clears the track's failed state. */
export function dismissDownload(jobId: string): void {
  const job = jobsById.get(jobId)
  dismissedJobs.add(jobId)
  if (!job) return
  jobsById.delete(jobId)
  jobOrder = jobOrder.filter((id) => id !== jobId)
  const current = states.get(job.track.id)
  if (current?.phase === "failed" && (current.jobId === undefined || current.jobId === jobId)) {
    states.delete(job.track.id)
  }
  notify()
}

/** Tries a failed job again (same track and quality, lower quality allowed) and drops the failed row. */
export function retryDownload(job: DownloadJob): Promise<DownloadJob | null> {
  dismissDownload(job.jobId)
  return enqueueTrackRef(job.track, job.targetQuality, true)
}

/**
 * Deletes every downloaded song (index entry and file), one after another so a failure
 * doesn't stop the rest. Returns how many could not be deleted.
 */
export async function clearAllDownloads(): Promise<number> {
  const ids = offlineList.map((t) => t.trackId)
  let failed = 0
  for (const id of ids) {
    try {
      await removeOfflineTrack(id, true)
    } catch {
      failed += 1
    }
  }
  return failed
}

// ---------- Resuming unfinished downloads after a restart ----------

const PENDING_KEY = "dot_download_pending_v1"

interface PendingDownload {
  track: TrackRef
  quality: QualityTier
  allowLower: boolean
  /** When it was queued (ms), to resume in the same order. */
  at: number
}

let pendingCache: Record<string, PendingDownload> | null = null

function readPending(): Record<string, PendingDownload> {
  if (pendingCache) return pendingCache
  let parsed: unknown = null
  try {
    const raw = typeof localStorage !== "undefined" ? localStorage.getItem(PENDING_KEY) : null
    parsed = raw ? JSON.parse(raw) : null
  } catch {
    parsed = null
  }
  pendingCache = parsed && typeof parsed === "object" && !Array.isArray(parsed) ? (parsed as Record<string, PendingDownload>) : {}
  return pendingCache
}

function writePending(next: Record<string, PendingDownload>) {
  pendingCache = next
  try {
    localStorage.setItem(PENDING_KEY, JSON.stringify(next))
  } catch {
    // Not kept: these songs just won't resume after a restart.
  }
}

function rememberPending(track: TrackRef, quality: QualityTier, allowLower: boolean) {
  const all = readPending()
  if (Object.prototype.hasOwnProperty.call(all, track.id)) return
  writePending({ ...all, [track.id]: { track, quality, allowLower, at: Date.now() } })
}

function forgetPending(trackId: string) {
  const all = readPending()
  if (!Object.prototype.hasOwnProperty.call(all, trackId)) return
  const { [trackId]: _gone, ...rest } = all
  void _gone
  writePending(rest)
}

/** Songs queued but not finished when the app last closed, oldest first. */
export function pendingDownloads(): PendingDownload[] {
  return Object.values(readPending())
    .filter((p) => p && p.track && typeof p.track.id === "string")
    .sort((a, b) => a.at - b.at)
}

let resumed = false

/**
 * Puts songs that were still downloading (or waiting) when the app closed back in the queue,
 * in the order they were added. Songs already downloaded, or still in the queue (the window
 * was only reloaded), are skipped. Runs once.
 */
export async function resumeDownloads(): Promise<number> {
  if (resumed || !isTauriEnvironment()) return 0
  resumed = true
  await getDownloadFolder()
  await ensureInitialized()
  let count = 0
  for (const item of pendingDownloads()) {
    const phase = states.get(item.track.id)?.phase
    if (phase === "completed") {
      forgetPending(item.track.id)
      continue
    }
    if (phase === "active") continue
    forgetPending(item.track.id)
    count += 1
    await enqueueTrackRef(item.track, item.quality, item.allowLower)
  }
  return count
}

/** Runs `fn` once for each download that finishes; returns a function that stops it. */
export function onDownloadCompleted(fn: (job: DownloadJob) => void): () => void {
  completedListeners.add(fn)
  return () => completedListeners.delete(fn)
}

/** Runs `fn` for each downloaded song that is deleted; returns a function that stops it. */
export function onDownloadRemoved(fn: (entry: DownloadedTrack) => void): () => void {
  removedListeners.add(fn)
  return () => removedListeners.delete(fn)
}

/** Records (or with null forgets) the saved cover file for a track, and re-renders. */
export function setLocalCover(trackId: string, filePath: string | null): void {
  if (filePath) localCovers.set(trackId, filePath)
  else localCovers.delete(trackId)
  notify()
}

/** The downloaded songs right now (newest index order as the backend gives it). */
export function offlineTracks(): DownloadedTrack[] {
  return offlineList
}

/** How many of these songs are downloaded and how many are on their way. */
export function downloadSummary(trackIds: string[]): { total: number; done: number; active: number } {
  let done = 0
  let active = 0
  for (const id of trackIds) {
    const phase = states.get(id)?.phase
    if (phase === "completed") done += 1
    else if (phase === "active") active += 1
  }
  return { total: trackIds.length, done, active }
}

/**
 * Queues every song not already downloaded or downloading (a playlist's "Download all").
 * Returns how many were queued.
 */
export async function downloadAll(tracks: SearchResult[]): Promise<number> {
  let queued = 0
  for (const track of tracks) {
    if (!track.videoId) continue
    const phase = states.get(track.videoId)?.phase
    if (phase === "completed" || phase === "active") continue
    queued += 1
    await enqueueDownload(track)
  }
  return queued
}

/** Path and quality of a song's downloaded file, or null when it has none (or it's still downloading). */
export function offlineFileFor(
  trackId: string,
): { filePath: string; sampleRate: number | null; bitDepth: number | null } | null {
  const state = states.get(trackId)
  if (state?.phase !== "completed" || !state.filePath) return null
  return { filePath: state.filePath, sampleRate: state.sampleRate ?? null, bitDepth: state.bitDepth ?? null }
}

/** Loads the queue and offline index once (the player needs it to find downloaded files). */
export function ensureDownloadsLoaded(): Promise<void> {
  return ensureInitialized() ?? Promise.resolve()
}

/** Re-renders when downloads change (a song finishing or a file being deleted). */
export function useDownloadsVersion(): DownloadsSnapshot {
  return useSyncExternalStore(subscribe, () => snapshotCache)
}

/** Test helper to clear module state between unit tests. */
export function resetDownloadsForTest() {
  states.clear()
  jobsById.clear()
  jobOrder = []
  offlineList = []
  providerList = []
  maxConcurrency = 2
  isLoading = false
  dismissedJobs.clear()
  completedListeners.clear()
  removedListeners.clear()
  pendingCache = null
  resumed = false
  localCovers.clear()
  artCache = null
  initialized = false
  initializing = null
  savedConcurrencyApplied = false
  if (unlistenProgress) {
    unlistenProgress()
    unlistenProgress = null
  }
  rebuildSnapshot()
}
