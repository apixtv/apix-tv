export interface MovieEngine3Config {
  enabled: boolean;
  /** Legacy single-repository setting retained for migration and older APKs. */
  sourceRepositoryUrl: string;
  /** All Vega provider repositories in the order configured by the administrator. */
  sourceRepositoryUrls: string[];
  /** Controls whether the Vega diagnostics entry appears in the Android app. */
  showVegaSettings: boolean;
  /** Legacy only. Engine 3 no longer contacts Workers. */
  workers: string[];
  maxAttemptsPerWorker: number;
  timeoutMs: number;
  maxTotalMs: number;
}

export const DEFAULT_MOVIE_ENGINE_3: MovieEngine3Config = {
  enabled: false,
  sourceRepositoryUrl: '',
  sourceRepositoryUrls: [],
  showVegaSettings: false,
  workers: [],
  maxAttemptsPerWorker: 2,
  timeoutMs: 18000,
  maxTotalMs: 60000,
};

/** Vega downloads complete public GitHub repositories that contain manifest.json and dist/. */
export function validateSourceRepository(raw: string): string {
  const value = raw.trim().replace(/\/$/, '');
  let url: URL;
  try { url = new URL(value); } catch { throw new Error('رابط مستودع GitHub غير صالح'); }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) {
    throw new Error('استخدم رابط GitHub عام عبر HTTPS دون معاملات');
  }
  if (url.hostname.toLowerCase() !== 'github.com') {
    throw new Error('يجب أن يكون الرابط لمستودع github.com وليس رابط ملف raw أو Worker');
  }
  const parts = url.pathname.split('/').filter(Boolean);
  if (parts.length === 2 && parts[1].endsWith('.git')) parts[1] = parts[1].slice(0, -4);
  if (parts.length !== 2 || !/^[A-Za-z0-9_.-]{1,39}$/.test(parts[0]) ||
      !/^[A-Za-z0-9_.-]{1,100}$/.test(parts[1])) {
    throw new Error('ضع رابط المستودع بصيغة https://github.com/owner/repository');
  }
  return `https://github.com/${parts[0]}/${parts[1]}`;
}

/** Public allowlist: repository URLs and display switch only; never forwards Workers or secrets. */
export function normalizeMovieEngine3(raw: unknown): MovieEngine3Config {
  const r = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
  const candidates = Array.isArray(r.sourceRepositoryUrls)
    ? r.sourceRepositoryUrls
    : Array.isArray(r.sourceRepositories)
      ? r.sourceRepositories
      : typeof r.sourceRepositoryUrl === 'string' ? [r.sourceRepositoryUrl] : [];
  const sourceRepositoryUrls = [...new Set(candidates
    .filter((item): item is string => typeof item === 'string')
    .map(item => {
      try { return validateSourceRepository(item); } catch { return ''; }
    })
    .filter(Boolean))].slice(0, 10);
  const bounded = (value: unknown, min: number, max: number, fallback: number) => {
    const n = Number(value);
    return Number.isFinite(n) && n > 0 ? Math.min(max, Math.max(min, Math.floor(n))) : fallback;
  };
  return {
    enabled: r.enabled === true,
    sourceRepositoryUrl: sourceRepositoryUrls[0] ?? '',
    sourceRepositoryUrls,
    showVegaSettings: r.showVegaSettings === true || r.showVegaSettingsButton === true,
    workers: [],
    maxAttemptsPerWorker: bounded(r.maxAttemptsPerWorker, 1, 2, 2),
    timeoutMs: bounded(r.timeoutMs, 5000, 25000, 18000),
    maxTotalMs: bounded(r.maxTotalMs, 10000, 90000, 60000),
  };
}
