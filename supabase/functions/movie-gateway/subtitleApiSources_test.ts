import { resolveFallback, searchSubdl, searchWyzie, normalizeApiSources } from "./subtitleApiSources.ts";

const assert = (c: unknown, m: string) => { if (!c) throw new Error(m); };
const req = { tmdbId: 1429, imdbId: "", type: "tv" as const, season: 1, episode: 5, title: "", year: "" };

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
