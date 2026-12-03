import worker from "./index.js";
import assert from "node:assert/strict";

const originalFetch = globalThis.fetch;
const upstreamPaths = [];
const vidyQueries = [];
globalThis.fetch = async (input) => {
  const url = new URL(String(input));
  upstreamPaths.push(`${url.hostname}${url.pathname}`);
  if (url.hostname === "subtitles.vidy.st") {
    vidyQueries.push({
      id: url.searchParams.get("id"),
      season: url.searchParams.get("season"),
      episode: url.searchParams.get("episode"),
    });
  }
  if (url.hostname === "opensubtitles-v3.strem.io") {
    return new Response(JSON.stringify({ subtitles: [
      { id: "os-ar-1", url: "https://files.example/ar-main.srt", lang: "ara", label: "Arabic release" },
      { id: "os-en-1", url: "https://files.example/en-main.srt", lang: "eng", label: "English release" }
    ] }), { status: 200, headers: { "content-type": "application/json" } });
  }
  if (url.hostname === "subtitles.vidy.st") {
    return new Response(JSON.stringify([
      { id: "vidy-ar-2", url: "https://subtitles.vidy.st/download?id=abc", language: "ar", display: "Arabic", format: "ssa", fileName: "episode.srt", downloadCount: 200 },
      { id: "vidy-ar-duplicate", url: "https://files.example/ar-main.srt", language: "ar", display: "Arabic", format: "srt", fileName: "episode.srt", downloadCount: 100 }
    ]), { status: 200, headers: { "content-type": "application/json" } });
  }
  if (url.hostname === "subdl.example") {
    return new Response(JSON.stringify({ subtitles: [
      { id: "subdl-ar", url: "https://files.example/subdl-ar.vtt", lang: "ara", label: "Arabic 2" }
    ] }), { status: 200, headers: { "content-type": "application/json" } });
  }
  return new Response("not mocked", { status: 500 });
};

try {
  const request = new Request("https://worker.example/v1/subtitles?imdbId=tt0903747&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20");
  const response = await worker.fetch(request, { SUBDL_STREMIO_MANIFEST_URL: "https://subdl.example/user-config/manifest.json" }, {});
  assert.equal(response.status, 200);
  const data = await response.json();
  assert.equal(data.ok, true);
  assert.equal(data.request.imdbId, "tt0903747");
  assert.ok(upstreamPaths.includes("opensubtitles-v3.strem.io/subtitles/series/tt0903747:1:1.json"), "series endpoint must follow the Stremio resource route");
  assert.ok(data.languagesFound.includes("ar"));
  assert.ok(data.languagesFound.includes("en"));
  assert.equal(data.complete, true);
  assert.ok(data.providers.some(x => x.id === "subdl-stremio" && x.ok));
  assert.ok(data.subtitles.some(x => x.language === "ar" && x.mimeType === "application/x-subrip"));
  assert.equal(new Set(data.subtitles.map(x => `${x.language}|${x.url}`)).size, data.subtitles.length);
  // Verify the movie route too; this prevents accidentally appending wildcard suffixes.
  upstreamPaths.length = 0;
  const movieRequest = new Request("https://worker.example/v1/subtitles?imdbId=tt0111161&type=movie&languages=ar,en");
  const movieResponse = await worker.fetch(movieRequest, {}, {});
  assert.equal(movieResponse.status, 200);
  assert.ok(upstreamPaths.includes("opensubtitles-v3.strem.io/subtitles/movie/tt0111161.json"), "movie endpoint must follow the Stremio resource route");
  // TMDB-only anime must not be rejected as an invalid IMDb id, and absolute numbering
  // must cause a second S01E<absolute> provider lookup.
  vidyQueries.length = 0;
  const animeRequest = new Request("https://worker.example/v1/subtitles?imdbId=16498&tmdbId=16498&type=series&season=2&episode=8&absoluteEpisode=56&languages=ar,en");
  const animeResponse = await worker.fetch(animeRequest, {}, {});
  assert.equal(animeResponse.status, 200);
  const animeData = await animeResponse.json();
  assert.equal(animeData.ok, true);
  assert.equal(animeData.request.imdbId, "16498");
  assert.ok(vidyQueries.some(q => q.season === "2" && q.episode === "8"), "normal episode query");
  assert.ok(vidyQueries.some(q => q.season === "1" && q.episode === "56"), "absolute episode query");
  console.log("Worker tests passed:", data.subtitles.length, "subtitles", data.languagesFound.join(","));
} finally {
  globalThis.fetch = originalFetch;
}
