/**
 * APiX Subtitle Worker API v1
 * Deploy as a Cloudflare Worker. No npm dependencies are required.
 *
 * Required public route:
 *   GET /v1/subtitles?imdbId=tt0111161&type=movie&languages=ar,en
 *   GET /health
 *
 * Optional Worker secret:
 *   SUBDL_STREMIO_MANIFEST_URL = the configured/private SubDL Stremio manifest URL
 *   (keep it as a Cloudflare secret; never put it in the Android app or public panel JSON).
 */

const VERSION = "1.1.0";
const MAX_UPSTREAM_BYTES = 4 * 1024 * 1024;
const DEFAULT_LANGUAGES = ["ar", "en"];
const MAX_PER_LANGUAGE = 40;
const UPSTREAM_TIMEOUT_MS = 12_000;
const VIDY_UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36";

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept",
  "Access-Control-Max-Age": "86400",
};

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS_HEADERS });

    if (url.pathname === "/" || url.pathname === "/health") {
      return json({ ok: true, name: "APiX Subtitle Worker", apiVersion: 1, version: VERSION, endpoint: "/v1/subtitles" });
    }

    if (url.pathname !== "/v1/subtitles") {
      return json({ ok: false, error: "not_found", message: "Use /v1/subtitles" }, 404);
    }
    if (request.method !== "GET") return json({ ok: false, error: "method_not_allowed" }, 405);

    // The Android client may have only a TMDB id (AniList-only anime frequently has no IMDb id).
    // Keep the public query name for compatibility, but accept either a real IMDb id or numeric TMDB id.
    const imdbId = (url.searchParams.get("imdbId") || url.searchParams.get("id") || url.searchParams.get("tmdbId") || "").trim().toLowerCase();
    const aniListId = clampInt(url.searchParams.get("aniListId"), 0, 100000000, 0);
    const aniListEpisode = clampInt(url.searchParams.get("aniListEpisode"), 0, 100000, 0);
    const hasCatalogId = /^tt\d{5,12}$/.test(imdbId) || /^\d{1,10}$/.test(imdbId);
    const hasAniListIdentity = aniListId > 0 && aniListEpisode > 0;
    if (!hasCatalogId && !hasAniListIdentity) {
      return json({ ok: false, error: "invalid_content_id", message: "A valid IMDb/TMDB id or AniList ID + episode is required" }, 400);
    }

    let type = (url.searchParams.get("type") || "movie").trim().toLowerCase();
    if (type === "anime") type = "series";
    if (!["movie", "series"].includes(type)) return json({ ok: false, error: "invalid_type" }, 400);

    const season = Number(url.searchParams.get("season") || 0);
    const episode = Number(url.searchParams.get("episode") || 0);
    const absoluteEpisode = Number(url.searchParams.get("absoluteEpisode") || 0);
    if (type === "series" && (!Number.isInteger(season) || season < 1 || !Number.isInteger(episode) || episode < 1) && !hasAniListIdentity) {
      return json({ ok: false, error: "invalid_episode", message: "Series requests require positive season and episode, or AniList ID + episode" }, 400);
    }
    if (type !== "series" && hasAniListIdentity) {
      return json({ ok: false, error: "invalid_anilist_identity", message: "AniList identity is supported for series only" }, 400);
    }
    if (type === "series" && absoluteEpisode !== 0 && (!Number.isInteger(absoluteEpisode) || absoluteEpisode < 1 || absoluteEpisode > 100000)) {
      return json({ ok: false, error: "invalid_absolute_episode" }, 400);
    }

    const requestedLanguages = (url.searchParams.get("languages") || DEFAULT_LANGUAGES.join(","))
      .split(",").map(normalizeLanguage).filter(Boolean);
    const languages = [...new Set(requestedLanguages)].slice(0, 12);
    if (!languages.length) return json({ ok: false, error: "invalid_languages" }, 400);
    const maxPerLanguage = clampInt(url.searchParams.get("maxPerLanguage"), 1, MAX_PER_LANGUAGE, 20);

    const requestInfo = {
      imdbId, aniListId: type === "series" ? aniListId : 0,
      aniListEpisode: type === "series" ? aniListEpisode : 0,
      type, season: type === "series" ? season : null,
      episode: type === "series" ? episode : null, languages, maxPerLanguage,
    };

    // Anime catalogues disagree on numbering. Query the selected S/E first, then (when
    // different) S01E<absoluteEpisode>. The outward response schema stays unchanged.
    const lookupVariants = [requestInfo];
    if (type === "series" && absoluteEpisode > 0 && (season !== 1 || episode !== absoluteEpisode)) {
      lookupVariants.push({ ...requestInfo, season: 1, episode: absoluteEpisode });
    }

    // Providers are independent. One failure must not hide successful results from another.
    const jobs = [];
    if (type === "series" && hasAniListIdentity && env.WYZIE_API_KEY) {
      jobs.push({ id: "wyzie-anilist", run: () => fetchWyzieAniList(requestInfo, env.WYZIE_API_KEY) });
    }
    for (let i = 0; i < lookupVariants.length; i++) {
      const lookup = lookupVariants[i];
      const suffix = i === 0 ? "" : "-absolute-s01e" + lookup.episode;
      if (/^tt\d{5,12}$/.test(lookup.imdbId)) {
        jobs.push({ id: "opensubtitles-v3" + suffix, run: () => fetchOpenSubtitlesV3(lookup) });
      }
      if (/^(tt\d{5,12}|\d{1,10})$/.test(lookup.imdbId)) {
        jobs.push({ id: "vidy" + suffix, run: () => fetchVidy(lookup) });
      }
      if (env.SUBDL_STREMIO_MANIFEST_URL && /^tt\d{5,12}$/.test(lookup.imdbId)) {
        jobs.push({ id: "subdl-stremio" + suffix, run: () => fetchSubdlAddon(lookup, env.SUBDL_STREMIO_MANIFEST_URL) });
      }
    }

    const settled = await Promise.allSettled(jobs.map(job => job.run()));
    const providerResults = settled.map((entry, index) => {
      const id = jobs[index].id;
      if (entry.status === "fulfilled") return { id, ok: true, count: entry.value.length, subtitles: entry.value };
      return { id, ok: false, count: 0, subtitles: [], error: safeError(entry.reason) };
    });

    const merged = new Map();
    for (const provider of providerResults) {
      for (const subtitle of provider.subtitles) {
        if (!languages.includes(subtitle.language)) continue;
        const key = `${subtitle.language}|${subtitle.url}`;
        if (!merged.has(key)) merged.set(key, subtitle);
      }
    }

    const subtitles = rankSubtitles([...merged.values()], languages, maxPerLanguage);
    const languagesFound = [...new Set(subtitles.map(item => item.language))];
    const missingLanguages = languages.filter(lang => !languagesFound.includes(lang));
    const successfulProviders = providerResults.filter(item => item.ok).length;

    // 502 only when every upstream provider failed. HTTP 200 with an empty/partial list is a
    // valid search result; the Android engine can then continue to the next Worker URL.
    if (successfulProviders === 0) {
      return json({
        schemaVersion: 1, ok: false, error: "all_upstreams_failed", request: requestInfo,
        providers: providerResults.map(({ subtitles: _s, ...rest }) => rest), subtitles: [],
        languagesFound: [], missingLanguages: languages,
      }, 502);
    }

    return json({
      schemaVersion: 1,
      ok: true,
      provider: "apix-subtitle-worker",
      version: VERSION,
      request: requestInfo,
      providers: providerResults.map(({ subtitles: _s, ...rest }) => rest),
      subtitles,
      languagesFound,
      missingLanguages,
      complete: missingLanguages.length === 0,
    }, 200, { "Cache-Control": "public, max-age=90, stale-while-revalidate=180" });
  },
};

async function fetchOpenSubtitlesV3(req) {
  // OpenSubtitles v3 Stremio resource IDs require IMDb ids; do not send a TMDB id as an IMDb id.
  if (!/^tt\d{5,12}$/.test(req.imdbId)) return [];
  // For episode queries its video id is imdb:season:episode.
  const videoId = req.type === "movie" ? req.imdbId : `${req.imdbId}:${req.season}:${req.episode}`;
  const path = `/subtitles/${req.type}/${videoId}.json`;
  const data = await fetchJson(`https://opensubtitles-v3.strem.io${path}`, {
    headers: { "Accept": "application/json", "User-Agent": "APiX-SubtitleWorker/1.0" },
  });
  return normalizeRows(data, "opensubtitles-v3", req.languages);
}

async function fetchSubdlAddon(req, configuredManifestUrl) {
  // The configured Stremio addon expects IMDb video IDs. TMDB-only requests still use Vidy
  // and the paid-key SubDL/Wyzie gateway; never construct a fake IMDb resource id here.
  if (!/^tt\d{5,12}$/.test(req.imdbId)) return [];
  // Store the configured/private manifest URL as a Cloudflare secret. It may contain a user
  // configuration segment/API key and must never be returned to the Android client.
  const manifest = new URL(configuredManifestUrl);
  if (manifest.protocol !== "https:") throw new Error("SubDL manifest must use HTTPS");
  if (!/\/manifest\.json\/?$/i.test(manifest.pathname)) throw new Error("SUBDL_STREMIO_MANIFEST_URL must end with /manifest.json");
  manifest.pathname = manifest.pathname.replace(/\/manifest\.json\/?$/i, "").replace(/\/$/, "");
  const videoId = req.type === "movie" ? req.imdbId : `${req.imdbId}:${req.season}:${req.episode}`;
  const endpoint = new URL(`${manifest.pathname}/subtitles/${req.type}/${videoId}.json`, manifest.origin);
  const data = await fetchJson(endpoint.toString(), {
    headers: { "Accept": "application/json", "User-Agent": "APiX-SubtitleWorker/1.0" },
  });
  return normalizeRows(data, "subdl-stremio", req.languages);
}

async function fetchWyzieAniList(req, apiKey) {
  if (!req.aniListId || !req.aniListEpisode || !apiKey) return [];
  const endpoint = new URL("https://sub.wyzie.io/search");
  endpoint.searchParams.set("anilist", String(req.aniListId));
  endpoint.searchParams.set("episode", String(req.aniListEpisode));
  endpoint.searchParams.set("language", req.languages.join(","));
  endpoint.searchParams.set("format", "srt,ass,vtt");
  endpoint.searchParams.set("source", "all");
  endpoint.searchParams.set("key", apiKey);
  const data = await fetchJson(endpoint.toString(), {
    headers: { "Accept": "application/json", "User-Agent": "APiX-SubtitleWorker/1.0" },
  });
  return normalizeRows(data, "wyzie", req.languages);
}

async function fetchVidy(req) {
  if (!/^(tt\d{5,12}|\d{1,10})$/.test(req.imdbId)) return [];
  const endpoint = new URL("https://subtitles.vidy.st/search");
  endpoint.searchParams.set("id", req.imdbId);
  if (req.type === "series") {
    endpoint.searchParams.set("season", String(req.season));
    endpoint.searchParams.set("episode", String(req.episode));
  }
  const data = await fetchJson(endpoint.toString(), {
    headers: {
      "Accept": "application/json,text/plain,*/*",
      "Accept-Encoding": "identity",
      "Accept-Language": "ar,en;q=0.9",
      "User-Agent": VIDY_UA,
      "Origin": "https://www.vidy.st",
      "Referer": "https://www.vidy.st/",
    },
  });
  return normalizeRows(data, "vidy", req.languages);
}

async function fetchJson(url, init = {}) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort("upstream_timeout"), UPSTREAM_TIMEOUT_MS);
  try {
    const response = await fetch(url, { ...init, method: "GET", redirect: "follow", signal: controller.signal });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const length = Number(response.headers.get("content-length") || 0);
    if (length > MAX_UPSTREAM_BYTES) throw new Error("upstream_response_too_large");
    const text = await response.text();
    if (new TextEncoder().encode(text).byteLength > MAX_UPSTREAM_BYTES) throw new Error("upstream_response_too_large");
    return JSON.parse(text);
  } finally {
    clearTimeout(timer);
  }
}

function normalizeRows(payload, provider, requestedLanguages) {
  const rows = Array.isArray(payload)
    ? payload
    : Array.isArray(payload?.subtitles) ? payload.subtitles
    : Array.isArray(payload?.results) ? payload.results
    : Array.isArray(payload?.items) ? payload.items
    : Array.isArray(payload?.data) ? payload.data
    : Array.isArray(payload?.tracks) ? payload.tracks
    : Array.isArray(payload?.data?.subtitles) ? payload.data.subtitles
    : [];

  const output = [];
  for (const row of rows) {
    if (!row || typeof row !== "object") continue;
    const language = normalizeLanguage(row.language ?? row.lang ?? row.languageCode ?? row.langCode ?? row.display ?? row.displayLanguage);
    if (!language || !requestedLanguages.includes(language)) continue;

    const directUrl = typeof row.url === "string" ? row.url.trim() : typeof row.downloadUrl === "string" ? row.downloadUrl.trim() : "";
    if (!isPublicHttpsUrl(directUrl)) continue;

    const format = detectFormat(directUrl, row.fileName ?? row.filename, row.format, row.mimeType ?? row.mime);
    const mimeType = toMimeType(format);
    const displayLanguage = language === "ar" ? "Arabic" : language === "en" ? "English" : language;
    const headers = provider === "vidy" ? {
      "User-Agent": VIDY_UA,
      "Origin": "https://www.vidy.st",
      "Referer": "https://www.vidy.st/",
      "Accept-Encoding": "identity",
    } : {};

    output.push({
      id: String(row.id ?? row.subtitleId ?? `${provider}:${hashText(directUrl)}`),
      url: directUrl,
      language,
      displayLanguage,
      format,
      mimeType,
      release: cleanString(row.release ?? row.label ?? row.name ?? row.fileName),
      source: provider,
      downloadCount: safeNumber(row.downloadCount ?? row.downloads),
      trusted: Boolean(row.isTrusted ?? row.trusted ?? false),
      hearingImpaired: Boolean(row.isHearingImpaired ?? false),
      headers,
    });
  }
  return output;
}

function normalizeLanguage(value) {
  const raw = String(value ?? "").trim().toLowerCase().replaceAll("_", "-");
  const token = raw.split("-")[0];
  if (["ar", "ara", "arb", "arab", "arabic"].includes(token)) return "ar";
  if (["en", "eng", "english"].includes(token)) return "en";
  if (["fa", "per", "fas"].includes(token)) return "fa";
  if (["he", "heb", "iw"].includes(token)) return "he";
  if (["zh", "zho", "chi"].includes(token)) return "zh";
  if (token.length === 2 || token.length === 3) return token;
  return null;
}

function detectFormat(url, fileName, declaredFormat, mime) {
  const allowed = new Set(["srt", "vtt", "ass", "ssa", "ttml", "dfxp", "smi", "sami"]);
  const urlExt = extensionFrom(url);
  const fileExt = extensionFrom(String(fileName ?? ""));
  const mimeExt = formatFromMime(String(mime ?? ""));
  const declared = String(declaredFormat ?? "").toLowerCase().replace(/^\./, "");
  // A fileName extension outranks a contradictory format field (Vidy has returned such records).
  return [urlExt, fileExt, mimeExt, declared].find(ext => allowed.has(ext)) || "srt";
}
function extensionFrom(value) {
  try {
    const path = value.startsWith("http") ? new URL(value).pathname : value;
    const match = path.toLowerCase().match(/\.([a-z0-9]{2,5})$/);
    return match ? match[1] : "";
  } catch { return ""; }
}
function formatFromMime(value) {
  const mime = value.toLowerCase().split(";")[0].trim();
  return ({ "application/x-subrip": "srt", "application/srt": "srt", "text/srt": "srt", "text/vtt": "vtt", "text/x-ssa": "ssa", "text/x-ass": "ass", "application/ttml+xml": "ttml" })[mime] || "";
}
function toMimeType(format) {
  return ({ srt: "application/x-subrip", vtt: "text/vtt", ass: "text/x-ssa", ssa: "text/x-ssa", ttml: "application/ttml+xml", dfxp: "application/ttml+xml", smi: "application/smil+xml", sami: "application/smil+xml" })[format] || "text/plain";
}
function isPublicHttpsUrl(value) {
  try {
    const url = new URL(value);
    if (url.protocol !== "https:" || !url.hostname || url.username || url.password) return false;
    const host = url.hostname.toLowerCase();
    if (host === "localhost" || host.endsWith(".localhost") || host === "127.0.0.1" || host === "::1") return false;
    return true;
  } catch { return false; }
}
function rankSubtitles(items, languages, maxPerLanguage) {
  const output = [];
  for (const language of languages) {
    const group = items.filter(item => item.language === language);
    group.sort((a, b) => Number(b.trusted) - Number(a.trusted) || b.downloadCount - a.downloadCount);
    const seen = new Set();
    for (const item of group) {
      if (seen.has(item.url)) continue;
      seen.add(item.url);
      output.push(item);
      if (group.length && output.filter(row => row.language === language).length >= maxPerLanguage) break;
    }
  }
  return output;
}
function clampInt(value, min, max, fallback) {
  const number = Number(value);
  return Number.isInteger(number) ? Math.max(min, Math.min(max, number)) : fallback;
}
function safeNumber(value) {
  const number = Number(value);
  return Number.isFinite(number) && number > 0 ? Math.floor(number) : 0;
}
function cleanString(value) {
  return String(value ?? "").replace(/[\u0000-\u001F]/g, " ").replace(/\s+/g, " ").trim().slice(0, 300);
}
function hashText(value) {
  // Stable tiny FNV-1a identifier; not used for security.
  let hash = 2166136261;
  for (let i = 0; i < value.length; i++) hash = Math.imul(hash ^ value.charCodeAt(i), 16777619);
  return (hash >>> 0).toString(16);
}
function safeError(error) {
  const message = String(error?.message ?? error ?? "upstream_error");
  return message.slice(0, 160);
}
function json(payload, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}
