import React, { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { ArrowDown, ArrowUp, Plus, Trash2, Activity, Subtitles } from 'lucide-react';
import { toast } from 'sonner';
import {
  MAX_PER_LANGUAGE_LIMIT,
  MAX_WORKERS,
  moveItem,
  normalizeLanguageCode,
  validateWorkerUrl,
  type SubtitleEnginesConfig,
} from '@/lib/subtitleEngines';

interface Props {
  value: SubtitleEnginesConfig;
  onChange: (v: SubtitleEnginesConfig) => void;
}

type Health = { state: 'idle' | 'testing' | 'ok' | 'error'; message?: string };

export default function SubtitleEnginesSection({ value, onChange }: Props) {
  const [draftUrl, setDraftUrl] = useState('');
  const [urlError, setUrlError] = useState('');
  const [health, setHealth] = useState<Record<string, Health>>({});
  const [langDraft, setLangDraft] = useState('');

  const set = (patch: Partial<SubtitleEnginesConfig>) => onChange({ ...value, ...patch });
  const setUrls = (urls: string[]) => set({ worker: { ...value.worker, urls } });

  const addUrl = () => {
    try {
      const url = validateWorkerUrl(draftUrl);
      if (value.worker.urls.includes(url)) throw new Error('الرابط مضاف مسبقاً');
      if (value.worker.urls.length >= MAX_WORKERS) throw new Error(`الحد الأقصى ${MAX_WORKERS} روابط`);
      setUrls([...value.worker.urls, url]);
      setDraftUrl('');
      setUrlError('');
    } catch (e) {
      setUrlError(e instanceof Error ? e.message : 'رابط غير صالح');
    }
  };

  const testUrl = async (url: string) => {
    setHealth(h => ({ ...h, [url]: { state: 'testing' } }));
    try {
      const ctrl = new AbortController();
      const t = setTimeout(() => ctrl.abort(), 10000);
      const res = await fetch(`${url}/health`, { method: 'GET', signal: ctrl.signal });
      clearTimeout(t);
      const text = await res.text();
      if (!res.ok) throw new Error(`HTTP ${res.status} ${text.slice(0, 120)}`);
      setHealth(h => ({ ...h, [url]: { state: 'ok', message: 'يعمل بنجاح' } }));
    } catch (e) {
      const msg = e instanceof Error ? (e.name === 'AbortError' ? 'انتهت المهلة' : e.message) : 'فشل الاتصال';
      setHealth(h => ({ ...h, [url]: { state: 'error', message: msg } }));
    }
  };

  const addLang = () => {
    const code = normalizeLanguageCode(langDraft);
    if (!code) return toast.error('رمز لغة غير صالح (مثال: ar أو eng)');
    if (!value.requiredLanguages.includes(code)) set({ requiredLanguages: [...value.requiredLanguages, code] });
    setLangDraft('');
  };

  const badge = (on: boolean) => (
    <span className={`rounded-full px-2 py-0.5 text-xs font-bold ${on ? 'bg-primary/15 text-primary' : 'bg-muted text-muted-foreground'}`}>
      {on ? 'مفعّل' : 'متوقف'}
    </span>
  );

  return (
    <section className="space-y-5 border-b border-border pb-5" dir="rtl">
      <h3 className="font-bold flex items-center gap-2">
        <Subtitles className="h-5 w-5 text-primary" />
        محركات الترجمات
      </h3>

      <div className={`rounded-lg border p-4 space-y-2 ${value.internal.enabled ? 'border-primary bg-primary/5' : 'border-border'}`}>
        <div className="flex items-center justify-between gap-4">
          <Label htmlFor="sub-internal" className="font-bold flex items-center gap-2">
            المحرك الداخلي (Vidy) {badge(value.internal.enabled)}
          </Label>
          <Switch id="sub-internal" checked={value.internal.enabled}
            onCheckedChange={v => set({ internal: { enabled: v } })} />
        </div>
        <p className="text-xs text-muted-foreground">مدمج داخل تطبيق APiX ولا يحتاج رابطاً.</p>
      </div>

      <div className={`rounded-lg border p-4 space-y-3 ${value.worker.enabled ? 'border-primary bg-primary/5' : 'border-border'}`}>
        <div className="flex items-center justify-between gap-4">
          <Label htmlFor="sub-worker" className="font-bold flex items-center gap-2">
            محركات Cloudflare الخارجية {badge(value.worker.enabled)}
          </Label>
          <Switch id="sub-worker" checked={value.worker.enabled}
            onCheckedChange={v => set({ worker: { ...value.worker, enabled: v } })} />
        </div>
        <p className="text-xs text-muted-foreground">
          ضع الرابط الأساسي فقط (مثال: https://apix-subtitle-1.workers.dev). الترتيب = أولوية التجربة. الروابط تبقى محفوظة حتى لو أوقفت المحرك.
        </p>

        {value.worker.urls.map((url, i) => {
          const h = health[url] ?? { state: 'idle' };
          return (
            <div key={url} className="space-y-1 border-b border-border pb-2">
              <div className="flex items-center gap-2">
                <span className="w-16 shrink-0 text-xs font-bold text-primary">Worker {i + 1}</span>
                <span dir="ltr" className="flex-1 truncate font-mono text-sm">{url}</span>
                <Button variant="ghost" size="icon" aria-label="أعلى" disabled={i === 0}
                  onClick={() => setUrls(moveItem(value.worker.urls, i, i - 1))}><ArrowUp /></Button>
                <Button variant="ghost" size="icon" aria-label="أسفل" disabled={i === value.worker.urls.length - 1}
                  onClick={() => setUrls(moveItem(value.worker.urls, i, i + 1))}><ArrowDown /></Button>
                <Button variant="outline" size="sm" disabled={h.state === 'testing'} onClick={() => testUrl(url)}>
                  <Activity className="h-4 w-4" />{h.state === 'testing' ? 'جارٍ...' : 'اختبار'}
                </Button>
                <Button variant="ghost" size="icon" aria-label="حذف"
                  onClick={() => setUrls(value.worker.urls.filter(u => u !== url))}><Trash2 /></Button>
              </div>
              {h.state === 'ok' && <p className="text-xs text-primary">✓ {h.message}</p>}
              {h.state === 'error' && <p className="text-xs text-destructive">✗ {h.message}</p>}
            </div>
          );
        })}

        {value.worker.urls.length < MAX_WORKERS && (
          <div className="space-y-1">
            <div className="flex gap-2">
              <Input dir="ltr" placeholder="https://your-worker.workers.dev" value={draftUrl}
                onChange={e => { setDraftUrl(e.target.value); setUrlError(''); }}
                onKeyDown={e => e.key === 'Enter' && addUrl()} />
              <Button variant="outline" onClick={addUrl}><Plus className="h-4 w-4" />إضافة</Button>
            </div>
            {urlError && <p className="text-xs text-destructive">{urlError}</p>}
          </div>
        )}
      </div>

      <div className="space-y-3">
        <Label>اللغات المطلوبة</Label>
        <div className="flex flex-wrap gap-2">
          {value.requiredLanguages.map(code => (
            <span key={code} className="flex items-center gap-1 rounded-full border border-border px-3 py-1 text-sm" dir="ltr">
              {code}
              <button aria-label={`حذف ${code}`} className="text-muted-foreground"
                onClick={() => value.requiredLanguages.length > 1 &&
                  set({ requiredLanguages: value.requiredLanguages.filter(c => c !== code) })}>×</button>
            </span>
          ))}
        </div>
        <div className="flex gap-2 max-w-xs">
          <Input dir="ltr" placeholder="fr / tur" value={langDraft} onChange={e => setLangDraft(e.target.value)} />
          <Button variant="outline" onClick={addLang}>إضافة</Button>
        </div>
        <Label htmlFor="sub-max">الحد الأقصى للنتائج لكل لغة (1 - {MAX_PER_LANGUAGE_LIMIT})</Label>
        <Input id="sub-max" type="number" min={1} max={MAX_PER_LANGUAGE_LIMIT} className="max-w-32"
          value={value.maxPerLanguage}
          onChange={e => {
            const n = Math.floor(Number(e.target.value));
            set({ maxPerLanguage: Number.isFinite(n) ? Math.min(Math.max(n, 1), MAX_PER_LANGUAGE_LIMIT) : 20 });
          }} />
      </div>
    </section>
  );
}
