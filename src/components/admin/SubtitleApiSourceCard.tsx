import React from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { Checkbox } from '@/components/ui/checkbox';
import { Plus, Trash2 } from 'lucide-react';
import {
  API_SUBTITLES_PER_LANGUAGE,
  API_SUBTITLE_LANGUAGES,
  type SubtitleApiSource,
} from '@/lib/subtitleApiSources';

interface Props {
  id: 'wyzie' | 'subdl';
  title: string;
  description: string;
  value: SubtitleApiSource;
  onChange: (v: SubtitleApiSource) => void;
}

/**
 * One fallback subtitle API (Wyzie or SubDL): on/off, ordered keys (key 2 is used when key 1
 * reaches its daily limit, then key 3...) and the languages this source may fetch.
 */
export default function SubtitleApiSourceCard({ id, title, description, value, onChange }: Props) {
  const set = (patch: Partial<SubtitleApiSource>) => onChange({ ...value, ...patch });
  const toggleLang = (code: string, on: boolean) =>
    set({ languages: on ? [...new Set([...value.languages, code])] : value.languages.filter(l => l !== code) });

  return (
    <section className="space-y-3 border-b border-border pb-5">
      <div className="flex items-center justify-between gap-4">
        <div>
          <h3 className="font-bold">{title}</h3>
          <p className="text-xs text-muted-foreground mt-1">{description}</p>
        </div>
        <Switch
          aria-label={`تفعيل ${title}`}
          checked={value.enabled}
          onCheckedChange={enabled => set({ enabled })}
        />
      </div>

      <div className="flex items-center justify-between">
        <Label>المفاتيح (بالترتيب)</Label>
        <Button
          variant="outline"
          size="icon"
          aria-label={`إضافة مفتاح ${title}`}
          onClick={() => set({ keys: [...value.keys, ''] })}
        >
          <Plus />
        </Button>
      </div>
      {value.keys.map((key, i) => (
        <div className="flex items-center gap-2" key={`${id}-key-${i}`}>
          <span className="w-16 shrink-0 text-xs text-muted-foreground">مفتاح {i + 1}</span>
          <Input
            type="password"
            dir="ltr"
            aria-label={`مفتاح ${title} ${i + 1}`}
            value={key}
            onChange={e => set({ keys: value.keys.map((k, j) => (i === j ? e.target.value : k)) })}
          />
          <Button
            variant="ghost"
            size="icon"
            aria-label="حذف مفتاح"
            onClick={() => {
              const keys = value.keys.filter((_, j) => j !== i);
              set({ keys: keys.length ? keys : [''] });
            }}
          >
            <Trash2 />
          </Button>
        </div>
      ))}
      <p className="text-xs text-muted-foreground">
        عند وصول المفتاح إلى حده اليومي يُستخدم المفتاح التالي تلقائياً حتى نهاية اليوم (UTC).
      </p>

      <div className="space-y-2">
        <Label>اللغات التي يجلبها هذا المصدر</Label>
        <div className="flex flex-wrap gap-x-4 gap-y-2">
          {API_SUBTITLE_LANGUAGES.map(l => {
            const cid = `${id}-lang-${l.code}`;
            return (
              <div key={l.code} className="flex items-center gap-2">
                <Checkbox
                  id={cid}
                  checked={value.languages.includes(l.code)}
                  onCheckedChange={v => toggleLang(l.code, v === true)}
                />
                <Label htmlFor={cid} className="font-normal">{l.label}</Label>
              </div>
            );
          })}
        </div>
        <p className="text-xs text-muted-foreground">
          يعمل فقط عندما لا يجد التطبيق ترجمة عربية من محركاته، ويجلب {API_SUBTITLES_PER_LANGUAGE} ترجمات كحد أقصى لكل لغة.
        </p>
      </div>
    </section>
  );
}
