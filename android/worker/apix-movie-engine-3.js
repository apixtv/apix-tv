/**
 * APiX Movie Engine 3 — Cloudflare Worker orchestrator
 * -----------------------------------------------------------------------------
 * One Worker endpoint -> many in-code source adapters -> one JSON response with
 * a separate config object for every successful source.
 *
 * No KV / D1 / R2 / Durable Objects / npm packages are required.
 * This Worker returns playback metadata only. It NEVER proxies video bytes.
 *
 * IMPORTANT FOR THIS PROJECT SNAPSHOT:
 * The latest Android archive did not include the website extractor add-on code
 * (Top Cinema / Fasel / Akwam / etc.). SOURCE_ADAPTERS is therefore intentionally
 * empty. Add each real, authorized website adapter in this file before deploying
 * it for production. Do not mistake the working API shell for working site scrapers.
 */

const API_PREFIX = "/v1/resolve";
const MAX_REQUEST_BYTES = 64 * 1024;
const MAX_RESPONSE_ITEMS = 30;
const MAX_ADAPTERS = 10;
const MAX_CONCURRENCY = 5;
const MAX_TOTAL_MS = 14_000;
const DEFAULT_ADAPTER_TIMEOUT_MS = 6_000;
const MAX_HEADER_COUNT = 50;
const MAX_HEADER_VALUE_LENGTH = 8_192;

// -----------------------------------------------------------------------------
// 1) Source adapters — put the real website-specific scraping functions here.
// Each resolve(request, tools) must return ONE player's source config object:
// { url, name, player, backupUrl, subtitleUrl, headers, drm, servers,
//   audioSources, forcedAspectRatio, lockAspectRatio, webViewOrientation }
//
// Example adapter shape (not an implemented site; replace the body with the
// actual source add-on logic and authorized endpoints):
// {
//   id: "topcinema",
//   name: "Top Cinema",
//   enabled: true,
//   timeoutMs: 6000,
//   resolve: async (media, tools) => {
//     const page = await tools.fetchText("https://YOUR-OWN-SOURCE.example/search?...", {
//       headers: { Referer: "https://YOUR-OWN-SOURCE.example/" }
//     });
//     const streamUrl = ...; // implement the source's real extraction sequence
//     return { url: streamUrl, name: media.title, player: "native", headers: {} };
//   }
// }
//
// Keep adapters in priority order. Each adapter is isolated: one adapter's error
// does not cancel the other source adapters.
// -----------------------------------------------------------------------------
const SOURCE_ADAPTERS = [
  // Add real adapters here after porting their implementation from the source
  // add-on files. Do not insert placeholder URLs or fabricated playback links.
];

// -----------------------------------------------------------------------------
// 2) HTTP entry point
// -----------------------------------------------------------------------------
export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }

    if (request.method === "GET" && url.pathname === "/health") {
      return jsonResponse({
        schemaVersion: 1,
        ok: true,
        provider: "apix-movie-engine-3",
        version: "1.0.0",
        endpoint: API_PREFIX,
        adapterCount: SOURCE_ADAPTERS.filter((x) => x && x.enabled !== false).length,
        adapters: SOURCE_ADAPTERS.filter((x) => x && x.enabled !== false).map((x) => ({
          id: String(x.id || ""),
          name: String(x.name || x.id || ""),
        })),
        note: SOURCE_ADAPTERS.length === 0
          ? "No website adapters have been installed yet. The API shell is healthy, extraction is not configured."
          : undefined,
      });
    }

    if (request.method !== "POST" || url.pathname !== API_PREFIX) {
      return jsonResponse({
        schemaVersion: 1,
        ok: false,
        error: "not_found",
        message: "Use POST /v1/resolve or GET /health",
      }, 404);
    }

    let media;
    try {
      const declaredLength = Number(request.headers.get("content-length") || 0);
      if (declaredLength > MAX_REQUEST_BYTES) {
        return jsonResponse({ schemaVersion: 1, ok: false, error: "request_too_large" }, 413);
      }
      const raw = await request.text();
      if (new TextEncoder().encode(raw).byteLength > MAX_REQUEST_BYTES) {
        return jsonResponse({ schemaVersion: 1, ok: false, error: "request_too_large" }, 413);
      }
      media = JSON.parse(raw);
    } catch {
      return jsonResponse({ schemaVersion: 1, ok: false, error: "invalid_json" }, 400);
    }

    const validation = validateMediaRequest(media);
    if (!validation.ok) {
      return jsonResponse({
        schemaVersion: 1,
        ok: false,
        error: "invalid_request",
        message: validation.message,
        retryable: false,
      }, 400);
    }

    const adapters = SOURCE_ADAPTERS
      .filter((adapter) => adapter && adapter.enabled !== false && typeof adapter.resolve === "function")
      .slice(0, MAX_ADAPTERS);

    if (adapters.length === 0) {
      // Report exhausted so Android can try Worker 2. Health still distinguishes
      // a deployed Worker from one that actually contains source adapters.
      return jsonResponse({
        schemaVersion: 1,
        ok: true,
        provider: "apix-movie-engine-3",
        workerStatus: "exhausted",
        exhausted: true,
        exhaustionReason: "no_source_adapters_registered",
        request: compactRequest(media),
        summary: { total: 0, success: 0, partial: 0, failed: 0, links: 0 },
        results: [],
        failures: [],
      }, 200);
    }

    const startedAt = Date.now();
    const deadline = startedAt + MAX_TOTAL_MS;
    const results = [];
    const failures = [];
    let nextIndex = 0;
    let exhaustedByBudget = false;

    const runnerCount = Math.min(MAX_CONCURRENCY, adapters.length);
    const runners = Array.from({ length: runnerCount }, async () => {
      while (true) {
        const index = nextIndex++;
        if (index >= adapters.length) return;
        const adapter = adapters[index];
        if (Date.now() >= deadline) {
          exhaustedByBudget = true;
          return;
        }

        const adapterId = safeIdentifier(adapter.id, `source-${index + 1}`);
        const adapterName = safeText(adapter.name || adapter.id || `Source ${index + 1}`, 100);
        const timeoutMs = clampNumber(adapter.timeoutMs, 1_000, 8_000, DEFAULT_ADAPTER_TIMEOUT_MS);
        const remainingMs = Math.max(500, deadline - Date.now());
        const controller = new AbortController();
        const tools = createTools(controller.signal, Math.min(timeoutMs, remainingMs), adapter.allowedHosts || []);

        try {
          const rawResult = await withTimeout(
            Promise.resolve(adapter.resolve(media, tools)),
            Math.min(timeoutMs, remainingMs),
            () => controller.abort(),
          );
          const configCandidate = rawResult && typeof rawResult === "object" && rawResult.config
            ? rawResult.config
            : rawResult;
          const normalized = normalizeSourceConfig(configCandidate, adapterName);
          if (!normalized.ok) {
            failures.push({ sourceId: adapterId, sourceName: adapterName, error: normalized.error });
            results.push({ sourceId: adapterId, sourceName: adapterName, status: "failed", error: normalized.error });
          } else {
            results.push({
              sourceId: adapterId,
              sourceName: adapterName,
              status: rawResult?.partial === true ? "partial" : "success",
              config: normalized.config,
            });
          }
        } catch (error) {
          const message = safeText(error?.message || "source_adapter_failed", 240);
          failures.push({ sourceId: adapterId, sourceName: adapterName, error: message });
          results.push({ sourceId: adapterId, sourceName: adapterName, status: "failed", error: message });
        }
      }
    });

    await Promise.all(runners);
    results.sort((a, b) => adapters.findIndex((x) => String(x.id) === a.sourceId) - adapters.findIndex((x) => String(x.id) === b.sourceId));

    const successful = results.filter((x) => x.status === "success").length;
    const partial = results.filter((x) => x.status === "partial").length;
    const failed = results.filter((x) => x.status === "failed").length;
    const linkCount = results.reduce((count, entry) => count + countPlayableUrls(entry.config), 0);

    // A partial result is a successful Worker response. Android must display these
    // source configs and must NOT jump to Worker 2 merely because some adapters failed.
    // If there are no playable sources, mark this Worker exhausted so Android tries
    // the next configured Worker URL.
    const workerStatus = decideWorkerStatus(linkCount, exhaustedByBudget);
    const workerExhausted = workerStatus === "exhausted";

    return jsonResponse({
      schemaVersion: 1,
      ok: true,
      provider: "apix-movie-engine-3",
      workerStatus,
      exhausted: workerExhausted,
      exhaustionReason: exhaustedByBudget ? "execution_budget_reached" : (linkCount === 0 ? "no_playable_sources_found" : null),
      request: compactRequest(media),
      worker: {
        adapterTotal: adapters.length,
        adapterCompleted: results.length,
        exhausted: workerExhausted,
      },
      summary: { total: adapters.length, success: successful, partial, failed, links: linkCount },
      results,
      failures,
      elapsedMs: Date.now() - startedAt,
    });
  },
};

// -----------------------------------------------------------------------------
// 3) Request and source-result contracts
// -----------------------------------------------------------------------------
export function validateMediaRequest(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) return { ok: false, message: "JSON object required" };
  const type = String(input.type || input.kind || "").toLowerCase();
  if (!["movie", "series", "anime"].includes(type)) return { ok: false, message: "type must be movie, series or anime" };
  const tmdbId = positiveInteger(input.tmdbId);
  const aniListId = positiveInteger(input.aniListId);
  const imdbId = String(input.imdbId || "").trim();
  if (!tmdbId && !aniListId && !/^tt\d{5,12}$/i.test(imdbId)) {
    return { ok: false, message: "At least one valid tmdbId, aniListId or imdbId is required" };
  }
  if (type !== "movie") {
    if (!positiveInteger(input.season) || !positiveInteger(input.episode)) {
      return { ok: false, message: "season and episode must be positive integers for series/anime" };
    }
  }
  return { ok: true };
}

export function normalizeSourceConfig(input, sourceName = "External source") {
  if (!input || typeof input !== "object" || Array.isArray(input)) return { ok: false, error: "source_config_missing" };
  const config = structuredCloneSafe(input);
  const servers = Array.isArray(config.servers)
    ? config.servers.map((server, index) => normalizeServer(server, index)).filter(Boolean).slice(0, MAX_RESPONSE_ITEMS)
    : [];
  const url = safeMediaUrl(config.url);
  const variants = Array.isArray(config.variants)
    ? config.variants.map((variant, index) => normalizeVariant(variant, index)).filter(Boolean).slice(0, MAX_RESPONSE_ITEMS)
    : [];
  const normalized = {
    url: url || servers.find((server) => server.url)?.url || variants[0]?.url || "",
    name: safeText(config.name || sourceName, 160),
    player: normalizePlayer(config.player || config.playerType || config.actionType),
    backupUrl: safeOptionalMediaUrl(config.backupUrl),
    subtitleUrl: safeOptionalMediaUrl(config.subtitleUrl),
    headers: sanitizeHeaders({ ...(config.customHeaders || {}), ...(config.headers || {}) }),
    drm: normalizeDrm(config.drm),
    type: normalizeMediaType(config.type || config.mimeType, url || servers[0]?.url || variants[0]?.url || ""),
    quality: clampNumber(config.quality, 0, 4320, 0),
    qualityLabel: safeText(config.qualityLabel || "", 80) || undefined,
    servers,
    variants,
    audioSources: normalizeTracks(config.audioSources, "audio"),
    subtitleTracks: normalizeTracks(config.subtitleTracks, "subtitle"),
    forcedAspectRatio: safeText(config.forcedAspectRatio || "", 16) || undefined,
    lockAspectRatio: config.lockAspectRatio === true,
    webViewOrientation: ["landscape", "portrait", "sensor"].includes(String(config.webViewOrientation || "").toLowerCase())
      ? String(config.webViewOrientation).toLowerCase()
      : undefined,
    drmLicenseHeaders: sanitizeHeaders(config.drmLicenseHeaders),
  };

  if (!hasPlayableUrl(normalized)) return { ok: false, error: "source_has_no_playable_http_url" };
  // Keep only the known APiX playback contract fields. Extractor-specific extra data
  // should be translated to these fields by the source adapter rather than leaked.
  return { ok: true, config: omitEmpty(normalized) };
}

function normalizeServer(input, index) {
  if (!input || typeof input !== "object" || Array.isArray(input)) return null;
  const variants = Array.isArray(input.variants)
    ? input.variants.map((v, i) => normalizeVariant(v, i)).filter(Boolean).slice(0, MAX_RESPONSE_ITEMS)
    : [];
  const url = safeMediaUrl(input.url) || variants[0]?.url || "";
  if (!url && variants.length === 0) return null;
  return omitEmpty({
    id: safeIdentifier(input.id, `server-${index + 1}`),
    name: safeText(input.name || `Server ${index + 1}`, 120),
    url,
    playerType: normalizePlayer(input.player || input.playerType || input.actionType),
    headers: sanitizeHeaders({ ...(input.customHeaders || {}), ...(input.headers || {}) }),
    drm: normalizeDrm(input.drm),
    quality: clampNumber(input.quality, 0, 4320, 0),
    type: normalizeMediaType(input.type || input.mimeType, url),
    variants,
    backupUrl: safeOptionalMediaUrl(input.backupUrl),
    subtitleUrl: safeOptionalMediaUrl(input.subtitleUrl),
    audioSources: normalizeTracks(input.audioSources, "audio"),
    subtitleTracks: normalizeTracks(input.subtitleTracks, "subtitle"),
    forcedAspectRatio: safeText(input.forcedAspectRatio || "", 16) || undefined,
    lockAspectRatio: input.lockAspectRatio === true,
    webViewOrientation: safeText(input.webViewOrientation || "", 16) || undefined,
    drmLicenseHeaders: sanitizeHeaders(input.drmLicenseHeaders),
  });
}

function normalizeVariant(input, index) {
  if (!input || typeof input !== "object" || Array.isArray(input)) return null;
  const url = safeMediaUrl(input.url);
  if (!url) return null;
  return omitEmpty({
    name: safeText(input.name || `Quality ${index + 1}`, 80),
    url,
    quality: clampNumber(input.quality, 0, 4320, 0),
    type: normalizeMediaType(input.type || input.mimeType, url),
    headers: sanitizeHeaders({ ...(input.customHeaders || {}), ...(input.headers || {}) }),
    drm: normalizeDrm(input.drm),
  });
}

function normalizeDrm(input) {
  if (!input || typeof input !== "object") return undefined;
  const scheme = safeText(input.scheme || "clearkey", 32).toLowerCase();
  const licenseUrl = safeOptionalMediaUrl(input.licenseUrl);
  const keyId = safeText(input.keyId || "", 256) || undefined;
  const key = safeText(input.key || "", 256) || undefined;
  if (!licenseUrl && !keyId && !key) return undefined;
  return omitEmpty({ scheme, keyId, key, licenseUrl });
}

function normalizeTracks(input, kind) {
  if (!Array.isArray(input)) return [];
  return input.map((track, index) => {
    if (!track || typeof track !== "object") return null;
    const url = safeMediaUrl(track.url);
    if (!url) return null;
    const row = {
      name: safeText(track.name || `${kind === "audio" ? "Audio" : "Subtitle"} ${index + 1}`, 100),
      url,
      headers: sanitizeHeaders(track.headers),
    };
    if (kind === "subtitle") {
      row.language = safeText(track.language || "und", 24);
      row.mimeType = safeText(track.mimeType || "", 100);
    }
    return omitEmpty(row);
  }).filter(Boolean).slice(0, MAX_RESPONSE_ITEMS);
}

// -----------------------------------------------------------------------------
// 4) Safe network helpers for future site adapters
// -----------------------------------------------------------------------------
function createTools(signal, timeoutMs, allowedHosts) {
  const hostRules = Array.isArray(allowedHosts) ? allowedHosts.map((x) => String(x).toLowerCase()) : [];
  async function requestText(rawUrl, options = {}) {
    const response = await safeFetch(rawUrl, {
      method: options.method || "GET",
      headers: sanitizeHeaders(options.headers),
      body: options.body,
      signal,
      timeoutMs: Math.min(timeoutMs, clampNumber(options.timeoutMs, 500, timeoutMs, timeoutMs)),
      allowedHosts: hostRules,
    });
    if (!response.ok) throw new Error(`upstream_http_${response.status}`);
    const text = await readLimitedText(response, 2 * 1024 * 1024);
    return { text, url: response.url, status: response.status, headers: response.headers };
  }
  return {
    fetchText: async (url, options = {}) => (await requestText(url, options)).text,
    fetchJson: async (url, options = {}) => {
      const result = await requestText(url, options);
      try { return JSON.parse(result.text); }
      catch { throw new Error("upstream_invalid_json"); }
    },
    requestText,
  };
}

async function readLimitedText(response, limitBytes) {
  const reader = response.body?.getReader();
  if (!reader) return "";
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > limitBytes) {
        await reader.cancel();
        throw new Error("upstream_response_too_large");
      }
      chunks.push(value);
    }
  } finally {
    try { reader.releaseLock(); } catch {}
  }
  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) { merged.set(chunk, offset); offset += chunk.byteLength; }
  return new TextDecoder().decode(merged);
}

async function safeFetch(rawUrl, options) {
  let current = safeMediaUrl(rawUrl);
  if (!current) throw new Error("unsafe_upstream_url");
  const method = String(options.method || "GET").toUpperCase();
  if (!["GET", "HEAD", "POST"].includes(method)) throw new Error("unsupported_upstream_method");
  const timeoutController = new AbortController();
  const timer = setTimeout(() => timeoutController.abort("upstream_timeout"), options.timeoutMs || DEFAULT_ADAPTER_TIMEOUT_MS);
  const abort = () => timeoutController.abort(options.signal?.reason || "adapter_aborted");
  options.signal?.addEventListener("abort", abort, { once: true });
  try {
    for (let hop = 0; hop <= 4; hop++) {
      const parsed = new URL(current);
      if (!hostAllowed(parsed.hostname, options.allowedHosts)) throw new Error("upstream_host_not_allowlisted");
      const response = await fetch(current, {
        method,
        headers: options.headers,
        body: method === "GET" || method === "HEAD" ? undefined : options.body,
        redirect: "manual",
        signal: timeoutController.signal,
      });
      if (![301, 302, 303, 307, 308].includes(response.status)) return response;
      const location = response.headers.get("location");
      if (!location || hop === 4) throw new Error("upstream_redirect_limit");
      current = new URL(location, current).toString();
    }
    throw new Error("upstream_redirect_limit");
  } finally {
    clearTimeout(timer);
    options.signal?.removeEventListener("abort", abort);
  }
}

function hostAllowed(host, allowList) {
  // Adapters must explicitly declare the source host(s) they are allowed to query.
  if (!allowList.length) return false;
  const candidate = String(host).toLowerCase();
  return allowList.some((rule) => candidate === rule || candidate.endsWith(`.${rule}`));
}

// -----------------------------------------------------------------------------
// 5) Shared validation / serialization helpers
// -----------------------------------------------------------------------------
function compactRequest(input) {
  const type = String(input.type || input.kind || "movie").toLowerCase();
  return {
    tmdbId: positiveInteger(input.tmdbId) || null,
    imdbId: /^tt\d{5,12}$/i.test(String(input.imdbId || "")) ? String(input.imdbId) : null,
    aniListId: positiveInteger(input.aniListId) || null,
    type,
    season: type === "movie" ? null : positiveInteger(input.season),
    episode: type === "movie" ? null : positiveInteger(input.episode),
    title: safeText(input.title || "", 200),
    year: positiveInteger(input.year) || null,
  };
}

function hasPlayableUrl(config) {
  return Boolean(config.url || config.variants?.length || config.servers?.some((server) => server.url || server.variants?.length));
}
function countPlayableUrls(config) {
  if (!config) return 0;
  let count = config.url ? 1 : 0;
  count += config.variants?.length || 0;
  for (const server of config.servers || []) count += (server.url ? 1 : 0) + (server.variants?.length || 0);
  return count;
}

/** A partial Worker response is complete as long as at least one playable source exists.
 * Internal adapter failures alone must not cause Android to jump to the next Worker.
 */
export function decideWorkerStatus(playableLinkCount, budgetExhausted = false) {
  return budgetExhausted || Number(playableLinkCount) <= 0 ? "exhausted" : "complete";
}
function safeMediaUrl(raw) {
  if (typeof raw !== "string" || !raw.trim() || raw.length > 8_192) return "";
  try {
    const url = new URL(raw.trim());
    if (!["http:", "https:"].includes(url.protocol) || !url.hostname || url.username || url.password) return "";
    if (isPrivateHost(url.hostname)) return "";
    return url.toString();
  } catch { return ""; }
}
function safeOptionalMediaUrl(raw) { return safeMediaUrl(raw) || undefined; }
function isPrivateHost(host) {
  const h = String(host).toLowerCase();
  return h === "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
    h === "0.0.0.0" || h === "127.0.0.1" || h === "::1" ||
    /^10\./.test(h) || /^192\.168\./.test(h) || /^172\.(1[6-9]|2\d|3[01])\./.test(h) ||
    /^169\.254\./.test(h);
}
function sanitizeHeaders(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) return {};
  const entries = Object.entries(input).slice(0, MAX_HEADER_COUNT);
  const output = {};
  for (const [rawName, rawValue] of entries) {
    const name = String(rawName);
    const value = String(rawValue ?? "");
    if (!/^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,128}$/.test(name)) continue;
    if (value.length > MAX_HEADER_VALUE_LENGTH || /[\r\n]/.test(value)) continue;
    output[name] = value;
  }
  return output;
}
function normalizePlayer(raw) {
  const player = String(raw || "native").toLowerCase();
  if (["jw", "jw_web"].includes(player)) return "jw";
  if (["shaka", "shaka_web", "hybrid", "webview"].includes(player)) return "shaka";
  return "native";
}
function normalizeMediaType(raw, url) {
  const value = String(raw || "").toLowerCase();
  const path = String(url || "").split("?")[0].toLowerCase();
  if (value.includes("dash") || value.includes("mpd") || path.endsWith(".mpd")) return "dash";
  if (value.includes("hls") || value.includes("mpegurl") || value.includes("m3u8") || path.endsWith(".m3u8")) return "hls";
  return "video";
}
function safeIdentifier(value, fallback) {
  const text = String(value || fallback).trim().slice(0, 100);
  return /^[A-Za-z0-9._:-]+$/.test(text) ? text : String(fallback).slice(0, 100);
}
function safeText(value, max = 200) {
  return String(value ?? "").replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, "").slice(0, max).trim();
}
function positiveInteger(value) {
  const n = Number(value);
  return Number.isSafeInteger(n) && n > 0 ? n : 0;
}
function clampNumber(value, min, max, fallback) {
  const n = Number(value);
  return Number.isFinite(n) ? Math.min(max, Math.max(min, n)) : fallback;
}
function structuredCloneSafe(value) {
  try { return JSON.parse(JSON.stringify(value)); }
  catch { return {}; }
}
function omitEmpty(input) {
  const output = {};
  for (const [key, value] of Object.entries(input)) {
    if (value === undefined || value === null) continue;
    if (Array.isArray(value) && value.length === 0) continue;
    if (value && typeof value === "object" && !Array.isArray(value) && Object.keys(value).length === 0) continue;
    output[key] = value;
  }
  return output;
}
function withTimeout(promise, timeoutMs, onTimeout) {
  let timer;
  return Promise.race([
    promise,
    new Promise((_, reject) => {
      timer = setTimeout(() => {
        try { onTimeout?.(); } catch {}
        reject(new Error("source_timeout"));
      }, timeoutMs);
    }),
  ]).finally(() => clearTimeout(timer));
}
function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization, X-APiX-Engine",
    "Access-Control-Max-Age": "86400",
  };
}
function jsonResponse(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      ...corsHeaders(),
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}
