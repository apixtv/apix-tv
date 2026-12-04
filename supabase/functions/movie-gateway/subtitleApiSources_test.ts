import { resolveFallback, searchSubdl, searchWyzie, normalizeApiSources } from "./subtitleApiSources.ts";

const assert = (c: unknown, m: string) => { if (!c) throw new Error(m); };
const req = {
  tmdbId: 1429, imdbId: "", type: "tv" as const, season: 1, episode: 5,
  title: "", year: "", isAnime: false, aniListId: 0, aniListEpisode: 0, absoluteEpisode: 0,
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
