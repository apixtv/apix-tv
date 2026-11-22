import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { normalizeMovieEngine3, validateSourceRepository } from './movieEngine3';

describe('Movie Engine 3 Vega repository config', () => {
  it('accepts a public GitHub repository root', () => {
    expect(validateSourceRepository('https://github.com/Zenda-Cross/vega-providers'))
      .toBe('https://github.com/Zenda-Cross/vega-providers');
    expect(validateSourceRepository('https://github.com/example/sources.git/'))
      .toBe('https://github.com/example/sources');
  });
  it('rejects raw files, non-GitHub hosts, HTTP and embedded credentials', () => {
    expect(() => validateSourceRepository('http://github.com/example/sources')).toThrow();
    expect(() => validateSourceRepository('https://evil.example/sources')).toThrow();
    expect(() => validateSourceRepository('https://user:pass@github.com/example/sources')).toThrow();
    expect(() => validateSourceRepository('https://raw.githubusercontent.com/example/sources/main/manifest.json')).toThrow();
    expect(() => validateSourceRepository('https://github.com/example/sources/tree/main')).toThrow();
  });
  it('normalizes multiple public repositories, the legacy single URL, and the show switch', () => {
    expect(normalizeMovieEngine3({
      enabled: true,
      sourceRepositoryUrls: [
        'https://github.com/Zenda-Cross/vega-providers',
        'https://github.com/example/second-source',
        'https://github.com/Zenda-Cross/vega-providers',
        'https://evil.example/not-allowed',
      ],
      showVegaSettings: true,
      workers: ['https://old-worker.example/'],
      secretKey: 'never-forward',
    })).toEqual({
      enabled: true,
      sourceRepositoryUrl: 'https://github.com/Zenda-Cross/vega-providers',
      sourceRepositoryUrls: [
        'https://github.com/Zenda-Cross/vega-providers',
        'https://github.com/example/second-source',
      ],
      showVegaSettings: true,
      workers: [],
      maxAttemptsPerWorker: 2,
      timeoutMs: 18000,
      maxTotalMs: 60000,
    });
  });
  it('migrates the legacy single sourceRepositoryUrl into the array', () => {
    const normalized = normalizeMovieEngine3({ enabled: true, sourceRepositoryUrl: 'https://github.com/example/sources' });
    expect(normalized.sourceRepositoryUrls).toEqual(['https://github.com/example/sources']);
    expect(normalized.sourceRepositoryUrl).toBe('https://github.com/example/sources');
  });
  it('rejects invalid repository URLs without breaking the rest of config', () => {
    const normalized = normalizeMovieEngine3({ enabled: true, sourceRepositoryUrl: 'https://evil.example/x' });
    expect(normalized.sourceRepositoryUrl).toBe('');
    expect(normalized.enabled).toBe(true);
  });
  it('uses exactly the same allowlist in gateway and admin', () => {
    expect(readFileSync('supabase/functions/movie-gateway/movieEngine3.ts', 'utf8'))
      .toBe(readFileSync('src/lib/movieEngine3.ts', 'utf8'));
  });
});
