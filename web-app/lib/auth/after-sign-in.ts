const KEY = 'tv-link';
const TEN_MINUTES = 10 * 60 * 1000; // as long as a TV code lasts

/**
 * Where to go after signing in or up: back to TV linking when that is what
 * brought the person here, otherwise the home page. Remembered for this tab,
 * because signing in with Google or Apple leaves the page and comes back.
 */
export function afterSignIn(): string {
  if (typeof window === 'undefined') return '/';
  try {
    const target = new URLSearchParams(window.location.search).get('redirect_url');
    if (target) {
      const url = new URL(target, window.location.origin);
      if (url.origin !== window.location.origin || url.pathname !== '/link-device') return '/';
      const path = url.pathname + url.search;
      sessionStorage.setItem(KEY, JSON.stringify({ path, at: Date.now() }));
      return path;
    }
    const kept = JSON.parse(sessionStorage.getItem(KEY) ?? 'null') as { path: string; at: number } | null;
    return kept && Date.now() - kept.at < TEN_MINUTES ? kept.path : '/';
  } catch {
    return '/';
  }
}

/** Call once the person has arrived, so later sign-ins go to the home page again. */
export function forgetTvLink(): void {
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    // Storage can be blocked. Nothing was kept then.
  }
}
