import { z } from 'zod';
const httpUrl = z.string().url().refine(value => /^https?:\/\//.test(value), 'رابط HTTP أو HTTPS مطلوب');
const step = z.object({
  type: z.enum(['html', 'regex', 'rest', 'json', 'decode', 'unpack', 'cloudflare', 'webview', 'direct']),
  url: z.string().optional(), method: z.enum(['GET', 'POST']).optional(),
  headers: z.record(z.string()).optional(), body: z.string().optional(),
  selector: z.string().optional(), attribute: z.string().optional(), pattern: z.string().max(2000).optional(),
  group: z.number().int().min(0).optional(), path: z.string().optional(),
  decoder: z.enum(['base64', 'padding', 'rot13', 'reverse']).optional(), follow: z.boolean().optional(),
  quality: z.number().int().min(0).optional(),
}).superRefine((s, ctx) => {
  if (s.type === 'html' && !s.selector) ctx.addIssue({ code: 'custom', message: 'محدد CSS مطلوب' });
  if (s.type === 'regex' && !s.pattern) ctx.addIssue({ code: 'custom', message: 'نمط Regex مطلوب' });
});
export const providerSchema = z.object({ id: z.string().min(1), name: z.string().min(1), url: httpUrl,
  enabled: z.boolean().default(true), headers: z.record(z.string()).default({}), steps: z.array(step).max(12).default([]) });
export type MovieProvider = z.infer<typeof providerSchema>;
export function parseProviders(text: string): MovieProvider[] {
  if (text.length > 1_000_000) throw new Error('الملف أكبر من الحد المسموح');
  const value: unknown = JSON.parse(text);
  const array = Array.isArray(value) ? value : typeof value === 'object' && value !== null && 'providers' in value ? value.providers : [value];
  const providers = z.array(providerSchema).max(50).parse(array);
  if (new Set(providers.map(p => p.id)).size !== providers.length) throw new Error('معرّفات السيرفرات مكررة');
  return providers;
}