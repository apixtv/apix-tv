import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { parseProviders, type MovieProvider } from '@/lib/movieProviders';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group';
import { Plus, Trash2, Save, Upload, Check, PlaySquare, Tv } from 'lucide-react';
import { toast } from 'sonner';
import SubtitleEnginesSection from './SubtitleEnginesSection';
import MovieEngine3Section from './MovieEngine3Section';
import { DEFAULT_MOVIE_ENGINE_3, normalizeMovieEngine3, type MovieEngine3Config } from '@/lib/movieEngine3';
import { DEFAULT_SUBTITLE_ENGINES, normalizeSubtitleEngines, type SubtitleEnginesConfig } from '@/lib/subtitleEngines';
import SubtitleApiSourceCard from './SubtitleApiSourceCard';
import {
  DEFAULT_SUBTITLE_API_SOURCES,
  normalizeSubtitleApiSources,
  type SubtitleApiSourcesConfig
} from '@/lib/subtitleApiSources';

interface MoviesConfig {
  enabled: boolean;
  timpdEnabled: boolean;
  vidyEnabled: boolean;
  vixsrcEnabled: boolean;
  cinemaOsEnabled: boolean;
  animeSource1Enabled: boolean;
  animeSource2Enabled: boolean;
  playerType: 'kt' | 'engine2';
  timpdKeys: string[];
  providers: MovieProvider[];
  subtitleEngines: SubtitleEnginesConfig;
  subtitleApiSources: SubtitleApiSourcesConfig;
  movieEngine3: MovieEngine3Config;
}

const EMPTY: MoviesConfig = {
  enabled: true,
  timpdEnabled: true,
  vidyEnabled: true,
  vixsrcEnabled: true,
  cinemaOsEnabled: true,
  animeSource1Enabled: true,
  animeSource2Enabled: true,
  playerType: 'kt',
  timpdKeys: [''],
  providers: [],
  subtitleEngines: DEFAULT_SUBTITLE_ENGINES,
  subtitleApiSources: DEFAULT_SUBTITLE_API_SOURCES,
  movieEngine3: DEFAULT_MOVIE_ENGINE_3
};

export default function MoviesManager() {
  const [config, setConfig] = useState<MoviesConfig>(EMPTY);
  const [text, setText] = useState('[]');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [storedFields, setStoredFields] = useState<Record<string, unknown>>({});

  useEffect(() => {
    (async () => {
      try {
        const { data, error } = await supabase
          .from('system_settings')
          .select('value')
          .eq('key', 'movies_config')
          .maybeSingle();
        if (error) throw error;
        const value = (data?.value ?? {}) as Partial<MoviesConfig>;
        setStoredFields(value as Record<string, unknown>);
        const providers = parseProviders(JSON.stringify(value.providers ?? []));
        setConfig({
          enabled: value.enabled !== false,
          timpdEnabled: value.timpdEnabled !== false,
          vidyEnabled: value.vidyEnabled !== false,
          vixsrcEnabled: value.vixsrcEnabled !== false,
          cinemaOsEnabled: value.cinemaOsEnabled !== false,
          animeSource1Enabled: value.animeSource1Enabled !== false,
          animeSource2Enabled: value.animeSource2Enabled !== false,
          playerType: value.playerType === 'engine2' ? 'engine2' : 'kt',
          timpdKeys: value.timpdKeys?.length ? value.timpdKeys : [''],
          providers,
          subtitleEngines: normalizeSubtitleEngines((value as Record<string, unknown>).subtitleEngines),
          subtitleApiSources: normalizeSubtitleApiSources((value as Record<string, unknown>).subtitleApiSources),
          movieEngine3: normalizeMovieEngine3(value.movieEngine3)
        });
        setText(JSON.stringify(providers, null, 2));
      } catch (e) {
        toast.error(e instanceof Error ? e.message : 'فشل التحميل');
      } finally {
        setLoading(false);
      }
    })();
  }, []);

  const apply = () => {
    try {
      const providers = parseProviders(text);
      setConfig(c => ({ ...c, providers }));
      toast.success('تم التحقق من السيرفرات');
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'JSON غير صالح');
    }
  };

  const save = async () => {
    setSaving(true);
    try {
      const providers = parseProviders(text);
      await adminDb.upsert(
        'system_settings',
        {
          key: 'movies_config',
          value: {
            ...storedFields,
            ...config,
            providers,
            subtitleEngines: normalizeSubtitleEngines(config.subtitleEngines),
            subtitleApiSources: normalizeSubtitleApiSources(config.subtitleApiSources, true),
            movieEngine3: normalizeMovieEngine3(config.movieEngine3),
            timpdKeys: config.timpdKeys.map(k => k.trim()).filter(Boolean)
          },
          description: 'Universal JSON movie providers and player configuration'
        },
        true
      );
      setConfig(c => ({ ...c, providers }));
      toast.success('تم حفظ إعدادات الأفلام');
    } catch (e) {
      toast.error(e instanceof Error ? e.message : 'فشل الحفظ');
    } finally {
      setSaving(false);
    }
  };

  if (loading) return <p className="text-muted-foreground">جارٍ التحميل...</p>;

  return (
    <div className="space-y-6">
      {/* محركات الأنمي المستقلة (AniList) */}
      <section className="space-y-4 border-b border-border pb-5">
        <h2 className="text-xl font-bold text-foreground">محركات الأنمي (AniList)</h2>
        <p className="text-sm text-muted-foreground">
          التحكم في مصادر تشغيل الأنمي المستقلة المبنية على AniList GraphQL:
        </p>
        <div className="flex items-center justify-between gap-4">
          <Label htmlFor="animeSource1Enabled">مصدر الأنمي 1 (AniEmbed)</Label>
          <Switch
            id="animeSource1Enabled"
            checked={config.animeSource1Enabled}
            onCheckedChange={v => setConfig(c => ({ ...c, animeSource1Enabled: v }))}
          />
        </div>
        <div className="flex items-center justify-between gap-4">
          <Label htmlFor="animeSource2Enabled">مصدر الأنمي 2 (AnimeEmbed)</Label>
          <Switch
            id="animeSource2Enabled"
            checked={config.animeSource2Enabled}
            onCheckedChange={v => setConfig(c => ({ ...c, animeSource2Enabled: v }))}
          />
        </div>
      </section>

      <section className="space-y-4 border-b border-border pb-5">
        <h2 className="text-xl font-bold text-foreground">محرك الأفلام</h2>
        {(['enabled', 'timpdEnabled', 'vidyEnabled', 'vixsrcEnabled', 'cinemaOsEnabled'] as const).map((key, i) => (
          <div key={key} className="flex items-center justify-between gap-4">
            <Label htmlFor={key}>{['قسم الأفلام', 'TIMPD', 'السيرفر الرئيسي (Vidy)', 'السيرفر الثاني (VixSrc)', 'سيرفر CinemaOS'][i]}</Label>
            <Switch
              id={key}
              checked={config[key]}
              onCheckedChange={v => setConfig(c => ({ ...c, [key]: v }))}
            />
          </div>
        ))}
      </section>

      {/* اختيار نوع مشغل الأفلام */}
      <section className="space-y-4 border-b border-border pb-5">
        <h3 className="font-bold flex items-center gap-2">
          <PlaySquare className="h-5 w-5 text-primary" />
          نوع مشغل الأفلام
        </h3>
        <p className="text-sm text-muted-foreground">
          حدد المشغل المعتمد لتشغيل الأفلام والمسلسلات في التطبيق:
        </p>
        <RadioGroup
          value={config.playerType}
          onValueChange={(val: 'kt' | 'engine2') => setConfig(c => ({ ...c, playerType: val }))}
          className="grid grid-cols-1 md:grid-cols-2 gap-3"
        >
          <div
            onClick={() => setConfig(c => ({ ...c, playerType: 'kt' }))}
            className={`flex items-start gap-3 p-3.5 rounded-lg border cursor-pointer transition-all ${
              config.playerType === 'kt'
                ? 'border-primary bg-primary/10'
                : 'border-border hover:bg-muted/50'
            }`}
          >
            <RadioGroupItem value="kt" id="player-kt" className="mt-1" />
            <div>
              <Label htmlFor="player-kt" className="font-bold cursor-pointer flex items-center gap-2">
                مشغل KT الأساسي (Jetpack Compose الحديث)
              </Label>
              <p className="text-xs text-muted-foreground mt-1">
                المشغل المدمج بدقة سينمائية، دعم الترجمة الخارجية، شريط تقدم متطور، وتوافق تام مع البث المباشر.
              </p>
            </div>
          </div>

          <div
            onClick={() => setConfig(c => ({ ...c, playerType: 'engine2' }))}
            className={`flex items-start gap-3 p-3.5 rounded-lg border cursor-pointer transition-all ${
              config.playerType === 'engine2'
                ? 'border-primary bg-primary/10'
                : 'border-border hover:bg-muted/50'
            }`}
          >
            <RadioGroupItem value="engine2" id="player-engine2" className="mt-1" />
            <div>
              <Label htmlFor="player-engine2" className="font-bold cursor-pointer flex items-center gap-2">
                المشغل 2 (المحرك الأصلي / PlayerActivity)
              </Label>
              <p className="text-xs text-muted-foreground mt-1">
                المشغل المخصص عالي الأداء مع نفس التصميم، الترجمات الخارجية، السيرفرات المتعددة، والدقة العالية.
              </p>
            </div>
          </div>
        </RadioGroup>
      </section>

      <SubtitleEnginesSection
        value={config.subtitleEngines}
        onChange={subtitleEngines => setConfig(c => ({ ...c, subtitleEngines }))}
      />

      <section className="space-y-3 border-b border-border pb-5">
        <div className="flex items-center justify-between">
          <h3 className="font-bold">مفاتيح TIMPD</h3>
          <Button
            variant="outline"
            size="icon"
            aria-label="إضافة مفتاح"
            onClick={() => setConfig(c => ({ ...c, timpdKeys: [...c.timpdKeys, ''] }))}
          >
            <Plus />
          </Button>
        </div>
        {config.timpdKeys.map((key, i) => (
          <div className="flex gap-2" key={i}>
            <Input
              type="password"
              aria-label={`مفتاح TIMPD ${i + 1}`}
              value={key}
              onChange={e =>
                setConfig(c => ({
                  ...c,
                  timpdKeys: c.timpdKeys.map((k, j) => (i === j ? e.target.value : k))
                }))
              }
            />
            <Button
              variant="ghost"
              size="icon"
              aria-label="حذف مفتاح"
              onClick={() =>
                setConfig(c => ({ ...c, timpdKeys: c.timpdKeys.filter((_, j) => j !== i) }))
              }
            >
              <Trash2 />
            </Button>
          </div>
        ))}
      </section>

      <SubtitleApiSourceCard
        id="wyzie"
        title="مصدر ترجمات Wyzie"
        description="مصدر احتياطي للترجمات عبر API (أفلام، مسلسلات، أنمي)."
        value={config.subtitleApiSources.wyzie}
        onChange={wyzie => setConfig(c => ({ ...c, subtitleApiSources: { ...c.subtitleApiSources, wyzie } }))}
      />

      <SubtitleApiSourceCard
        id="subdl"
        title="مصدر ترجمات SubDL"
        description="مصدر احتياطي ثانٍ للترجمات عبر API (أفلام، مسلسلات، أنمي)."
        value={config.subtitleApiSources.subdl}
        onChange={subdl => setConfig(c => ({ ...c, subtitleApiSources: { ...c.subtitleApiSources, subdl } }))}
      />

      <section className="space-y-4">
        <h3 className="font-bold">سيرفرات المحرك العالمي — Providers JSON</h3>
        <Label htmlFor="providers-file" className="flex items-center gap-2">
          <Upload className="h-4 w-4" />
          رفع JSON / TXT
        </Label>
        <Input
          id="providers-file"
          type="file"
          accept=".json,.txt,application/json,text/plain"
          onChange={async e => {
            const file = e.target.files?.[0];
            if (!file) return;
            if (file.size > 1_000_000) {
              toast.error('الملف أكبر من الحد المسموح');
              return;
            }
            try {
              const content = await file.text();
              const providers = parseProviders(content);
              setText(JSON.stringify(providers, null, 2));
              setConfig(c => ({ ...c, providers }));
            } catch (err) {
              toast.error(err instanceof Error ? err.message : 'ملف غير صالح');
            }
          }}
        />
        <Label htmlFor="providers-json">نص JSON</Label>
        <Textarea
          id="providers-json"
          dir="ltr"
          className="min-h-64 font-mono text-sm"
          value={text}
          onChange={e => setText(e.target.value)}
        />
        <Button variant="outline" onClick={apply}>
          <Check className="h-4 w-4" />
          تحقق من السيرفرات
        </Button>
        {config.providers.map(provider => (
          <div
            key={provider.id}
            className="flex items-center justify-between gap-4 border-b border-border py-3"
          >
            <span>{provider.name}</span>
            <Switch
              aria-label={`تفعيل ${provider.name}`}
              checked={provider.enabled}
              onCheckedChange={enabled => {
                const providers = config.providers.map(p =>
                  p.id === provider.id ? { ...p, enabled } : p
                );
                setConfig(c => ({ ...c, providers }));
                setText(JSON.stringify(providers, null, 2));
              }}
            />
          </div>
        ))}
      </section>

      <MovieEngine3Section value={config.movieEngine3}
        onChange={movieEngine3 => setConfig(c => ({ ...c, movieEngine3 }))} />

      <Button className="w-full" disabled={saving} onClick={save}>
        <Save className="h-4 w-4" />
        {saving ? 'جارٍ الحفظ...' : 'حفظ إعدادات الأفلام'}
      </Button>
    </div>
  );
}
