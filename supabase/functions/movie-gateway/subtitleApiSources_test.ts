import { resolveFallback, searchSubdl, searchWyzie, normalizeApiSources } from "./subtitleApiSources.ts";

const assert = (c: unknown, m: string) => { if (!c) throw new Error(m); };
const req = {
  tmdbId: 1429, imdbId: "", type: "tv" as const, season: 1, episode: 5,
  imdbSeason: 0, imdbEpisode: 0,
  title: "", year: "", isAnime: false, animeSeriesPriority: false,
  aniListId: 0, aniListEpisode: 0, absoluteEpisode: 0,
};

Deno.test("wyzie rotates to the next key only on quota and caps two per language", async () => {
  const seen: string[] = [];
  const orig = globalThis.fetch;
  globalThis.fetch = (async (input: URL) => {
    const key = new URL(String(input)).searchParams.get("key")!;
    seen.push(key);
    if (key === "k1") return new Response("{}", { status: 429 });
    const list = [1, 2, 3].map(i => ({ url: `https://sub.wyzie.io/c/${i}`, language: "ar", format: "srt" }))
      .concat([{ url: "https://sub.wyzie.io/c/en", language: "en", format: "srt" }]);
    return new Response(JSON.stringify(list), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await searchWyzie({ enabled: true, keys: ["k1", "k2", "k3"], languages: ["ar"] }, req);
    assert(seen.join() === "k1,k2", "rotation order " + seen.join());
    assert(out.length === 2 && out.every(s => s.language === "ar"), "cap/lang");
    seen.length = 0;
    await searchWyzie({ enabled: true, keys: ["k1", "k2"], languages: ["ar"] }, req);
    assert(seen.join() === "k2", "exhausted key skipped for the day: " + seen.join());
  } finally { globalThis.fetch = orig; }
});

Deno.test("subdl keeps only selected languages and the requested episode", async () => {
  const orig = globalThis.fetch;
  globalThis.fetch = (async () => new Response(JSON.stringify({
    status: true,
    subtitles: [
      { language: "AR", url: "/subtitle/1.zip", episode: 4 },
      { language: "AR", url: "/subtitle/2.zip", episode: 5 },
      { language: "EN", url: "/subtitle/3.zip", episode: 5 },
      { language: "AR", url: "/subtitle/4.zip", full_season: true, unpack_files: [{ episode: 5, season: 1, url: "/subtitle/4/e5.srt" }] },
      { language: "AR", url: "/subtitle/5.zip", episode: 5 },
    ],
  }), { status: 200 })) as typeof fetch;
  try {
    const out = await searchSubdl({ enabled: true, keys: ["s1"], languages: ["ar"] }, req);
    assert(out.length === 2, "two arabic: " + JSON.stringify(out));
    assert(out[0].url === "https://dl.subdl.com/subtitle/2.zip" && out[0].archive, "zip");
    assert(out[1].url === "https://dl.subdl.com/subtitle/4/e5.srt" && !out[1].archive, "unpacked");
  } finally { globalThis.fetch = orig; }
});


Deno.test("Wyzie searches by the selected AniList entry and its local episode", async () => {
  const orig = globalThis.fetch;
  const requested: URL[] = [];
  globalThis.fetch = (async input => {
    requested.push(new URL(String(input)));
    return new Response(JSON.stringify([
      { url: "https://sub.wyzie.io/c/anime-ar", language: "ar", format: "ass" },
    ]), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await searchWyzie(
      { enabled: true, keys: ["anime-key"], languages: ["ar"] },
      { ...req, isAnime: true, aniListId: 21, aniListEpisode: 5, absoluteEpisode: 56, season: 2, episode: 8 },
    );
    assert(out.length === 1 && out[0].episode === 5, "AniList result uses entry-local episode");
    assert(requested.length === 1, "one AniList search is enough when it succeeds");
    const query = requested[0]!;
    assert(query.searchParams.get("anilist") === "21", "AniList ID sent");
    assert(query.searchParams.get("episode") === "5", "mapped episode sent");
    assert(!query.searchParams.has("id") && !query.searchParams.has("season"), "do not mix AniList id with TMDB season");
  } finally { globalThis.fetch = orig; }
});

Deno.test("Wyzie merges AniList and catalogue results when a language is still missing", async () => {
  const orig = globalThis.fetch;
  const attempted: URL[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    attempted.push(url);
    const language = url.searchParams.has("anilist") ? "en" : "ar";
    return new Response(JSON.stringify([
      { url: `https://sub.wyzie.io/c/${language}`, language, format: "srt" },
    ]), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await searchWyzie(
      { enabled: true, keys: ["merge-key"], languages: ["ar", "en"] },
      { ...req, isAnime: true, aniListId: 21, aniListEpisode: 5, absoluteEpisode: 56, season: 2, episode: 8 },
    );
    assert(attempted.length === 3, "AniList, then catalogue and absolute lookups run if languages are missing: " + attempted.length);
    assert(attempted.slice(1).every(u => u.searchParams.get("source") === "all"), "every Wyzie source is searched");
    assert(out.some(s => s.language === "ar") && out.some(s => s.language === "en"), "merge requested languages");
  } finally { globalThis.fetch = orig; }
});

Deno.test("SubDL retries anime with absolute episode numbering", async () => {
  const orig = globalThis.fetch;
  const attempts: string[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    attempts.push(url.searchParams.get("season_number") + ":" + url.searchParams.get("episode_number"));
    const subtitles = url.searchParams.get("episode_number") === "56"
      ? [{ language: "AR", url: "/subtitle/56.zip", episode: 56 }]
      : [];
    return new Response(JSON.stringify({ status: true, subtitles }), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await searchSubdl(
      { enabled: true, keys: ["s-anime"], languages: ["ar"] },
      { ...req, isAnime: true, aniListId: 21, aniListEpisode: 5, absoluteEpisode: 56, season: 2, episode: 8 },
    );
    assert(attempts.join(",") === "2:8,1:56", "relative and absolute lookups were attempted: " + attempts.join(","));
    assert(out.length === 1 && out[0].episode === 56, "absolute episode returned for archive selection");
  } finally { globalThis.fetch = orig; }
});

Deno.test("SubDL absolute lookup fills a language missing from regular season lookup", async () => {
  const orig = globalThis.fetch;
  const attempts: string[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    const episode = url.searchParams.get("episode_number") || "";
    attempts.push(episode);
    const language = episode === "56" ? "AR" : "EN";
    return new Response(JSON.stringify({
      status: true,
      subtitles: [{ language, url: `/subtitle/${episode}.zip`, episode: Number(episode) }],
    }), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await searchSubdl(
      { enabled: true, keys: ["s-merge"], languages: ["ar", "en"] },
      { ...req, isAnime: true, aniListId: 21, aniListEpisode: 5, absoluteEpisode: 56, season: 2, episode: 8 },
    );
    assert(attempts.join(",") === "8,56", "both episode numberings attempted");
    assert(out.some(s => s.language === "ar") && out.some(s => s.language === "en"), "merge Arabic and English results");
  } finally { globalThis.fetch = orig; }
});

Deno.test("disabled sources make no request", async () => {
  const orig = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = (async () => { calls++; return new Response("[]"); }) as typeof fetch;
  try {
    const out = await resolveFallback({ wyzie: { enabled: false, keys: ["a"] }, subdl: { enabled: true, keys: [] } }, req);
    assert(out.length === 0 && calls === 0, "no calls");
    assert(normalizeApiSources(undefined).wyzie.languages.join() === "ar", "default ar");
  } finally { globalThis.fetch = orig; }
});

Deno.test("anime paid fallback searches TMDB, mapped IMDb, then AniList until Arabic is found", async () => {
  const orig = globalThis.fetch;
  const attempts: string[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    if (url.hostname === "sub.wyzie.io") {
      if (url.searchParams.has("anilist")) {
        attempts.push("anilist:" + url.searchParams.get("anilist") + ":" + url.searchParams.get("episode"));
        return new Response(JSON.stringify([
          { url: "https://sub.wyzie.io/c/anime-ar", language: "ar", format: "ass" },
        ]), { status: 200 });
      }
      const id = url.searchParams.get("id") || "";
      attempts.push((/^tt/.test(id) ? "imdb:" : "tmdb:") + id + ":" +
        url.searchParams.get("season") + ":" + url.searchParams.get("episode"));
      return new Response(JSON.stringify([
        { url: "https://sub.wyzie.io/c/" + id + "-en", language: "en", format: "srt" },
      ]), { status: 200 });
    }
    if (url.hostname === "api.subdl.com") {
      const id = url.searchParams.get("imdb_id") || url.searchParams.get("tmdb_id") || "title";
      attempts.push("subdl:" + id + ":" + url.searchParams.get("season_number") + ":" + url.searchParams.get("episode_number"));
      return new Response(JSON.stringify({ status: true, subtitles: [] }), { status: 200 });
    }
    throw new Error("Unexpected URL " + url);
  }) as typeof fetch;

  try {
    const out = await resolveFallback({
      wyzie: { enabled: true, keys: ["anime-key"], languages: ["ar", "en"] },
      subdl: { enabled: true, keys: ["subdl-key"], languages: ["ar", "en"] },
    }, {
      ...req,
      tmdbId: 1429,
      imdbId: "tt2560140",
      season: 1,
      episode: 25,
      imdbSeason: 2,
      imdbEpisode: 13,
      title: "Solo Leveling",
      year: "2024",
      isAnime: true,
      animeSeriesPriority: true,
      aniListId: 21,
      aniListEpisode: 13,
      absoluteEpisode: 25,
    });

    assert(out.some(item => item.language === "ar"), "AniList Arabic result returned");
    assert(attempts[0] === "tmdb:1429:1:25", "TMDB stage is first: " + attempts.join(","));
    assert(attempts.some(value => value === "imdb:tt2560140:2:13"), "IMDb uses Cinemeta-mapped S2E13");
    assert(attempts.some(value => value === "subdl:tt2560140:2:13"), "SubDL uses mapped IMDb numbering");
    assert(attempts.some(value => value === "anilist:21:13"), "AniList uses entry-local episode");
    assert(attempts.indexOf("anilist:21:13") > attempts.findIndex(value => value.startsWith("imdb:")),
      "AniList stage runs after IMDb");
  } finally {
    globalThis.fetch = orig;
  }
});

Deno.test("anime paid fallback stops after Arabic is found at the TMDB stage", async () => {
  const orig = globalThis.fetch;
  const attempts: string[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    if (url.hostname === "sub.wyzie.io") {
      attempts.push(url.searchParams.get("id") || "anilist");
      return new Response(JSON.stringify([
        { url: "https://sub.wyzie.io/c/tmdb-ar", language: "ar", format: "srt" },
      ]), { status: 200 });
    }
    if (url.hostname === "api.subdl.com") {
      attempts.push("subdl");
      return new Response(JSON.stringify({ status: true, subtitles: [] }), { status: 200 });
    }
    throw new Error("Unexpected URL " + url);
  }) as typeof fetch;
  try {
    const out = await resolveFallback({
      wyzie: { enabled: true, keys: ["key"], languages: ["ar"] },
      subdl: { enabled: true, keys: ["sub"], languages: ["ar"] },
    }, {
      ...req, isAnime: true, animeSeriesPriority: true, imdbId: "tt2560140", aniListId: 21,
      aniListEpisode: 5, title: "Solo Leveling", imdbSeason: 2, imdbEpisode: 13,
    });
    assert(out.some(item => item.language === "ar"), "TMDB Arabic returned");
    assert(attempts.length === 2 && attempts.includes("1429") && attempts.includes("subdl"),
      "later identities must not be queried: " + attempts.join(","));
  } finally {
    globalThis.fetch = orig;
  }
});

Deno.test("legacy anime fallback (including iOS) does not opt into Android staged identity order", async () => {
  const orig = globalThis.fetch;
  const requested: URL[] = [];
  globalThis.fetch = (async input => {
    const url = new URL(String(input));
    requested.push(url);
    return new Response(JSON.stringify([
      { url: "https://sub.wyzie.io/c/legacy-ar", language: "ar", format: "srt" },
    ]), { status: 200 });
  }) as typeof fetch;
  try {
    const out = await resolveFallback({
      wyzie: { enabled: true, keys: ["legacy-key"], languages: ["ar"] },
      subdl: { enabled: false, keys: [], languages: ["ar"] },
    }, {
      ...req, isAnime: true, animeSeriesPriority: false,
      aniListId: 21, aniListEpisode: 5,
    });
    assert(out.some(item => item.language === "ar"), "legacy AniList subtitle returned");
    assert(requested.length === 1, "legacy direct AniList lookup remains one request");
    assert(requested[0].searchParams.get("anilist") === "21", "legacy request starts with AniList");
    assert(!requested[0].searchParams.has("id"), "legacy path does not start a TMDB stage");
  } finally {
    globalThis.fetch = orig;
  }
});
