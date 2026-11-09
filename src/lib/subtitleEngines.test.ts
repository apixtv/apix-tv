import { describe, it, expect } from 'vitest';
import { normalizeSubtitleEngines, validateWorkerUrl, moveItem } from './subtitleEngines';

describe('subtitle engines config', () => {
  it('old config without subtitleEngines gets internal on, worker off, ar+en, 20', () => {
    expect(normalizeSubtitleEngines(undefined)).toEqual({
      internal: { enabled: true },
      worker: { enabled: false, urls: [] },
      requiredLanguages: ['ar', 'en'],
      maxPerLanguage: 20,
    });
  });
  it('caps maxPerLanguage at 40', () => {
    expect(normalizeSubtitleEngines({ maxPerLanguage: 99 }).maxPerLanguage).toBe(40);
  });
  it('keeps at most 5 workers in order', () => {
    const urls = [1, 2, 3, 4, 5, 6].map(i => `https://w${i}.workers.dev`);
    expect(normalizeSubtitleEngines({ worker: { enabled: true, urls } }).worker.urls).toEqual(urls.slice(0, 5));
  });
  it('keeps worker URLs when worker engine is disabled', () => {
    const c = normalizeSubtitleEngines({ worker: { enabled: false, urls: ['https://a.workers.dev'] } });
    expect(c.worker).toEqual({ enabled: false, urls: ['https://a.workers.dev'] });
  });
  it('rejects http, credentials, query, fragment', () => {
    expect(() => validateWorkerUrl('http://a.dev')).toThrow();
    expect(() => validateWorkerUrl('https://u:p@a.dev')).toThrow();
    expect(() => validateWorkerUrl('https://a.dev/?x=1')).toThrow();
    expect(() => validateWorkerUrl('https://a.dev/#x')).toThrow();
  });
  it('accepts root https URL and strips trailing slash', () => {
    expect(validateWorkerUrl('https://a.workers.dev/')).toBe('https://a.workers.dev');
  });
  it('reorders workers', () => {
    expect(moveItem(['a', 'b', 'c'], 2, 1)).toEqual(['a', 'c', 'b']);
  });
});
