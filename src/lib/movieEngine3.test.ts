import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { normalizeMovieEngine3, readMovieWorkerHealth, movieWorkerHealthUrl, validateMovieWorker } from './movieEngine3';

describe('Movie Engine 3 config', () => {
  it('preserves a single exact worker URL through JSON roundtrip', () => {
    const c = normalizeMovieEngine3({ enabled: true, workers: ['https://download.qpis.workers.dev/'] });
    expect(normalizeMovieEngine3(JSON.parse(JSON.stringify(c))).workers).toEqual(['https://download.qpis.workers.dev/']);
  });
  it('keeps three workers in admin priority order', () => {
    expect(normalizeMovieEngine3({ workers: ['https://first.workers.dev/', 'https://second.workers.dev/', 'https://third.workers.dev/'] }).workers)
      .toEqual(['https://first.workers.dev/', 'https://second.workers.dev/', 'https://third.workers.dev/']);
  });
  it('persists disabled without removing worker URLs', () => {
    const c = normalizeMovieEngine3({ enabled: false, workers: ['https://first.workers.dev/'] });
    expect(c.enabled).toBe(false); expect(c.workers).toHaveLength(1);
  });
  it('only forwards public allowlisted settings', () => {
    expect(normalizeMovieEngine3({ secretKey: 'private', enabled: true, workers: ['http://bad.test', 'https://user:pass@bad.test', 'https://safe.workers.dev/?token=private', 'https://safe.workers.dev/video.m3u8', 'https://127.0.0.1/', 'https://safe.workers.dev/'], maxAttemptsPerWorker: 99 }))
      .toEqual({ enabled: true, workers: ['https://safe.workers.dev/'], maxAttemptsPerWorker: 2, timeoutMs: 18000, maxTotalMs: 60000 });
  });
  it('rejects invalid worker schemes', () => { expect(() => validateMovieWorker('http://worker.test')).toThrow(); });
  it('distinguishes healthy empty adapters from configured adapters and invalid health', () => {
    expect(readMovieWorkerHealth({ ok: true, adapterCount: 0 })).toBe(0);
    expect(readMovieWorkerHealth({ ok: true, adapterCount: 3 })).toBe(3);
    expect(() => readMovieWorkerHealth({ ok: false })).toThrow();
    expect(movieWorkerHealthUrl('https://worker.test/v1/resolve')).toBe('https://worker.test/health');
  });
  it('uses exactly the same sanitization in gateway and admin', () => {
    expect(readFileSync('supabase/functions/movie-gateway/movieEngine3.ts', 'utf8')).toBe(readFileSync('src/lib/movieEngine3.ts', 'utf8'));
  });
});