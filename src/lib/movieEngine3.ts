export interface MovieEngine3Config {
  enabled: boolean;
  workers: string[];
  maxAttemptsPerWorker: number;
  timeoutMs: number;
  maxTotalMs: number;
}

export const DEFAULT_MOVIE_ENGINE_3: MovieEngine3Config = {
  enabled: false, workers: [], maxAttemptsPerWorker: 2, timeoutMs: 18000, maxTotalMs: 60000,
};

export function validateMovieWorker(raw: string): string {
  const value = raw.trim();
  let url: URL;
  try { url = new URL(value); } catch { throw new Error('رابط غير صالح'); }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash || /[?#]/.test(value)) {
    throw new Error('استخدم رابط HTTPS أساسياً دون بيانات دخول أو معاملات');
  }
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (host === 'localhost' || host.endsWith('.local') || host.endsWith('.localhost') || host.includes(':') ||
      /^(0|10|127)\./.test(host) || /^192\.168\./.test(host) || /^169\.254\./.test(host) || /^172\.(1[6-9]|2\d|3[01])\./.test(host)) {
    throw new Error('استخدم رابط وركر عاماً');
  }
  if (/\.(m3u8|mpd)$/i.test(url.pathname)) throw new Error('ضع رابط الوركر وليس رابط الفيديو');
  return value;
}

/** Allowlisted public config: never forwards keys, tokens, or playback manifests. */
export function normalizeMovieEngine3(raw: unknown): MovieEngine3Config {
  const r = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
  const workers: string[] = [];
  for (const value of Array.isArray(r.workers) ? r.workers : []) {
    if (typeof value !== 'string') continue;
    try { const url = validateMovieWorker(value); if (!workers.includes(url)) workers.push(url); } catch { /* invalid */ }
  }
  const bounded = (value: unknown, min: number, max: number, fallback: number) => {
    const n = Number(value);
    return Number.isFinite(n) && n > 0 ? Math.min(max, Math.max(min, Math.floor(n))) : fallback;
  };
  return {
    enabled: r.enabled === true, workers: workers.slice(0, 10),
    maxAttemptsPerWorker: bounded(r.maxAttemptsPerWorker, 1, 2, 2),
    timeoutMs: bounded(r.timeoutMs, 5000, 25000, 18000),
    maxTotalMs: bounded(r.maxTotalMs, 10000, 90000, 60000),
  };
}

export function movieWorkerHealthUrl(base: string): string {
  const url = new URL(validateMovieWorker(base));
  url.pathname = url.pathname.replace(/\/v1\/resolve\/?$/, '').replace(/\/+$/, '') + '/health';
  return url.toString();
}

export function readMovieWorkerHealth(raw: unknown): number {
  const r = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
  if (r.ok !== true || !Number.isInteger(r.adapterCount) || Number(r.adapterCount) < 0) throw new Error('استجابة صحة غير صالحة');
  return Number(r.adapterCount);
}