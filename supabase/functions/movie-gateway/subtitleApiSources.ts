// SubDL + Wyzie subtitle fallback. Used only when the app's own subtitle engines found no
// Arabic subtitle. The API keys live in movies_config.subtitleApiSources and never leave
// the server; the app receives subtitle download URLs only.

export type ApiSourceId = "wyzie" | "subdl";

export interface ApiSourceConfig {
  enabled: boolean;
  keys: string[];
  languages: string[];
}

export interface ApiSourcesConfig {
  wyzie: ApiSourceConfig;
  subdl: ApiSourceConfig;
}

export interface FallbackRequest {
  tmdbId: number;
  imdbId: string;
  type: "movie" | "tv";
  season: number;
  episode: number;
  /** IMDb season/episode after Cinemeta cross-numbering, when available. */
  imdbSeason: number;
  imdbEpisode: number;
  title: string;
  year: string;
  isAnime: boolean;
  /** Explicit opt-in from Android; legacy/iOS anime fallback retains its established behavior. */
  animeSeriesPriority: boolean;
  aniListId: number;
  aniListEpisode: number;
  absoluteEpisode: number;
}

export interface FallbackSubtitle {
  provider: ApiSourceId;
  language: string;
  url: string;
  format: string;
  release: string;
  archive: boolean;
  episode: number;
}

/** Two subtitles per language per source keeps the daily quota of every key alive. */
export const MAX_PER_LANGUAGE = 2;
const LANG_RE = /^[a-z]{2}$/;

const normalizeSource = (raw: any, defaultLanguages: string[]): ApiSourceConfig => {
  const r = raw && typeof raw === "object" ? raw : {};
  const keys = (Array.isArray(r.keys) ? r.keys : [])
    .map((k: unknown) => String(k ?? "").trim())
    .filter((k: string) => k.length > 0 && k.length < 300);
  const langs = (Array.isArray(r.languages) ? r.languages : defaultLanguages)
    .map((l: unknown) => String(l).trim().toLowerCase())
    .filter((l: string) => LANG_RE.test(l));
  return {
    enabled: r.enabled === true,
    keys: [...new Set<string>(keys)].slice(0, 20),
    languages: [...new Set<string>(langs)].slice(0, 10),
  };
};

export const normalizeApiSources = (raw: any): ApiSourcesConfig => {
  const r = raw && typeof raw === "object" ? raw : {};
  return {
    wyzie: normalizeSource(r.wyzie, ["ar"]),
    subdl: normalizeSource(r.subdl, ["ar"]),
  };
};

/** What the app may see: switches, languages and whether keys exist. Never the keys. */
export const publicApiSources = (raw: any) => {
  const c = normalizeApiSources(raw);
  const pub = (s: ApiSourceConfig) => ({ enabled: s.enabled, hasKeys: s.keys.length > 0, languages: s.languages });
  return { wyzie: pub(c.wyzie), subdl: pub(c.subdl) };
};

export const parseFallbackRequest = (body: any): FallbackRequest | null => {
  const int = (v: unknown) => {
    const n = Number(v);
    return Number.isFinite(n) && n > 0 && n < 100000000 ? Math.floor(n) : 0;
  };
  const type = body?.type === "tv" ? "tv" : body?.type === "movie" ? "movie" : null;
  if (!type) return null;
  const imdb = typeof body.imdbId === "string" && /^tt\d{5,10}$/.test(body.imdbId) ? body.imdbId : "";
  const title = typeof body.title === "string" ? body.title.trim().slice(0, 200) : "";
  const year = typeof body.year === "string" && /^\d{4}$/.test(body.year) ? body.year : "";
  const req: FallbackRequest = {
    tmdbId: int(body.tmdbId), imdbId: imdb, type,
    season: int(body.season), episode: int(body.episode),
    imdbSeason: int(body.imdbSeason), imdbEpisode: int(body.imdbEpisode),
    title, year,
    isAnime: body.isAnime === true || int(body.aniListId) > 0,
    animeSeriesPriority: body.animeSeriesPriority === true,
    aniListId: int(body.aniListId),
    aniListEpisode: int(body.aniListEpisode),
    absoluteEpisode: int(body.absoluteEpisode),
  };
  if (!req.tmdbId && !req.imdbId && !req.title) return null;
  if (type === "tv" && (!req.season || !req.episode)) return null;
  return req;
};

// ------------------------------------------------------------- key rotation

// Keys that hit their daily limit (or were rejected) are skipped until the next UTC day.
const exhausted = new Map<string, string>();
const today = () => new Date().toISOString().slice(0, 10);
const keyId = (provider: ApiSourceId, key: string) => `${provider}:${key.slice(-10)}:${key.length}`;
const isExhausted = (p: ApiSourceId, k: string) => exhausted.get(keyId(p, k)) === today();
const markExhausted = (p: ApiSourceId, k: string) => exhausted.set(keyId(p, k), today());

type Attempt<T> = { ok: true; value: T } | { ok: false; rotate: boolean };

/** Tries the keys in panel order; moves to the next key only on a quota/auth answer. */
async function withKeys<T>(provider: ApiSourceId, keys: string[], call: (key: string) => Promise<Attempt<T>>): Promise<T | null> {
  const ordered = keys.filter(k => !isExhausted(provider, k));
  for (const key of ordered) {
    let res: Attempt<T>;
    try {
      res = await call(key);
    } catch {
      return null; // network/timeout: do not burn the remaining keys on a provider outage
    }
    if (res.ok) return res.value;
    if (!res.rotate) return null;
    markExhausted(provider, key);
  }
  return null;
}

const safeJson = async (r: Response) => {
  try { return await r.json(); } catch { return null; }
};

const capPerLanguage = (items: FallbackSubtitle[], languages: string[]) => {
  const out: FallbackSubtitle[] = [];
  for (const lang of languages) {
    const seen = new Set<string>();
    for (const item of items.filter(i => i.language === lang)) {
      if (seen.has(item.url)) continue;
      seen.add(item.url);
      out.push(item);
      if (out.filter(i => i.language === lang).length >= MAX_PER_LANGUAGE) break;
    }
  }
  return out;
};

const hasEveryRequestedLanguage = (items: FallbackSubtitle[], languages: string[]) =>
  languages.every(language => items.some(item => item.language === language));

const mergeSubtitleResults = (cfg: ApiSourceConfig, ...lists: FallbackSubtitle[][]) =>
  capPerLanguage(lists.flat(), cfg.languages);

// ------------------------------------------------------------------ Wyzie

const WYZIE_BASE = "https://sub.wyzie.io/search";
// The app waits about 35 s for the whole fallback. Lookups that used to run one after another
// (AniList, then catalogue, then absolute numbering: up to 30 s for anime episodes) now run in
// at most two parallel rounds so the reply always arrives before the app gives up.
const WYZIE_TIMEOUT_MS = 9000;
const SUBDL_TIMEOUT_MS = 9000;

async function searchWyzieIdentity(
  cfg: ApiSourceConfig,
  req: FallbackRequest,
  identity: "anilist" | "catalog",
  season = req.season,
  episode = req.episode,
): Promise<FallbackSubtitle[]> {
  const result = await withKeys<FallbackSubtitle[]>("wyzie", cfg.keys, async key => {
    const u = new URL(WYZIE_BASE);
    if (identity === "anilist") {
      u.searchParams.set("anilist", String(req.aniListId));
      if (req.type === "tv") {
        const animeEpisode = req.aniListEpisode || req.absoluteEpisode || episode;
        if (animeEpisode > 0) u.searchParams.set("episode", String(animeEpisode));
      }
    } else {
      const id = req.imdbId || (req.tmdbId ? String(req.tmdbId) : "");
      if (!id) return { ok: true, value: [] };
      u.searchParams.set("id", id);
      if (req.type === "tv") {
        u.searchParams.set("season", String(season));
        u.searchParams.set("episode", String(episode));
      }
    }
    u.searchParams.set("language", cfg.languages.join(","));
    u.searchParams.set("format", "srt,ass,vtt");
    // Wyzie searches only its default source unless told otherwise, and it widens to the other
    // sources only when that source has nothing at all. Anime episodes often have English there
    // and Arabic elsewhere, so the Arabic file was never returned. Ask every source the key may use.
    u.searchParams.set("source", "all");
    u.searchParams.set("key", key);
    const r = await fetch(u, { signal: AbortSignal.timeout(WYZIE_TIMEOUT_MS), headers: { Accept: "application/json" } });
    // Wyzie uses 404 for an unmapped anime id or an empty subtitle result. That is not a bad key.
    if (r.status === 404) {
      await r.body?.cancel();
      return { ok: true, value: [] };
    }
    if (r.status === 401 || r.status === 402 || r.status === 403 || r.status === 429) {
      await r.body?.cancel();
      return { ok: false, rotate: true };
    }
    if (!r.ok) {
      await r.body?.cancel();
      return { ok: false, rotate: false };
    }
    const data = await safeJson(r);
    const list = Array.isArray(data) ? data : [];
    const items: FallbackSubtitle[] = [];
    for (const s of list) {
      const url = typeof s?.url === "string" ? s.url : "";
      const lang = String(s?.language ?? "").toLowerCase().split("-")[0];
      if (!url.startsWith("https://") || !cfg.languages.includes(lang)) continue;
      if (s?.isHearingImpaired === true && list.some((o: any) => o?.language === s.language && !o?.isHearingImpaired)) continue;
      items.push({
        provider: "wyzie", language: lang, url,
        format: String(s?.format ?? "srt").toLowerCase(),
        release: String(s?.release ?? s?.media ?? "").slice(0, 120),
        archive: false, episode,
      });
    }
    return { ok: true, value: capPerLanguage(items, cfg.languages) };
  });
  return result ?? [];
}

export async function searchWyzie(cfg: ApiSourceConfig, req: FallbackRequest): Promise<FallbackSubtitle[]> {
  if (!cfg.enabled || !cfg.keys.length || !cfg.languages.length) return [];

  const results: FallbackSubtitle[][] = [];

  // Wyzie supports AniList ids directly. For sequels, the selected season's AniList id and
  // its local episode number are more accurate than the root series' TMDB SxxExx numbering.
  if (req.aniListId > 0) {
    results.push(await searchWyzieIdentity(cfg, req, "anilist", req.season, req.aniListEpisode || req.episode).catch(() => []));
    const merged = mergeSubtitleResults(cfg, ...results);
    if (hasEveryRequestedLanguage(merged, cfg.languages)) return merged;
  }

  // Catalogue (IMDb/TMDB SxxExx) and, for anime, absolute S01E<n> numbering run together in
  // one round. Do not stop merely because one requested language was found; Arabic may exist
  // only under the other numbering.
  const round: Promise<FallbackSubtitle[]>[] = [];
  if (req.imdbId || req.tmdbId > 0) {
    round.push(searchWyzieIdentity(cfg, req, "catalog", req.season, req.episode));
    if (req.isAnime && req.type === "tv" && req.absoluteEpisode > 0 &&
        (req.season !== 1 || req.absoluteEpisode !== req.episode)) {
      round.push(searchWyzieIdentity(cfg, req, "catalog", 1, req.absoluteEpisode));
    }
  }
  if (round.length) results.push(...await Promise.all(round.map(p => p.catch(() => []))));
  return mergeSubtitleResults(cfg, ...results);
}

// ------------------------------------------------------------------ SubDL

const SUBDL_BASE = "https://api.subdl.com/api/v1/subtitles";
const SUBDL_DL = "https://dl.subdl.com";
const SUBDL_LANG_NAMES: Record<string, string> = {
  arabic: "ar", english: "en", french: "fr", spanish: "es", turkish: "tr", german: "de",
  italian: "it", portuguese: "pt", russian: "ru", farsi_persian: "fa", persian: "fa", urdu: "ur",
  indonesian: "id", japanese: "ja", korean: "ko", chinese: "zh", malay: "ms", hindi: "hi",
};

const subdlLang = (s: any): string => {
  const code = String(s?.language ?? "").trim().toLowerCase();
  if (LANG_RE.test(code)) return code;
  const name = String(s?.lang ?? "").trim().toLowerCase().replace(/\s+/g, "_");
  return SUBDL_LANG_NAMES[name] ?? "";
};

const absUrl = (path: string) => {
  if (!path) return "";
  if (path.startsWith("https://")) return path;
  return path.startsWith("/") ? SUBDL_DL + path : `${SUBDL_DL}/${path}`;
};

async function searchSubdlEpisode(
  cfg: ApiSourceConfig,
  req: FallbackRequest,
  season: number,
  episode: number,
): Promise<FallbackSubtitle[]> {
  const result = await withKeys<FallbackSubtitle[]>("subdl", cfg.keys, async key => {
    const u = new URL(SUBDL_BASE);
    u.searchParams.set("api_key", key);
    if (req.imdbId) u.searchParams.set("imdb_id", req.imdbId);
    else if (req.tmdbId) u.searchParams.set("tmdb_id", String(req.tmdbId));
    else {
      u.searchParams.set("film_name", req.title);
      if (req.year) u.searchParams.set("year", req.year);
    }
    u.searchParams.set("type", req.type);
    if (req.type === "tv") {
      u.searchParams.set("season_number", String(season));
      u.searchParams.set("episode_number", String(episode));
    }
    u.searchParams.set("languages", cfg.languages.map(l => l.toUpperCase()).join(","));
    u.searchParams.set("subs_per_page", "10");
    u.searchParams.set("unpack", "1");
    const r = await fetch(u, { signal: AbortSignal.timeout(SUBDL_TIMEOUT_MS), headers: { Accept: "application/json" } });
    const data = await safeJson(r);
    const err = String(data?.error ?? data?.message ?? "").toLowerCase();
    if (r.status === 429 || r.status === 402) return { ok: false, rotate: true };
    if (r.status === 401 || (r.status === 403 && (err.includes("key") || err.includes("auth") || err.includes("limit")))) {
      return { ok: false, rotate: true };
    }
    if (!r.ok) return { ok: false, rotate: false };
    if (data?.status === false) {
      const quota = err.includes("limit") || err.includes("quota") || err.includes("api key") || err.includes("invalid key");
      return quota ? { ok: false, rotate: true } : { ok: true, value: [] };
    }
    const list = Array.isArray(data?.subtitles) ? data.subtitles : [];
    const items: FallbackSubtitle[] = [];
    for (const s of list) {
      const lang = subdlLang(s);
      if (!cfg.languages.includes(lang)) continue;
      let url = absUrl(String(s?.url ?? ""));
      let archive = true;
      if (req.type === "tv") {
        const ep = Number(s?.episode);
        const fullSeason = s?.full_season === true;
        // A single-episode subtitle for another episode is never the right file.
        if (!fullSeason && Number.isFinite(ep) && ep > 0 && ep !== episode) continue;
        const files = Array.isArray(s?.unpack_files) ? s.unpack_files : [];
        const match = files.find((f: any) => Number(f?.episode) === episode && (!f?.season || Number(f.season) === season));
        if (match?.url) {
          url = absUrl(String(match.url));
          archive = /\.(zip|rar)(\?|$)/i.test(url);
        }
      }
      if (!url.startsWith("https://")) continue;
      items.push({
        provider: "subdl", language: lang, url,
        format: "srt", release: String(s?.release_name ?? s?.name ?? "").slice(0, 120),
        archive, episode,
      });
    }
    return { ok: true, value: capPerLanguage(items, cfg.languages) };
  });
  return result ?? [];
}

export async function searchSubdl(cfg: ApiSourceConfig, req: FallbackRequest): Promise<FallbackSubtitle[]> {
  if (!cfg.enabled || !cfg.keys.length || !cfg.languages.length) return [];

  const needsAbsolute = req.type === "tv" && req.isAnime && req.absoluteEpisode > 0 &&
    !(req.season === 1 && req.absoluteEpisode === req.episode);
  if (!needsAbsolute) return await searchSubdlEpisode(cfg, req, req.season, req.episode);

  // Long-running anime are often catalogued as one continuous sequence (S01E<absolute>).
  // Both numberings run in parallel; merge by language so an English SxxExx result never
  // suppresses an Arabic S01E<absolute> one.
  const [standard, absolute] = await Promise.all([
    searchSubdlEpisode(cfg, req, req.season, req.episode).catch(() => []),
    searchSubdlEpisode(cfg, req, 1, req.absoluteEpisode).catch(() => []),
  ]);
  return mergeSubtitleResults(cfg, standard, absolute);
}

export async function resolveFallback(rawConfig: any, req: FallbackRequest): Promise<FallbackSubtitle[]> {
  const cfg = normalizeApiSources(rawConfig);

  // Only anime TV episodes use identity-priority lookup. Movies and regular series retain
  // the established parallel provider behavior below.
  if (req.isAnime && req.type === "tv" && req.animeSeriesPriority) {
    const stages: Array<{ name: string; request: FallbackRequest }> = [];
    if (req.tmdbId > 0) {
      stages.push({
        name: "TMDB",
        request: { ...req, imdbId: "", aniListId: 0, aniListEpisode: 0,
          imdbSeason: 0, imdbEpisode: 0, absoluteEpisode: 0 },
      });
    }
    if (req.imdbId) {
      stages.push({
        name: "IMDb",
        request: {
          ...req, tmdbId: 0, aniListId: 0, aniListEpisode: 0,
          season: req.imdbSeason > 0 ? req.imdbSeason : req.season,
          episode: req.imdbEpisode > 0 ? req.imdbEpisode : req.episode,
          absoluteEpisode: (req.imdbSeason > 0 && req.imdbEpisode > 0 &&
            (req.imdbSeason !== req.season || req.imdbEpisode !== req.episode))
            ? 0 : req.absoluteEpisode,
        },
      });
    }
    if (req.aniListId > 0 && req.aniListEpisode > 0) {
      stages.push({
        name: "AniList",
        request: { ...req, tmdbId: 0, imdbId: "", absoluteEpisode: 0 },
      });
    }

    const collected: FallbackSubtitle[] = [];
    const hasArabic = () => collected.some(item => item.language === "ar");
    for (const stage of stages) {
      const [wyzie, subdl] = await Promise.all([
        searchWyzie(cfg.wyzie, stage.request).catch(() => []),
        searchSubdl(cfg.subdl, stage.request).catch(() => []),
      ]);
      collected.push(...wyzie, ...subdl);
      console.log("Anime subtitle API stage", stage.name, {
        tmdb: stage.request.tmdbId > 0,
        imdb: Boolean(stage.request.imdbId),
        aniList: stage.request.aniListId > 0,
        results: wyzie.length + subdl.length,
        arabic: hasArabic(),
      });
      if (hasArabic()) break;
    }

    const unique = new Map<string, FallbackSubtitle>();
    for (const item of collected) unique.set(`${item.provider}|${item.language}|${item.url}`, item);
    const values = [...unique.values()];
    return [
      ...capPerLanguage(values.filter(item => item.provider === "wyzie"), cfg.wyzie.languages),
      ...capPerLanguage(values.filter(item => item.provider === "subdl"), cfg.subdl.languages),
    ];
  }

  const [w, s] = await Promise.all([
    searchWyzie(cfg.wyzie, req).catch(() => []),
    searchSubdl(cfg.subdl, req).catch(() => []),
  ]);
  return [...w, ...s];
}
