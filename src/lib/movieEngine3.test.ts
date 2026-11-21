import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { normalizeMovieEngine3, validateSourceRepository } from './movieEngine3';

describe('Movie Engine 3 GitHub source repository config', () => {
  it('accepts a public GitHub repository URL', () => {
    expect(validateSourceRepository('https://github.com/example/apix-sources')).toBe('https://github.com/example/apix-sources');
  });
  it('accepts a raw GitHub manifest URL', () => {
    expect(validateSourceRepository('https://raw.githubusercontent.com/example/sources/main/apix-sources.json'))
      .toBe('https://raw.githubusercontent.com/example/sources/main/apix-sources.json');
  });
  it('rejects non-GitHub hosts, HTTP and embedded credentials', () => {
    expect(() => validateSourceRepository('http://github.com/example/sources')).toThrow();
    expect(() => validateSourceRepository('https://evil.example/sources')).toThrow();
    expect(() => validateSourceRepository('https://user:pass@github.com/example/sources')).toThrow();
  });
  it('normalizes only the public repository setting and drops legacy Worker URLs', () => {
    expect(normalizeMovieEngine3({
      enabled: true,
      sourceRepositoryUrl: 'https://github.com/example/sources',
      workers: ['https://old-worker.example/'],
      secretKey: 'never-forward',
    })).toEqual({
      enabled: true,
      sourceRepositoryUrl: 'https://github.com/example/sources',
      workers: [],
      maxAttemptsPerWorker: 2,
      timeoutMs: 18000,
      maxTotalMs: 60000,
    });
  });
  it('rejects invalid repository URL without breaking the rest of config', () => {
    expect(normalizeMovieEngine3({ enabled: true, sourceRepositoryUrl: 'https://evil.example/x' }).sourceRepositoryUrl).toBe('');
  });
  it('uses exactly the same allowlist in gateway and admin', () => {
    expect(readFileSync('supabase/functions/movie-gateway/movieEngine3.ts', 'utf8'))
      .toBe(readFileSync('src/lib/movieEngine3.ts', 'utf8'));
  });
});
