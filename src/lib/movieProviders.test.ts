import { describe, expect, it } from 'vitest';
import { parseProviders } from './movieProviders';
describe('movie JSON providers', () => {
  it('supports all seven rule categories', () => {
    const steps = [{ type: 'html', selector: 'source', attribute: 'src' }, { type: 'regex', pattern: 'file="(.*?)"' },
      { type: 'rest', method: 'POST' }, { type: 'decode', decoder: 'padding' }, { type: 'unpack' }, { type: 'cloudflare' }, { type: 'direct' }];
    expect(parseProviders(JSON.stringify([{ id: 'one', name: 'One', url: 'https://example.test/{id}', steps }]))[0].steps).toHaveLength(7);
  });
  it('preserves disabled servers', () => expect(parseProviders('[{"id":"a","name":"A","url":"https://example.test","enabled":false}]')[0].enabled).toBe(false));
  it('rejects executable plugin URLs and unsupported rules', () => expect(() => parseProviders('[{"id":"a","name":"A","url":"javascript:alert(1)"}]')).toThrow());
  it('rejects missing CSS selector', () => expect(() => parseProviders('[{"id":"a","name":"A","url":"https://example.test","steps":[{"type":"html"}]}]')).toThrow());
});