/**
 * Songs from files on this computer have ids that start with "device:" where a YouTube song has
 * its video id. Everything that sends an id to YouTube, or builds an address from one, asks here
 * first.
 */
const PREFIX = "device:"

/** What a song with no artist in its file shows. */
export const UNKNOWN_ARTIST = "Unknown artist"

export function isDeviceId(id: string | null | undefined): boolean {
  return Boolean(id?.startsWith(PREFIX))
}
