import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Plus, Trash2, ArrowUp, ArrowDown, Save, Key, Puzzle, Film } from 'lucide-react';
import { toast } from 'sonner';

const SETTINGS_KEY = 'movies_config';

interface MovieExtension {
  name: string;
  url: string;
  enabled: boolean;
}

interface MoviesConfig {
  timpdKeys: string[];
  extensions: MovieExtension[];
  enabled: boolean;
}

const EMPTY: MoviesConfig = { timpdKeys: [''], extensions: [{ name: '', url: '', enabled: true }], enabled: true };

const MoviesManager: React.FC = () => {
  const [config, setConfig] = useState<MoviesConfig>(EMPTY);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    (async () => {
      const { data, error } = await supabase
        .from('system_settings')
        .select('value')
        .eq('key', SETTINGS_KEY)
        .maybeSingle();
      if (error) toast.error('فشل تحميل إعدادات الأفلام: ' + error.message);
      const val = (data?.value as any) ?? {};
      setConfig({
        timpdKeys: Array.isArray(val.timpdKeys) && val.timpdKeys.length ? val.timpdKeys : [''],
        extensions: Array.isArray(val.extensions) && val.extensions.length
          ? val.extensions.map((e: any) => ({ name: e?.name ?? '', url: e?.url ?? '', enabled: e?.enabled !== false }))
          : [{ name: '', url: '', enabled: true }],
        enabled: val.enabled !== false,
      });
      setLoading(false);
    })();
  }, []);

  const save = async () => {
    setSaving(true);
    try {
      const payload: MoviesConfig = {
        enabled: config.enabled,
        timpdKeys: config.timpdKeys.map(k => k.trim()).filter(Boolean),
        extensions: config.extensions
          .map(e => ({ name: e.name.trim(), url: e.url.trim(), enabled: e.enabled }))
          .filter(e => e.url.length > 0),
      };
      await adminDb.upsert('system_settings', {
        key: SETTINGS_KEY,
        value: payload,
        description: 'Movies engine config: TIMPD keys + extension repositories',
      }, true);
      toast.success('تم حفظ إعدادات الأفلام — سيستلمها التطبيق من السيرفر');
    } catch (err: any) {
      toast.error('فشل الحفظ: ' + err.message);
    } finally {
      setSaving(false);
    }
  };

  // ------- keys
  const setKey = (i: number, v: string) =>
    setConfig(c => ({ ...c, timpdKeys: c.timpdKeys.map((k, idx) => (idx === i ? v : k)) }));
  const addKey = () => setConfig(c => ({ ...c, timpdKeys: [...c.timpdKeys, ''] }));
  const removeKey = (i: number) =>
    setConfig(c => ({ ...c, timpdKeys: c.timpdKeys.length > 1 ? c.timpdKeys.filter((_, idx) => idx !== i) : [''] }));
  const moveKey = (i: number, dir: -1 | 1) =>
    setConfig(c => {
      const arr = [...c.timpdKeys];
      const j = i + dir;
      if (j < 0 || j >= arr.length) return c;
      [arr[i], arr[j]] = [arr[j], arr[i]];
      return { ...c, timpdKeys: arr };
    });

  // ------- extensions
  const setExt = (i: number, patch: Partial<MovieExtension>) =>
    setConfig(c => ({ ...c, extensions: c.extensions.map((e, idx) => (idx === i ? { ...e, ...patch } : e)) }));
  const addExt = () =>
    setConfig(c => ({ ...c, extensions: [...c.extensions, { name: '', url: '', enabled: true }] }));
  const removeExt = (i: number) =>
    setConfig(c => ({
      ...c,
      extensions: c.extensions.length > 1
        ? c.extensions.filter((_, idx) => idx !== i)
        : [{ name: '', url: '', enabled: true }],
    }));

  if (loading) {
    return <p className="text-muted-foreground text-sm">جارٍ تحميل إعدادات الأفلام...</p>;
  }

  return (
    <div className="space-y-6">
      <Card className="border-border bg-card">
        <CardHeader className="flex flex-row items-center justify-between">
          <CardTitle className="flex items-center gap-2 text-lg font-bold text-foreground">
            <Film className="w-5 h-5 text-primary" />
            قسم الأفلام
          </CardTitle>
          <div className="flex items-center gap-3">
            <Label className="text-sm text-muted-foreground">تشغيل القسم</Label>
            <Switch checked={config.enabled} onCheckedChange={v => setConfig(c => ({ ...c, enabled: v }))} />
          </div>
        </CardHeader>
        <CardContent>
          <p className="text-sm text-muted-foreground">
            كل ما تضعه هنا يصل إلى محرك الأفلام في التطبيق من السيرفر مباشرة، بدون بناء نسخة جديدة.
          </p>
        </CardContent>
      </Card>

      {/* TIMPD keys */}
      <Card className="border-border bg-card">
        <CardHeader className="flex flex-row items-center justify-between">
          <CardTitle className="flex items-center gap-2 text-base font-bold text-foreground">
            <Key className="w-4 h-4 text-primary" />
            مفاتيح TIMPD
          </CardTitle>
          <Button size="sm" onClick={addKey} className="bg-primary text-primary-foreground">
            <Plus className="w-4 h-4 mr-2" />
            إضافة مفتاح آخر
          </Button>
        </CardHeader>
        <CardContent className="space-y-3">
          <p className="text-xs text-muted-foreground">
            يُستخدم المفتاح الأول دائماً. إذا تعرّض للحظر أو انتهت حصته ينتقل التطبيق تلقائياً إلى المفتاح التالي بالترتيب.
          </p>
          {config.timpdKeys.map((k, i) => (
            <div key={i} className="flex items-center gap-2">
              <span className="w-14 shrink-0 text-xs text-muted-foreground">
                {i === 0 ? 'أساسي' : `بديل ${i}`}
              </span>
              <Input
                value={k}
                onChange={e => setKey(i, e.target.value)}
                placeholder={`مفتاح ${i + 1}`}
                className="bg-secondary border-border font-mono text-sm"
              />
              <Button variant="ghost" size="icon" className="h-8 w-8" disabled={i === 0}
                onClick={() => moveKey(i, -1)}>
                <ArrowUp className="w-4 h-4" />
              </Button>
              <Button variant="ghost" size="icon" className="h-8 w-8" disabled={i === config.timpdKeys.length - 1}
                onClick={() => moveKey(i, 1)}>
                <ArrowDown className="w-4 h-4" />
              </Button>
              <Button variant="ghost" size="icon" className="h-8 w-8 text-destructive hover:text-destructive"
                onClick={() => removeKey(i)}>
                <Trash2 className="w-4 h-4" />
              </Button>
            </div>
          ))}
        </CardContent>
      </Card>

      {/* Extensions */}
      <Card className="border-border bg-card">
        <CardHeader className="flex flex-row items-center justify-between">
          <CardTitle className="flex items-center gap-2 text-base font-bold text-foreground">
            <Puzzle className="w-4 h-4 text-primary" />
            الإضافات (Extensions)
          </CardTitle>
          <Button size="sm" onClick={addExt} className="bg-primary text-primary-foreground">
            <Plus className="w-4 h-4 mr-2" />
            المزيد
          </Button>
        </CardHeader>
        <CardContent className="space-y-4">
          <p className="text-xs text-muted-foreground">
            روابط مستودعات الإضافات التي يجب على المحرك تحميلها مباشرة عند التشغيل. اضغط "المزيد" لإضافة خانة جديدة.
          </p>
          {config.extensions.map((ext, i) => (
            <div key={i} className="space-y-2 rounded-lg border border-border bg-secondary/40 p-3">
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-medium text-muted-foreground">إضافة {i + 1}</span>
                <div className="flex items-center gap-2">
                  <Label className="text-xs text-muted-foreground">مفعّلة</Label>
                  <Switch checked={ext.enabled} onCheckedChange={v => setExt(i, { enabled: v })} />
                  <Button variant="ghost" size="icon" className="h-8 w-8 text-destructive hover:text-destructive"
                    onClick={() => removeExt(i)}>
                    <Trash2 className="w-4 h-4" />
                  </Button>
                </div>
              </div>
              <Input
                value={ext.name}
                onChange={e => setExt(i, { name: e.target.value })}
                placeholder="اسم الإضافة (اختياري)"
                className="bg-background border-border"
              />
              <Input
                value={ext.url}
                onChange={e => setExt(i, { url: e.target.value })}
                placeholder="https://.../plugins.json"
                className="bg-background border-border font-mono text-sm"
                dir="ltr"
              />
            </div>
          ))}
        </CardContent>
      </Card>

      <Button onClick={save} disabled={saving} className="w-full bg-primary text-primary-foreground">
        <Save className="w-4 h-4 mr-2" />
        {saving ? 'جارٍ الحفظ...' : 'حفظ إعدادات الأفلام'}
      </Button>
    </div>
  );
};

export default MoviesManager;
