export interface MovieEngine3Config {
  enabled: boolean;
  sourceRepositoryUrl: string;
  /** Retained only to read old settings; Movie Engine 3 no longer contacts Workers. */
  workers: string[];
  maxAttemptsPerWorker: number;
  timeoutMs: number;
  maxTotalMs: number;
}

export const DEFAULT_MOVIE_ENGINE_3: MovieEngine3Config = {
  enabled: false, sourceRepositoryUrl: '', workers: [], maxAttemptsPerWorker: 2, timeoutMs: 18000, maxTotalMs: 60000,
};

export function validateSourceRepository(raw: string): string {
  const value = raw.trim();
  let url: URL;
  try { url = new URL(value); } catch { throw new Error('رابط مستودع GitHub غير صالح'); }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) {
    throw new Error('استخدم رابط GitHub عام عبر HTTPS دون معاملات');
  }
  const host = url.hostname.toLowerCase();
  if (host === 'raw.githubusercontent.com') {
    if (url.pathname.split('/').filter(Boolean).length < 4) throw new Error('رابط raw يجب أن يحدد المالك والمستودع والفرع والملف');
  } else if (host === 'github.com') {
    if (url.pathname.split('/').filter(Boolean).length < 2) throw new Error('ضع رابط مستودع GitHub');
  } else throw new Error('المسموح رابط github.com أو raw.githubusercontent.com فقط');
  return value.replace(/\\/$/, '');
}

/** Public allowlist: repository URL only; no worker endpoints, tokens, or executable code. */
export function normalizeMovieEngine3(raw: unknown): MovieEngine3Config {
  const r = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
  let sourceRepositoryUrl = '';
  if (typeof r.sourceRepositoryUrl === 'string') {
    try { sourceRepositoryUrl = validateSourceRepository(r.sourceRepositoryUrl); } catch { /* invalid */ }
  }
  const bounded = (value: unknown, min: number, max: number, fallback: number) => {
    const n = Number(value);
    return Number.isFinite(n) && n > 0 ? Math.min(max, Math.max(min, Math.floor(n))) : fallback;
  };
  return {
    enabled: r.enabled === true,
    sourceRepositoryUrl,
    workers: [],
    maxAttemptsPerWorker: bounded(r.maxAttemptsPerWorker, 1, 2, 2),
    timeoutMs: bounded(r.timeoutMs, 5000, 25000, 18000),
    maxTotalMs: bounded(r.maxTotalMs, 10000, 90000, 60000),
  };
}
