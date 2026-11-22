export interface MovieEngine3Config {
  enabled: boolean;
  /** All configured official-format Vega repositories. */
  sourceRepositories: string[];
  /** Legacy single URL retained for older app builds and saved panel records. */
  sourceRepositoryUrl: string;
  /** Controls only whether the Vega diagnostics entry is visible inside the app. */
  showVegaSettingsButton: boolean;
  /** Retained only to read old settings; engine 3 no longer contacts Workers. */
  workers: string[];
  maxAttemptsPerWorker: number;
  timeoutMs: number;
  maxTotalMs: number;
}

export const DEFAULT_VEGA_REPOSITORY = 'https://github.com/Zenda-Cross/vega-providers';

export const DEFAULT_MOVIE_ENGINE_3: MovieEngine3Config = {
  enabled: false,
  sourceRepositories: [DEFAULT_VEGA_REPOSITORY],
  sourceRepositoryUrl: DEFAULT_VEGA_REPOSITORY,
  showVegaSettingsButton: false,
  workers: [],
  maxAttemptsPerWorker: 2,
  timeoutMs: 18000,
  maxTotalMs: 60000,
};

/** Accepts a public GitHub repository root only; the app downloads its manifest/dist archive. */
export function validateSourceRepository(raw: string): string {
  const value = raw.trim().replace(/\\.git$/i, '').replace(/\\/$/, '');
  let url: URL;
  try { url = new URL(value); } catch { throw new Error('رابط مستودع GitHub غير صالح'); }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) {
    throw new Error('استخدم رابط GitHub عام عبر HTTPS دون معاملات');
  }
  if (url.hostname.toLowerCase() !== 'github.com') {
    throw new Error('ضع رابط مستودع github.com وليس رابط Worker أو ملف Raw');
  }
  const parts = url.pathname.split('/').filter(Boolean);
  if (parts.length !== 2 || !/^[A-Za-z0-9_.-]{1,39}$/.test(parts[0]) || !/^[A-Za-z0-9_.-]{1,100}$/.test(parts[1])) {
    throw new Error('استخدم رابط المستودع فقط: https://github.com/owner/repository');
  }
  return `https://github.com/${parts[0]}/${parts[1]}`;
}

export function normalizeMovieEngine3(raw: unknown): MovieEngine3Config {
  const r = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
  const rawRepositories = Array.isArray(r.sourceRepositories)
    ? r.sourceRepositories
    : (typeof r.sourceRepositoryUrl === 'string' && r.sourceRepositoryUrl.trim()
      ? [r.sourceRepositoryUrl]
      : DEFAULT_MOVIE_ENGINE_3.sourceRepositories);
  const sourceRepositories: string[] = [];
  for (const candidate of rawRepositories) {
    if (typeof candidate !== 'string' || !candidate.trim()) continue;
    try {
      const repository = validateSourceRepository(candidate);
      if (!sourceRepositories.includes(repository)) sourceRepositories.push(repository);
    } catch { /* Invalid or legacy non-repository values are excluded from the public config. */ }
    if (sourceRepositories.length >= 10) break;
  }
  const sourceRepositoryUrl = sourceRepositories[0] || '';
  const bounded = (value: unknown, min: number, max: number, fallback: number) => {
    const n = Number(value);
    return Number.isFinite(n) && n > 0 ? Math.min(max, Math.max(min, Math.floor(n))) : fallback;
  };
  return {
    enabled: r.enabled === true,
    sourceRepositories,
    sourceRepositoryUrl,
    showVegaSettingsButton: r.showVegaSettingsButton === true,
    workers: [],
    maxAttemptsPerWorker: bounded(r.maxAttemptsPerWorker, 1, 2, 2),
    timeoutMs: bounded(r.timeoutMs, 5000, 25000, 18000),
    maxTotalMs: bounded(r.maxTotalMs, 10000, 90000, 60000),
  };
}
