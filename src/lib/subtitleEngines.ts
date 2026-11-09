// Subtitle engine settings saved inside movies_config.subtitleEngines.
// The Android app performs all fetching/fallback; the panel only stores this shape.

export interface SubtitleEnginesConfig {
  internal: { enabled: boolean };
  worker: { enabled: boolean; urls: string[] };
  requiredLanguages: string[];
  maxPerLanguage: number;
}

export const MAX_WORKERS = 5;
export const MAX_PER_LANGUAGE_LIMIT = 40;

export const DEFAULT_SUBTITLE_ENGINES: SubtitleEnginesConfig = {
  internal: { enabled: true },
  worker: { enabled: false, urls: [] },
  requiredLanguages: ['ar', 'en'],
  maxPerLanguage: 20,
};

/** ISO 639-1 (2 letters) or ISO 639-2 (3 letters). */
export function normalizeLanguageCode(raw: unknown): string | null {
  const v = String(raw ?? '').trim().toLowerCase();
  return /^[a-z]{2,3}$/.test(v) ? v : null;
}

/** Returns the normalized root URL, or throws an Arabic error message. */
export function validateWorkerUrl(raw: string): string {
  const value = raw.trim();
  let u: URL;
  try {
    u = new URL(value);
  } catch {
    throw new Error('رابط غير صالح');
  }
  if (u.protocol !== 'https:') throw new Error('يجب أن يبدأ الرابط بـ https://');
  if (u.username || u.password) throw new Error('غير مسموح بوضع بيانات دخول داخل الرابط');
  if (u.search || value.includes('?')) throw new Error('ضع الرابط الأساسي فقط بدون ?query');
  if (u.hash || value.includes('#')) throw new Error('ضع الرابط الأساسي فقط بدون #');
  if (/\/v1\/subtitles\/?$/i.test(u.pathname)) throw new Error('لا تضف /v1/subtitles — التطبيق يضيفه تلقائياً');
  return `${u.origin}${u.pathname.replace(/\/+$/, '')}`;
}

/** Safe defaults for old configs that do not contain subtitleEngines. */
export function normalizeSubtitleEngines(raw: unknown): SubtitleEnginesConfig {
  const r = (raw && typeof raw === 'object' ? raw : {}) as Record<string, any>;
  const urls: string[] = [];
  for (const u of Array.isArray(r.worker?.urls) ? r.worker.urls : []) {
    try {
      const v = validateWorkerUrl(String(u));
      if (!urls.includes(v)) urls.push(v);
    } catch {
      /* drop invalid */
    }
  }
  const langs = (Array.isArray(r.requiredLanguages) ? r.requiredLanguages : [])
    .map(normalizeLanguageCode)
    .filter((x: string | null): x is string => !!x);
  const max = Number(r.maxPerLanguage);
  return {
    internal: { enabled: r.internal?.enabled !== false },
    worker: { enabled: r.worker?.enabled === true, urls: urls.slice(0, MAX_WORKERS) },
    requiredLanguages: langs.length ? Array.from(new Set(langs)) : [...DEFAULT_SUBTITLE_ENGINES.requiredLanguages],
    maxPerLanguage: Number.isFinite(max) && max >= 1 ? Math.min(Math.floor(max), MAX_PER_LANGUAGE_LIMIT) : 20,
  };
}

export function moveItem<T>(list: T[], from: number, to: number): T[] {
  if (to < 0 || to >= list.length) return list;
  const next = [...list];
  const [x] = next.splice(from, 1);
  next.splice(to, 0, x);
  return next;
}
