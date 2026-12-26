import React, { useEffect, useRef, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { inspectTheme } from '@/lib/themeZip';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { CheckCircle2, Download, Loader2, Palette, Pencil, RotateCcw, Trash2, Upload } from 'lucide-react';
import { toast } from 'sonner';

/**
 * Server-side app theme. The app reads system_settings.appTheme at startup:
 *  - active = "classic"  → the app's own Classic design.
 *  - active = <themeId>  → the app downloads that package once (with a loading screen),
 *    verifies sha256 + the engine's full package validation, then applies it.
 * Packages live in the public app-builds bucket under themes/.
 */
export interface ServerTheme {
  themeId: string; name: string; version: string; author: string; description: string;
  screens: string[]; sha256: string; bytes: number; storagePath: string; url: string;
  previewUrl?: string; previewPath?: string; uploadedAt: number;
}
/** showThemes: the users' «الثيمات» button (hidden by default). Read live by the app. */
export interface AppThemeConfig { active: string; themes: ServerTheme[]; showThemes?: boolean; updatedAt?: number }

const KEY = 'appTheme';
const BUCKET = 'app-builds';
const CLASSIC = 'classic';

const AppThemeManager: React.FC = () => {
  const [config, setConfig] = useState<AppThemeConfig>({ active: CLASSIC, themes: [] });
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    (async () => {
      const { data } = await supabase.from('system_settings').select('value').eq('key', KEY).maybeSingle();
      const v = (data?.value as any) ?? {};
      setConfig({ active: typeof v.active === 'string' ? v.active : CLASSIC, themes: Array.isArray(v.themes) ? v.themes : [], showThemes: v.showThemes === true });
      setLoaded(true);
    })();
  }, []);

  const save = async (next: AppThemeConfig, okMsg: string) => {
    const value = { ...next, updatedAt: Date.now() };
    await adminDb.upsert('system_settings', { key: KEY, value, description: 'App Theme (server-applied)' });
    setConfig(value);
    toast.success(okMsg);
  };

  const handleUpload = async (file: File) => {
    if (!file.name.toLowerCase().endsWith('.zip')) { toast.error('الملف يجب أن يكون حزمة ثيم بصيغة ZIP'); return; }
    setBusy('upload');
    try {
      const info = await inspectTheme(file);
      const stamp = Date.now();
      const safe = `${info.themeId}/${info.version.replace(/[^\w.-]+/g, '_')}-${stamp}`;
      const storagePath = `themes/${safe}.zip`;
      const up = await supabase.storage.from(BUCKET).upload(storagePath, file, { contentType: 'application/zip', upsert: true });
      if (up.error) throw up.error;
      let previewPath: string | undefined; let previewUrl: string | undefined;
      if (info.preview) {
        previewPath = `themes/${safe}-preview.jpg`;
        const pu = await supabase.storage.from(BUCKET).upload(previewPath, info.preview, { contentType: info.preview.type, upsert: true });
        if (!pu.error) previewUrl = supabase.storage.from(BUCKET).getPublicUrl(previewPath).data.publicUrl; else previewPath = undefined;
      }
      const entry: ServerTheme = {
        themeId: info.themeId, name: info.name, version: info.version, author: info.author, description: info.description,
        screens: info.screens, sha256: info.sha256, bytes: info.bytes, storagePath,
        url: supabase.storage.from(BUCKET).getPublicUrl(storagePath).data.publicUrl,
        previewUrl, previewPath, uploadedAt: stamp,
      };
      // A newer upload of the same theme replaces the old one (old files are removed).
      const old = config.themes.find((t) => t.themeId === info.themeId);
      if (old) await supabase.storage.from(BUCKET).remove([old.storagePath, old.previewPath].filter(Boolean) as string[]).catch(() => null);
      const themes = [entry, ...config.themes.filter((t) => t.themeId !== info.themeId)];
      await save({ ...config, themes }, `تم رفع "${info.name}" ${info.version}. اضغط "تطبيق" ليصل للمستخدمين.`);
    } catch (e: any) {
      toast.error(`تعذر رفع الثيم: ${e?.message ?? 'خطأ'}`);
    } finally {
      setBusy(null);
      if (fileRef.current) fileRef.current.value = '';
    }
  };

  const apply = async (id: string) => {
    setBusy(id);
    try { await save({ ...config, active: id }, id === CLASSIC ? 'سيعود التطبيق للمظهر الكلاسيكي عند فتحه' : 'سيُنزَّل الثيم ويُطبَّق عند فتح التطبيق'); }
    catch (e: any) { toast.error(`فشل الحفظ: ${e?.message ?? 'خطأ'}`); }
    finally { setBusy(null); }
  };

  const remove = async (t: ServerTheme) => {
    if (!confirm(`حذف الثيم "${t.name}" من السيرفر؟`)) return;
    setBusy(t.themeId);
    try {
      await supabase.storage.from(BUCKET).remove([t.storagePath, t.previewPath].filter(Boolean) as string[]).catch(() => null);
      const themes = config.themes.filter((x) => x.themeId !== t.themeId);
      await save({ ...config, active: config.active === t.themeId ? CLASSIC : config.active, themes }, 'تم حذف الثيم');
    } catch (e: any) { toast.error(`فشل الحذف: ${e?.message ?? 'خطأ'}`); }
    finally { setBusy(null); }
  };

  const toggleShowThemes = async (on: boolean) => {
    setBusy('showThemes');
    try { await save({ ...config, showThemes: on }, on ? 'زر «الثيمات» ظاهر للمستخدمين الآن' : 'تم إخفاء زر «الثيمات»'); }
    catch (e: any) { toast.error(`فشل الحفظ: ${e?.message ?? 'خطأ'}`); }
    finally { setBusy(null); }
  };

  /** Renames the theme as it appears in the panel and in the app's «الثيمات» list (the ZIP is unchanged). */
  const rename = async (t: ServerTheme) => {
    const next = window.prompt('الاسم الجديد للثيم', t.name)?.trim();
    if (!next || next === t.name) return;
    if (next.length > 60) { toast.error('الاسم طويل جداً (60 حرفاً كحد أقصى)'); return; }
    setBusy(t.themeId);
    try {
      const themes = config.themes.map((x) => (x.themeId === t.themeId ? { ...x, name: next } : x));
      await save({ ...config, themes }, `تمت إعادة التسمية إلى "${next}"`);
    } catch (e: any) { toast.error(`فشل الحفظ: ${e?.message ?? 'خطأ'}`); }
    finally { setBusy(null); }
  };

  /** Downloads the uploaded ZIP again, byte for byte, so it can be kept or re-uploaded. */
  const download = async (t: ServerTheme) => {
    setBusy(`dl:${t.themeId}`);
    const fileName = `${t.themeId}-${t.version}.zip`.replace(/[^\w.-]+/g, '_');
    try {
      const { data, error } = await supabase.storage.from(BUCKET).download(t.storagePath);
      const blob = !error && data ? data : await fetch(t.url).then((r) => { if (!r.ok) throw new Error(`HTTP ${r.status}`); return r.blob(); });
      const href = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = href; a.download = fileName; document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(href), 5000);
      toast.success(`تم تنزيل ${fileName}`);
    } catch (e: any) {
      toast.error(`تعذر تنزيل الثيم: ${e?.message ?? 'الملف غير موجود على السيرفر'}`);
    } finally { setBusy(null); }
  };

  const Row = ({ id, title, subtitle, preview, theme }: { id: string; title: string; subtitle: string; preview?: string; theme?: ServerTheme }) => {
    const active = config.active === id;
    return (
      <div className={`flex gap-4 items-center p-3 rounded-xl border ${active ? 'border-primary bg-primary/5' : 'border-border bg-secondary/40'}`}>
        <div className="w-28 h-16 rounded-lg overflow-hidden bg-black/60 shrink-0 flex items-center justify-center">
          {preview ? <img src={preview} alt="" className="w-full h-full object-cover" /> : <Palette className="w-6 h-6 text-muted-foreground" />}
        </div>
        <div className="flex-1 min-w-0">
          <p className="font-medium text-foreground truncate">{title}</p>
          <p className="text-xs text-muted-foreground line-clamp-2">{subtitle}</p>
          {active && <p className="text-xs text-primary mt-1 flex items-center gap-1"><CheckCircle2 className="w-3 h-3" />المظهر الحالي للتطبيق</p>}
        </div>
        <div className="flex flex-col gap-2 shrink-0">
          <Button size="sm" disabled={!loaded || active || busy !== null} onClick={() => apply(id)}>
            {busy === id ? <Loader2 className="w-4 h-4 animate-spin" /> : id === CLASSIC ? <RotateCcw className="w-4 h-4 ml-1" /> : null}
            {id === CLASSIC ? 'استعادة' : 'تطبيق'}
          </Button>
          {theme && (
            <div className="flex gap-1">
              <Button size="sm" variant="ghost" title="إعادة التسمية" aria-label="إعادة التسمية" disabled={busy !== null} onClick={() => rename(theme)}>
                <Pencil className="w-4 h-4" />
              </Button>
              <Button size="sm" variant="ghost" title="تنزيل ملف الثيم ZIP" aria-label="تنزيل ملف الثيم" disabled={busy !== null} onClick={() => download(theme)}>
                {busy === `dl:${theme.themeId}` ? <Loader2 className="w-4 h-4 animate-spin" /> : <Download className="w-4 h-4" />}
              </Button>
            </div>
          )}
          {theme && (
            <Button size="sm" variant="ghost" className="text-destructive" disabled={busy !== null} onClick={() => remove(theme)}>
              <Trash2 className="w-4 h-4" />
            </Button>
          )}
        </div>
      </div>
    );
  };

  return (
    <Card className="border-border bg-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><Palette className="w-5 h-5 text-primary" />مظهر التطبيق (الثيم)</CardTitle>
        <CardDescription>
          المظهر الكلاسيكي هو الافتراضي. ارفع حزمة ثيم ZIP ثم اضغط "تطبيق": عند فتح التطبيق يفحص السيرفر، وإذا وجد ثيماً جديداً
          يظهر شريط تحميل مرة واحدة فقط، ثم يُطبَّق الثيم. أي حزمة لا تجتاز فحص التطبيق تُرفض ويبقى المظهر الكلاسيكي.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="flex items-center justify-between gap-4 p-3 rounded-xl border border-border bg-secondary/40">
          <div className="min-w-0">
            <p className="font-medium text-foreground">إظهار الثيمات</p>
            <p className="text-xs text-muted-foreground">
              عند التشغيل يظهر زر «الثيمات» في الواجهة الرئيسية (التصميم الأصلي والثيمات) ليختار المستخدم أي ثيم مرفوع هنا أو يرجع للتصميم الأصلي.
              يصل التغيير للتطبيق خلال دقيقة دون تحديثه.
            </p>
          </div>
          <Switch checked={config.showThemes === true} disabled={!loaded || busy !== null} onCheckedChange={toggleShowThemes} aria-label="إظهار الثيمات" />
        </div>
        <input ref={fileRef} type="file" accept=".zip,application/zip" className="hidden"
          onChange={(e) => { const f = e.target.files?.[0]; if (f) handleUpload(f); }} />
        <Button type="button" variant="outline" className="w-full" disabled={!loaded || busy !== null} onClick={() => fileRef.current?.click()}>
          {busy === 'upload' ? <><Loader2 className="w-4 h-4 ml-2 animate-spin" />جارٍ الفحص والرفع...</> : <><Upload className="w-4 h-4 ml-2" />رفع ثيم ZIP</>}
        </Button>
        <Row id={CLASSIC} title="الكلاسيكي" subtitle="التصميم الأصلي للتطبيق" />
        {config.themes.map((t) => (
          <Row key={t.themeId} id={t.themeId} theme={t} preview={t.previewUrl}
            title={`${t.name}  ${t.version}`}
            subtitle={[t.author, `${(t.bytes / 1024).toFixed(0)} KB`, t.description].filter(Boolean).join(' — ')} />
        ))}
      </CardContent>
    </Card>
  );
};

export default AppThemeManager;
