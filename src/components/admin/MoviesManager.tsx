import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { parseProviders, type MovieProvider } from '@/lib/movieProviders';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { Plus, Trash2, Save, Upload, Check } from 'lucide-react';
import { toast } from 'sonner';
interface MoviesConfig { enabled: boolean; timpdEnabled: boolean; vixsrcEnabled: boolean; timpdKeys: string[]; providers: MovieProvider[] }
const EMPTY: MoviesConfig = { enabled: true, timpdEnabled: true, vixsrcEnabled: true, timpdKeys: [''], providers: [] };
export default function MoviesManager() {
  const [config, setConfig] = useState(EMPTY);
  const [text, setText] = useState('[]');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  useEffect(() => { (async () => {
    try {
      const { data, error } = await supabase.from('system_settings').select('value').eq('key', 'movies_config').maybeSingle();
      if (error) throw error;
      const value = (data?.value ?? {}) as Partial<MoviesConfig>;
      const providers = parseProviders(JSON.stringify(value.providers ?? []));
      setConfig({ enabled: value.enabled !== false, timpdEnabled: value.timpdEnabled !== false,
        vixsrcEnabled: value.vixsrcEnabled !== false, timpdKeys: value.timpdKeys?.length ? value.timpdKeys : [''], providers });
      setText(JSON.stringify(providers, null, 2));
    } catch (e) { toast.error(e instanceof Error ? e.message : 'فشل التحميل'); }
    finally { setLoading(false); }
  })(); }, []);
  const apply = () => {
    try { const providers = parseProviders(text); setConfig(c => ({ ...c, providers })); toast.success('تم التحقق من السيرفرات'); }
    catch (e) { toast.error(e instanceof Error ? e.message : 'JSON غير صالح'); }
  };
  const save = async () => {
    setSaving(true);
    try {
      const providers = parseProviders(text);
      await adminDb.upsert('system_settings', { key: 'movies_config', value: { ...config, providers,
        timpdKeys: config.timpdKeys.map(k => k.trim()).filter(Boolean) }, description: 'Universal JSON movie providers' }, true);
      setConfig(c => ({ ...c, providers })); toast.success('تم حفظ إعدادات الأفلام');
    } catch (e) { toast.error(e instanceof Error ? e.message : 'فشل الحفظ'); }
    finally { setSaving(false); }
  };
  if (loading) return <p className="text-muted-foreground">جارٍ التحميل...</p>;
  return <div className="space-y-6">
    <section className="space-y-4 border-b border-border pb-5">
      <h2 className="text-xl font-bold text-foreground">محرك الأفلام</h2>
      {(['enabled', 'timpdEnabled', 'vixsrcEnabled'] as const).map((key, i) => <div key={key} className="flex items-center justify-between gap-4">
        <Label htmlFor={key}>{['قسم الأفلام', 'TIMPD', 'VixSrc'][i]}</Label>
        <Switch id={key} checked={config[key]} onCheckedChange={v => setConfig(c => ({ ...c, [key]: v }))} />
      </div>)}
    </section>
    <section className="space-y-3 border-b border-border pb-5">
      <div className="flex items-center justify-between"><h3 className="font-bold">مفاتيح TIMPD</h3><Button variant="outline" size="icon" aria-label="إضافة مفتاح" onClick={() => setConfig(c => ({ ...c, timpdKeys: [...c.timpdKeys, ''] }))}><Plus /></Button></div>
      {config.timpdKeys.map((key, i) => <div className="flex gap-2" key={i}><Input type="password" aria-label={`مفتاح TIMPD ${i + 1}`} value={key} onChange={e => setConfig(c => ({ ...c, timpdKeys: c.timpdKeys.map((k, j) => i === j ? e.target.value : k) }))} />
        <Button variant="ghost" size="icon" aria-label="حذف مفتاح" onClick={() => setConfig(c => ({ ...c, timpdKeys: c.timpdKeys.filter((_, j) => j !== i) }))}><Trash2 /></Button></div>)}
    </section>
    <section className="space-y-4">
      <h3 className="font-bold">سيرفرات المحرك العالمي — Providers JSON</h3>
      <Label htmlFor="providers-file" className="flex items-center gap-2"><Upload className="h-4 w-4" />رفع JSON / TXT</Label>
      <Input id="providers-file" type="file" accept=".json,.txt,application/json,text/plain" onChange={async e => {
        const file = e.target.files?.[0]; if (!file) return;
        if (file.size > 1_000_000) { toast.error('الملف أكبر من الحد المسموح'); return; }
        try { const content = await file.text(); const providers = parseProviders(content); setText(JSON.stringify(providers, null, 2)); setConfig(c => ({ ...c, providers })); }
        catch (err) { toast.error(err instanceof Error ? err.message : 'ملف غير صالح'); }
      }} />
      <Label htmlFor="providers-json">نص JSON</Label>
      <Textarea id="providers-json" dir="ltr" className="min-h-64 font-mono text-sm" value={text} onChange={e => setText(e.target.value)} />
      <Button variant="outline" onClick={apply}><Check className="h-4 w-4" />تحقق من السيرفرات</Button>
      {config.providers.map(provider => <div key={provider.id} className="flex items-center justify-between gap-4 border-b border-border py-3"><span>{provider.name}</span><Switch aria-label={`تفعيل ${provider.name}`} checked={provider.enabled} onCheckedChange={enabled => {
        const providers = config.providers.map(p => p.id === provider.id ? { ...p, enabled } : p);
        setConfig(c => ({ ...c, providers })); setText(JSON.stringify(providers, null, 2));
      }} /></div>)}
    </section>
    <Button className="w-full" disabled={saving} onClick={save}><Save className="h-4 w-4" />{saving ? 'جارٍ الحفظ...' : 'حفظ إعدادات الأفلام'}</Button>
  </div>;
}
