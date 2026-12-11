/** What Home says when its feed can't be loaded. */
export interface HomeProblem {
  title: string;
  detail: string;
}

/**
 * The message for an empty Home. `online` is the browser's own view of the connection
 * (`navigator.onLine`): false means no network at all; true with no feed means YouTube
 * Music itself didn't answer.
 */
export function homeProblem(online: boolean): HomeProblem {
  return online
    ? {
        title: "Can't reach YouTube Music",
        detail: "Your connection looks fine, but YouTube Music didn't answer. Try again in a moment.",
      }
    : {
        title: "You're offline",
        detail: "Check your internet connection. Home loads again by itself once you're back online.",
      };
}
