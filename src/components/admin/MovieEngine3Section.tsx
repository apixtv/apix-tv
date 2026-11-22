import { useEffect, useState } from 'react';
import { Github, Link2, Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { validateSourceRepository, type MovieEngine3Config } from '@/lib/movieEngine3';

export default function MovieEngine3Section({ value, onChange }: {
  value: MovieEngine3Config; onChange: (value: MovieEngine3Config) => void;
}) {
  const [drafts, setDrafts] = useState<string[]>(value.sourceRepositoryUrls?.length
    ? value.sourceRepositoryUrls : value.sourceRepositoryUrl ? [value.sourceRepositoryUrl] : ['']);
  const [error, setError] = useState('');

  useEffect(() => {
    setDrafts(value.sourceRepositoryUrls?.length
      ? value.sourceRepositoryUrls : value.sourceRepositoryUrl ? [value.sourceRepositoryUrl] : ['']);
  }, [value.sourceRepositoryUrl, value.sourceRepositoryUrls]);

  const save = () => {
    try {
      const repositories = [...new Set(drafts.map(x => x.trim()).filter(Boolean).map(validateSourceRepository))].slice(0, 10);
      if (value.enabled && repositories.length === 0) throw new Error('أضف رابط مستودع واحداً على الأقل قبل تفعيل المحرك');
      onChange({
        ...value,
        sourceRepositoryUrls: repositories,
        sourceRepositoryUrl: repositories[0] ?? '',
      });
      setDrafts(repositories.length ? repositories : ['']);
      setError('');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'رابط مستودع غير صالح');
    }
  };

  return (
    <section className="space-y-4 border-b border-border pb-5" dir="rtl">
      <div className="flex items-center justify-between gap-4">
        <div className="space-y-1">
          <Label htmlFor="movie-engine-3" className="text-lg font-bold">محرك المصادر 3 — مستودعات Vega / GitHub</Label>
          <p className="text-sm text-muted-foreground">ينزّل الإضافات من مستودعات GitHub إلى الجهاز ويشغّلها محلياً؛ لا يتصل بـ Workers.</p>
        </div>
        <Switch id="movie-engine-3" checked={value.enabled} onCheckedChange={enabled => onChange({ ...value, enabled })} />
      </div>

      <div className="rounded-lg border border-primary/40 bg-primary/5 p-3 space-y-2">
        <div className="flex items-center justify-between gap-4">
          <div className="space-y-1">
            <Label htmlFor="show-vega-settings" className="font-bold">إظهار زر إعدادات مصادر Vega في التطبيق</Label>
            <p className="text-xs text-muted-foreground">فعّل هذا الخيار لإظهار صفحة تشخيص الإضافات التي تم تنزيلها على الهاتف. أوقفه لإخفاء الزر من التطبيق.</p>
          </div>
          <Switch id="show-vega-settings" checked={value.showVegaSettings}
            onCheckedChange={showVegaSettings => onChange({ ...value, showVegaSettings })} />
        </div>
        <p className="text-xs text-muted-foreground">يُحفظ هذا الخيار مع زر «حفظ إعدادات الأفلام» أسفل الصفحة.</p>
      </div>

      <div className="flex items-center justify-between gap-3">
        <div className="space-y-1">
          <Label>روابط مستودعات المصادر</Label>
          <p className="text-xs text-muted-foreground">يمكن إضافة أكثر من مستودع. يجب أن يحتوي كل مستودع على manifest.json ومجلد dist.</p>
        </div>
        <Button type="button" variant="outline" size="icon" aria-label="إضافة مستودع"
          disabled={drafts.length >= 10}
          onClick={() => setDrafts(current => [...current, ''])}>
          <Plus className="h-4 w-4" />
        </Button>
      </div>

      <div className="space-y-3">
        {drafts.map((draft, index) => (
          <div className="flex items-center gap-2" key={index}>
            <Input dir="ltr" placeholder="https://github.com/owner/repository" value={draft}
              onChange={e => setDrafts(current => current.map((item, i) => i === index ? e.target.value : item))}
              onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); save(); } }} />
            <Button type="button" variant="ghost" size="icon" aria-label="حذف المستودع"
              disabled={drafts.length === 1}
              onClick={() => setDrafts(current => current.filter((_, i) => i !== index))}>
              <Trash2 className="h-4 w-4" />
            </Button>
          </div>
        ))}
      </div>
      <Button type="button" variant="outline" onClick={save}><Github className="mr-1 h-4 w-4" /> اعتماد الروابط</Button>
      <p className="text-xs text-muted-foreground">بعد اعتماد الروابط، اضغط «حفظ إعدادات الأفلام» أسفل اللوحة لإرسالها إلى التطبيق.</p>
      {value.sourceRepositoryUrls?.length > 0 && (
        <div className="space-y-1">
          {value.sourceRepositoryUrls.map(url => <p key={url} dir="ltr" className="break-all text-xs text-muted-foreground"><Link2 className="inline h-3 w-3" /> {url}</p>)}
        </div>
      )}
      {error && <p className="text-sm text-destructive">{error}</p>}

    </section>
  );
}
