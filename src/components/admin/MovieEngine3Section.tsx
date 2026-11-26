import { useState } from 'react';
import { Activity, ArrowDown, ArrowUp, Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { moveItem } from '@/lib/subtitleEngines';
import { movieWorkerHealthUrl, readMovieWorkerHealth, validateMovieWorker, type MovieEngine3Config } from '@/lib/movieEngine3';

export default function MovieEngine3Section({ value, onChange }: {
  value: MovieEngine3Config; onChange: (value: MovieEngine3Config) => void;
}) {
  const [draft, setDraft] = useState('');
  const [error, setError] = useState('');
  const [health, setHealth] = useState<Record<string, { testing: boolean; error?: boolean; text?: string }>>({});
  const urls = (workers: string[]) => onChange({ ...value, workers });
  const add = () => {
    try {
      const url = validateMovieWorker(draft);
      if (value.workers.includes(url)) throw new Error('الرابط مضاف مسبقاً');
      if (value.workers.length >= 10) throw new Error('الحد الأقصى 10 روابط');
      urls([...value.workers, url]); setDraft(''); setError('');
    } catch (e) { setError(e instanceof Error ? e.message : 'رابط غير صالح'); }
  };
  const test = async (url: string) => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 10000);
    setHealth(h => ({ ...h, [url]: { testing: true } }));
    try {
      const response = await fetch(movieWorkerHealthUrl(url), { signal: controller.signal, credentials: 'omit' });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const count = readMovieWorkerHealth(await response.json());
      setHealth(h => ({ ...h, [url]: { testing: false, text: count > 0 ? `متصل — ${count} مستخرجات؛ التشغيل لم يُختبر` : 'متصل — لا توجد مستخرجات (adapterCount: 0)' } }));
    } catch (e) {
      setHealth(h => ({ ...h, [url]: { testing: false, error: true, text: e instanceof Error && e.name === 'AbortError' ? 'انتهت مهلة الاتصال' : 'فشل فحص الصحة' } }));
    } finally { clearTimeout(timer); }
  };
  return (
    <section className="space-y-4 border-b border-border pb-5" dir="rtl">
      <div className="flex items-center justify-between gap-4">
        <Label htmlFor="movie-engine-3" className="text-lg font-bold">محرك الأفلام 3</Label>
        <Switch id="movie-engine-3" checked={value.enabled} onCheckedChange={enabled => onChange({ ...value, enabled })} />
      </div>
      {value.workers.map((url, i) => (
        <div key={url} className="space-y-2 border-b border-border py-2">
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-sm text-muted-foreground">{i + 1}</span>
            <span dir="ltr" className="min-w-0 flex-1 break-all font-mono text-sm">{url}</span>
            <Button size="icon" variant="ghost" aria-label={`رفع وركر ${i + 1}`} disabled={i === 0} onClick={() => urls(moveItem(value.workers, i, i - 1))}><ArrowUp /></Button>
            <Button size="icon" variant="ghost" aria-label={`خفض وركر ${i + 1}`} disabled={i === value.workers.length - 1} onClick={() => urls(moveItem(value.workers, i, i + 1))}><ArrowDown /></Button>
            <Button size="icon" variant="outline" aria-label={`فحص صحة وركر ${i + 1}`} disabled={health[url]?.testing} onClick={() => test(url)}><Activity /></Button>
            <Button size="icon" variant="ghost" aria-label={`حذف وركر ${i + 1}`} onClick={() => urls(value.workers.filter(u => u !== url))}><Trash2 /></Button>
          </div>
          {health[url]?.text && <p className={`text-sm ${health[url].error ? 'text-destructive' : 'text-muted-foreground'}`}>{health[url].text}</p>}
        </div>
      ))}
      <div className="flex gap-2">
        <Input dir="ltr" aria-label="رابط محرك الأفلام 3" value={draft} onChange={e => setDraft(e.target.value)} onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); add(); } }} />
        <Button size="icon" variant="outline" aria-label="إضافة وركر محرك الأفلام 3" disabled={value.workers.length >= 10} onClick={add}><Plus /></Button>
      </div>
      {error && <p className="text-sm text-destructive">{error}</p>}
    </section>
  );
}