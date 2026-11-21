import { useState } from 'react';
import { Github, Link2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { validateSourceRepository, type MovieEngine3Config } from '@/lib/movieEngine3';

export default function MovieEngine3Section({ value, onChange }: {
  value: MovieEngine3Config; onChange: (value: MovieEngine3Config) => void;
}) {
  const [draft, setDraft] = useState(value.sourceRepositoryUrl);
  const [error, setError] = useState('');
  const save = () => {
    try {
      const sourceRepositoryUrl = validateSourceRepository(draft);
      onChange({ ...value, sourceRepositoryUrl });
      setDraft(sourceRepositoryUrl);
      setError('');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'رابط مستودع غير صالح');
    }
  };
  return (
    <section className="space-y-4 border-b border-border pb-5" dir="rtl">
      <div className="flex items-center justify-between gap-4">
        <div className="space-y-1">
          <Label htmlFor="movie-engine-3" className="text-lg font-bold">محرك المصادر 3 — GitHub</Label>
          <p className="text-sm text-muted-foreground">يجلب إضافات JSON ويشغّلها داخل التطبيق دون Worker.</p>
        </div>
        <Switch id="movie-engine-3" checked={value.enabled} onCheckedChange={enabled => onChange({ ...value, enabled })} />
      </div>
      <div className="space-y-2">
        <Label htmlFor="movie-engine-3-repository">رابط مستودع مصادر GitHub</Label>
        <div className="flex gap-2">
          <Input id="movie-engine-3-repository" dir="ltr" placeholder="https://github.com/owner/repository" value={draft}
            onChange={e => setDraft(e.target.value)} onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); save(); } }} />
          <Button type="button" variant="outline" onClick={save}><Github className="mr-1 h-4 w-4" /> حفظ</Button>
        </div>
        <p className="text-xs text-muted-foreground">يجب أن يحتوي المستودع على ملف apix-sources.json في الجذر، مع ملفات تعريف المصادر بصيغة APiX JSON.</p>
        {error && <p className="text-sm text-destructive">{error}</p>}
        {value.sourceRepositoryUrl && <p className="break-all text-xs text-muted-foreground"><Link2 className="inline h-3 w-3" /> {value.sourceRepositoryUrl}</p>}
      </div>
    </section>
  );
}
