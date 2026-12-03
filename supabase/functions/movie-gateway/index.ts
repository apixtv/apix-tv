import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.0";
import { normalizeMovieEngine3 } from "./movieEngine3.ts";
import { parseFallbackRequest, publicApiSources, resolveFallback } from "./subtitleApiSources.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-device-id"
};

const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { ...cors, "Content-Type": "application/json", "Cache-Control": "no-store" }
  });

// Public-safe subtitle engine settings: only switches, HTTPS root Worker URLs, languages, limits.
const safeSubtitleEngines = (raw: any) => {
  const r = raw && typeof raw === "object" ? raw : {};
  const urls: string[] = [];
  for (const u of Array.isArray(r.worker?.urls) ? r.worker.urls : []) {
    try {
      const x = new URL(String(u).trim());
      if (x.protocol !== "https:" || x.username || x.password || x.search || x.hash) continue;
      const v = `${x.origin}${x.pathname.replace(/\/+$/, "")}`;
      if (!urls.includes(v)) urls.push(v);
    } catch { /* skip */ }
  }
  const langs = (Array.isArray(r.requiredLanguages) ? r.requiredLanguages : [])
    .map((l: unknown) => String(l).trim().toLowerCase())
    .filter((l: string) => /^[a-z]{2,3}$/.test(l));
  const max = Number(r.maxPerLanguage);
  return {
    internal: { enabled: r.internal?.enabled !== false },
    worker: { enabled: r.worker?.enabled === true, urls: urls.slice(0, 5) },
    requiredLanguages: langs.length ? [...new Set(langs)] : ["ar", "en"],
    maxPerLanguage: Number.isFinite(max) && max >= 1 ? Math.min(Math.floor(max), 40) : 20,
  };
};

Deno.serve(async req => {
  if (req.method === "OPTIONS") return reply({});
  if (req.method !== "POST") return reply({ error: "method" }, 405);
  try {
    const url = Deno.env.get("SUPABASE_URL");
    const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    if (!url || !key) return reply({ error: "unavailable" }, 503);
    const db = createClient(url, key);
    const body = await req.json();

    // 1. Public config endpoint (does not require VIP account)
    if (body.action === "config") {
      const { data: configRow, error: configError } = await db
        .from("system_settings")
        .select("value")
        .eq("key", "movies_config")
        .maybeSingle();
      if (configError) throw configError;
      const config = configRow?.value || {};
      return reply({
        config: {
          enabled: config.enabled !== false,
          timpdEnabled: config.timpdEnabled !== false,
          vidyEnabled: config.vidyEnabled !== false,
          vixsrcEnabled: config.vixsrcEnabled !== false,
          cinemaOsEnabled: config.cinemaOsEnabled !== false,
          animeSource1Enabled: config.animeSource1Enabled !== false,
          animeSource2Enabled: config.animeSource2Enabled !== false,
          playerType: config.playerType || config.player_type || "engine1",
          timpdKeys: [],
          providers: config.providers || [],
          subtitleEngines: safeSubtitleEngines(config.subtitleEngines),
          subtitleApiSources: publicApiSources(config.subtitleApiSources),
          movieEngine3: normalizeMovieEngine3(config.movieEngine3)
        }
      });
    }

    // 2. TMDB metadata proxy (does not require VIP account, needs timpd enabled)
    if (body.action === "metadata") {
      const { data: configRow, error: configError } = await db
        .from("system_settings")
        .select("value")
        .eq("key", "movies_config")
        .maybeSingle();
      if (configError) throw configError;
      const config = configRow?.value || {};
      if (config.enabled === false || config.timpdEnabled === false) return reply({ error: "disabled" }, 403);
      const path = typeof body.path === "string" ? body.path : "";
      if (!/^\/3\/(discover\/(movie|tv)|search\/multi|collection\/\d+|movie\/\d+(\/external_ids)?|tv\/\d+(\/(season\/\d+|external_ids))?)(\?|$)/.test(path)) {
        return reply({ error: "invalid_path" }, 400);
      }
      const keys = Array.isArray(config.timpdKeys) ? config.timpdKeys : [];
      for (const token of keys) {
        const target = new URL("https://api.themoviedb.org" + path);
        target.searchParams.set("language", body.language === "ar-SA" ? "ar-SA" : "en-US");
        target.searchParams.set("include_adult", "false");
        const bearer = String(token).startsWith("ey");
        if (!bearer) target.searchParams.set("api_key", token);
        const response = await fetch(target, {
          headers: bearer ? { Authorization: "Bearer " + token } : {},
          signal: AbortSignal.timeout(12000)
        });
        if (response.ok) return reply({ metadata: await response.json() });
      }
      return reply({ error: "metadata_unavailable" }, 503);
    }

    // 2b. SubDL / Wyzie subtitle fallback. The app calls it only after its own engines found
    // no Arabic subtitle. Keys stay here; the reply carries subtitle URLs only.
    if (body.action === "subtitle_fallback") {
      if (!(req.headers.get("x-device-id") || "").trim()) return reply({ error: "device_required" }, 400);
      const fallbackReq = parseFallbackRequest(body);
      if (!fallbackReq) return reply({ error: "invalid_request" }, 400);
      const { data: configRow, error: configError } = await db
        .from("system_settings")
        .select("value")
        .eq("key", "movies_config")
        .maybeSingle();
      if (configError) throw configError;
      const config = configRow?.value || {};
      if (config.enabled === false) return reply({ error: "disabled" }, 403);
      const subtitles = await resolveFallback(config.subtitleApiSources, fallbackReq);
      return reply({ subtitles });
    }

    // 3. Authenticated VIP endpoints (account, favorites, add, remove)
    const code = typeof body.code === "string" ? body.code.trim().toLowerCase() : "";
    const device = typeof body.device_id === "string" ? body.device_id.trim().toLowerCase() : "";
    if (!code || !device) return reply({ error: "account_required" }, 401);
    const { data: row, error } = await db
      .from("system_settings")
      .select("value")
      .eq("key", "vip_access_accounts")
      .maybeSingle();
    if (error) throw error;
    const accounts = Array.isArray(row?.value?.accounts) ? row.value.accounts : [];
    const account = accounts.find((a: Record<string, unknown>) => String(a.code || "").trim().toLowerCase() === code);
    const expires = Date.parse(account?.expires_at || "");
    const devices = Array.isArray(account?.linked_devices) ? account.linked_devices : [];
    const linked = devices.find((d: Record<string, unknown>) => String(d.device_id || "").toLowerCase() === device);
    if (!account?.active || (Number.isFinite(expires) && expires < Date.now()) || !linked || linked.banned) {
      return reply({ error: "unauthorized" }, 403);
    }

    if (body.action === "account") {
      return reply({
        active: true,
        device_count: devices.length,
        max_devices: account.max_devices,
        expires_at: Number.isFinite(expires) ? new Date(expires).toISOString() : null
      });
    }

    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(code));
    const accountKey = Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, "0")).join("");

    if (body.action === "favorites") {
      const { data, error } = await db
        .from("vip_movie_favorites")
        .select("item")
        .eq("account_key", accountKey)
        .order("updated_at", { ascending: false });
      if (error) throw error;
      return reply({ items: (data || []).map(r => r.item) });
    }

    if (body.action === "add" || body.action === "remove") {
      const item = body.item;
      if (!item || typeof item.id !== "string" || item.id.length > 200 || !["MOVIE", "SERIES", "ANIME"].includes(item.kind)) {
        return reply({ error: "invalid_item" }, 400);
      }
      if (JSON.stringify(item).length > 20000) return reply({ error: "item_too_large" }, 400);
      const result = body.action === "remove"
        ? await db.from("vip_movie_favorites").delete().eq("account_key", accountKey).eq("item_id", item.id)
        : await db.from("vip_movie_favorites").upsert({
            account_key: accountKey,
            item_id: item.id,
            kind: item.kind,
            item: item,
            updated_at: new Date().toISOString()
          });
      if (result.error) throw result.error;
      return reply({ success: true });
    }

    return reply({ error: "invalid_action" }, 400);
  } catch (_) {
    return reply({ error: "server_error" }, 500);
  }
});
