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
  const initial = value.sourceRepositories?.length
    ? value.sourceRepositories
    : value.sourceRepositoryUrl ? [value.sourceRepositoryUrl] : [];
  const [drafts, setDrafts] = useState<string[]>(initial);
  const [error, setError] = useState('');

  useEffect(() => {
    const next = value.sourceRepositories?.length
      ? value.sourceRepositories
      : value.sourceRepositoryUrl ? [value.sourceRepositoryUrl] : [];
    setDrafts(next);
  }, [value.sourceRepositories, value.sourceRepositoryUrl]);

  const saveRepositories = () => {
    try {
      const repositories = drafts
        .map(value => value.trim())
        .filter(Boolean)
        .map(validateSourceRepository);
      const unique = [...new Set(repositories)].slice(0, 10);
      if (value.enabled && unique.length === 0) {
        throw new Error('أضف رابط مستودع Vega واحداً على الأقل قبل تفعيل المحرك');
      }
      onChange({
        ...value,
        sourceRepositories: unique,
        sourceRepositoryUrl: unique[0] || '',
      });
      setDrafts(unique);
      setError('');
    } catch (e) {
      setError(e instanceof Error ? e.message : 'رابط مستودع غير صالح');
    }
  };

  const updateDraft = (index: number, next: string) => {
    setDrafts(current => current.map((item, i) => i === index ? next : item));
    setError('');
  };

  return (
    <section className="space-y-4 border-b border-border pb-5" dir="rtl">
      <div className="flex items-center justify-between gap-4">
        <div className="space-y-1">
          <Label htmlFor="movie-engine-3" className="text-lg font-bold">محرك المصادر 3 — مستودعات GitHub</Label>
          <p className="text-sm text-muted-foreground">
            ينزّل إضافات Vega من GitHub ويشغّلها محلياً داخل APiX، دون Workers أو روابط Worker.
          </p>
        </div>
        <Switch id="movie-engine-3" checked={value.enabled}
          onCheckedChange={enabled => onChange({ ...value, enabled })} />
      </div>

      <div className="flex items-center justify-between gap-3 rounded-lg border border-border p-3">
        <div className="space-y-1">
          <Label htmlFor="show-vega-settings-button" className="font-semibold">
            إظهار زر إعدادات مصادر Vega في التطبيق
          </Label>
          <p className="text-xs text-muted-foreground">
            عند إيقافه تختفي صفحة تشخيص المصادر من إعدادات التطبيق.
          </p>
        </div>
        <Switch id="show-vega-settings-button" checked={value.showVegaSettingsButton}
          onCheckedChange={showVegaSettingsButton => onChange({ ...value, showVegaSettingsButton })} />
      </div>

      <div className="space-y-3">
        <div className="flex items-center justify-between gap-3">
          <div>
            <Label>روابط مستودعات مصادر Vega</Label>
            <p className="text-xs text-muted-foreground">
              كل مستودع يجب أن يحتوي manifest.json ومجلد dist. الحد الأقصى 10 مستودعات.
            </p>
          </div>
          <Button type="button" variant="outline" size="icon" aria-label="إضافة مستودع"
            disabled={drafts.length >= 10}
            onClick={() => setDrafts(current => [...current, ''])}>
            <Plus className="h-4 w-4" />
          </Button>
        </div>

        {drafts.map((repository, index) => (
          <div className="flex items-center gap-2" key={index}>
            <Input
              dir="ltr"
              aria-label={`رابط مستودع Vega ${index + 1}`}
              placeholder="https://github.com/owner/repository"
              value={repository}
              onChange={e => updateDraft(index, e.target.value)}
              onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); saveRepositories(); } }}
            />
            <Button type="button" variant="ghost" size="icon" aria-label="حذف المستودع"
              onClick={() => setDrafts(current => current.filter((_, i) => i !== index))}>
              <Trash2 className="h-4 w-4" />
            </Button>
          </div>
        ))}

        <Button type="button" variant="outline" onClick={saveRepositories}>
          <Github className="ml-2 h-4 w-4" /> اعتماد روابط المستودعات
        </Button>

        {error && <p className="text-sm text-destructive">{error}</p>}
        {value.sourceRepositories?.map((repository, index) => (
          <p key={repository} className="break-all text-xs text-muted-foreground">
            <Link2 className="inline h-3 w-3 ml-1" /> {index + 1}. {repository}
          </p>
        ))}
      </div>
    </section>
  );
}
