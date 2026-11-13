import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { resolve } from 'node:path';

const workerPath = resolve(process.cwd(), 'worker/apix-movie-engine-3.js');
const workerSource = await readFile(workerPath, 'utf8');
const workerModule = await import(`data:text/javascript;base64,${Buffer.from(workerSource).toString('base64')}`);

// Request validation: movie, series and anime.
assert.equal(workerModule.validateMediaRequest({ type: 'movie', tmdbId: 278 }).ok, true);
assert.equal(workerModule.validateMediaRequest({ type: 'series', tmdbId: 1399, season: 1, episode: 2 }).ok, true);
assert.equal(workerModule.validateMediaRequest({ type: 'anime', aniListId: 21, season: 1, episode: 1 }).ok, true);
assert.equal(workerModule.validateMediaRequest({ type: 'series', tmdbId: 1399, season: 0, episode: 2 }).ok, false);
assert.equal(workerModule.validateMediaRequest({ type: 'movie' }).ok, false);

// Player config normalization: independent server properties remain independent.
const normalized = workerModule.normalizeSourceConfig({
  url: 'https://media.example/master.m3u8',
  name: 'Sample Movie',
  player: 'jw',
  headers: { 'User-Agent': 'APiX-Test', Referer: 'https://source.example/' },
  servers: [{
    id: 'fhd',
    name: 'FHD',
    url: 'https://media.example/fhd.m3u8',
    playerType: 'shaka',
    headers: { Origin: 'https://source.example' },
    drm: { scheme: 'clearkey', keyId: 'kid', key: 'key' },
  }],
  audioSources: [{ name: 'Arabic', url: 'https://media.example/audio-ar.aac' }],
  subtitleTracks: [{ name: 'Arabic', language: 'ar', mimeType: 'application/x-subrip', url: 'https://media.example/ar.srt' }],
  forcedAspectRatio: '16:9',
  lockAspectRatio: true,
  webViewOrientation: 'landscape',
}, 'Test Source');
assert.equal(normalized.ok, true);
assert.equal(normalized.config.player, 'jw');
assert.equal(normalized.config.servers[0].playerType, 'shaka');
assert.equal(normalized.config.headers.Referer, 'https://source.example/');
assert.equal(normalized.config.servers[0].headers.Origin, 'https://source.example');
assert.equal(normalized.config.servers[0].drm.keyId, 'kid');
assert.equal(normalized.config.audioSources[0].name, 'Arabic');
assert.equal(normalized.config.subtitleTracks[0].language, 'ar');
assert.equal(normalized.config.lockAspectRatio, true);
assert.equal(workerModule.normalizeSourceConfig({ url: 'javascript:alert(1)' }, 'Bad').ok, false);

// The Worker itself is considered complete if one or more of its internal extractors
// returned playable links; the eight failed adapters must not force Android to Worker 2.
assert.equal(workerModule.decideWorkerStatus(3, false), 'complete');
assert.equal(workerModule.decideWorkerStatus(0, false), 'exhausted');
assert.equal(workerModule.decideWorkerStatus(3, true), 'exhausted');

// Deployed Worker health and explicit exhausted response when no actual site adapter is registered.
const healthResponse = await workerModule.default.fetch(new Request('https://worker.test/health'));
const health = await healthResponse.json();
assert.equal(health.ok, true);
assert.equal(health.adapterCount, 0);

const resolveResponse = await workerModule.default.fetch(new Request('https://worker.test/v1/resolve', {
  method: 'POST',
  headers: { 'content-type': 'application/json' },
  body: JSON.stringify({ type: 'movie', tmdbId: 278, title: 'Example Movie' }),
}));
const resolveJson = await resolveResponse.json();
assert.equal(resolveJson.ok, true);
assert.equal(resolveJson.workerStatus, 'exhausted');
assert.equal(resolveJson.exhaustionReason, 'no_source_adapters_registered');
assert.deepEqual(resolveJson.results, []);

console.log('PASS: Movie Engine 3 Worker contract, ID validation, per-source config normalization, player metadata, headers, DRM, audio/subtitles, URL safety, health and failover response.');
