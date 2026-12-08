/** One clock-sync round trip: how long it took and the estimated server-minus-local offset (ms). */
export interface Sample {
  rtt: number;
  offset: number;
}

/** Compute a clock-sync sample from local send/receive timestamps and server timestamp (ms). */
export function sampleFrom(sentAt: number, serverTime: number, receivedAt: number): Sample {
  const rtt = receivedAt - sentAt;
  const offset = serverTime - (sentAt + rtt / 2);
  return { rtt, offset };
}

/** Return the offset from the sample with the smallest RTT (first on a tie), or null if empty. */
export function bestOffset(samples: Sample[]): number | null {
  if (samples.length === 0) {
    return null;
  }
  let best = samples[0];
  for (let i = 1; i < samples.length; i++) {
    if (samples[i].rtt < best.rtt) {
      best = samples[i];
    }
  }
  return best.offset;
}
