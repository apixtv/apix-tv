// SubDL + Wyzie subtitle fallback settings (stored in movies_config.subtitleApiSources).
// The keys stay in the panel/server; movie-gateway sends the app switches and languages only.

export type SubtitleApiSourceId = 'wyzie' | 'subdl';

export interface SubtitleApiSource {
  enabled: boolean;
  keys: string[];
  languages: string[];
}

export interface SubtitleApiSourcesConfig {
  wyzie: SubtitleApiSource;
  subdl: SubtitleApiSource;
}

/** Each source returns at most this many subtitles per language (quota protection). */
export const API_SUBTITLES_PER_LANGUAGE = 2;

export const API_SUBTITLE_LANGUAGES: { code: string; label: string }[] = [
  { code: 'ar', label: 'العربية' },
  { code: 'en', label: 'الإنكليزية' },
  { code: 'fr', label: 'الفرنسية' },
  { code: 'es', label: 'الإسبانية' },
  { code: 'tr', label: 'التركية' },
  { code: 'de', label: 'الألمانية' },
  { code: 'fa', label: 'الفارسية' },
  { code: 'ur', label: 'الأردية' },
  { code: 'id', label: 'الإندونيسية' },
  { code: 'ru', label: 'الروسية' },
];

const emptySource = (): SubtitleApiSource => ({ enabled: false, keys: [''], languages: ['ar'] });

export const DEFAULT_SUBTITLE_API_SOURCES: SubtitleApiSourcesConfig = {
  wyzie: emptySource(),
  subdl: emptySource(),
};

const normalizeSource = (raw: unknown, forSave: boolean): SubtitleApiSource => {
  const r = (raw && typeof raw === 'object' ? raw : {}) as Record<string, unknown>;
  const keys = (Array.isArray(r.keys) ? r.keys : []).map(k => String(k ?? '').trim());
  const cleanKeys = [...new Set(keys.filter(Boolean))];
  const langs = (Array.isArray(r.languages) ? r.languages : ['ar'])
    .map(l => String(l).trim().toLowerCase())
    .filter(l => /^[a-z]{2}$/.test(l));
  return {
    enabled: r.enabled === true,
    keys: forSave ? cleanKeys : (keys.length ? keys : ['']),
    languages: [...new Set(langs)],
  };
};

export const normalizeSubtitleApiSources = (raw: unknown, forSave = false): SubtitleApiSourcesConfig => {
  const r = (raw && typeof raw === 'object' ? raw : {}) as Record<string, unknown>;
  return {
    wyzie: normalizeSource(r.wyzie, forSave),
    subdl: normalizeSource(r.subdl, forSave),
  };
};
