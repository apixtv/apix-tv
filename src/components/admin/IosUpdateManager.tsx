import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { Smartphone, Rocket, ShieldOff } from 'lucide-react';
import { toast } from 'sonner';

/** Stored in system_settings.iosAppUpdate; read by the iOS app at launch (CloudAPI.fetchIosUpdate). */
export interface IosUpdateConfig {
  isActive: boolean;
  forceUpdate: boolean;
  versionName: string;
  requiredBuild: number;
  message: string;
  downloadUrl: string;
  releasedAt?: number;
}

export function normalizeIosUpdate(raw: Partial<IosUpdateConfig> | null | undefined): IosUpdateConfig {
  const build = Number(raw?.requiredBuild ?? 0);
  return {
    isActive: !!raw?.isActive,
    forceUpdate: !!raw?.forceUpdate,
    versionName: String(raw?.versionName ?? '').trim(),
    requiredBuild: Number.isFinite(build) && build > 0 ? Math.floor(build) : 0,
    message: String(raw?.message ?? '').trim(),
    downloadUrl: String(raw?.downloadUrl ?? '').trim(),
    releasedAt: raw?.releasedAt,
  };
}

const IosUpdateManager: React.FC = () => {
  const [cfg, setCfg] = useState<IosUpdateConfig>(normalizeIosUpdate(null));
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    (async () => {
      const { data } = await supabase.from('system_settings').select('value').eq('key', 'iosAppUpdate').maybeSingle();
      if (data?.value) setCfg(normalizeIosUpdate(data.value as Partial<IosUpdateConfig>));
    })();
  }, []);

  const save = async (next: IosUpdateConfig, okMessage: string) => {
    if (next.isActive && !next.versionName && next.requiredBuild <= 0) {
      toast.error('أدخل رقم الإصدار أو رقم البناء المطلوب');
      return;
    }
    if (next.isActive && next.downloadUrl && !/^https?:\/\//i.test(next.downloadUrl)) {
      toast.error('رابط التحديث يجب أن يبدأ بـ https://');
      return;
    }
    setSaving(true);
    try {
      await adminDb.upsert('system_settings', { key: 'iosAppUpdate', value: next, description: 'iOS App Update Config' });
      setCfg(next);
      toast.success(okMessage);
    } catch (e: unknown) {
      toast.error(`فشل الحفظ: ${e instanceof Error ? e.message : 'خطأ'}`);
    } finally {
      setSaving(false);
    }
  };

  return (
    <Card className="border-border bg-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><Smartphone className="w-5 h-5 text-primary" />تحديث تطبيق iOS</CardTitle>
        <CardDescription>
          يظهر للمستخدمين الذين يملكون إصداراً أقدم. عند تفعيل الإجبار لا يمكن استخدام التطبيق قبل التحديث.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-2">
            <Label>الإصدار الجديد (CFBundleShortVersionString)</Label>
            <Input dir="ltr" value={cfg.versionName} placeholder="1.2.0"
              onChange={(e) => setCfg({ ...cfg, versionName: e.target.value })} className="bg-secondary border-border" />
          </div>
          <div className="space-y-2">
            <Label>الحد الأدنى لرقم البناء (اختياري)</Label>
            <Input dir="ltr" type="number" min={0} value={cfg.requiredBuild || ''} placeholder="0"
              onChange={(e) => setCfg({ ...cfg, requiredBuild: Math.max(0, parseInt(e.target.value, 10) || 0) })}
              className="bg-secondary border-border" />
          </div>
        </div>
        <div className="space-y-2">
          <Label>رابط التحديث (IPA / TestFlight / صفحة التحميل)</Label>
          <Input dir="ltr" value={cfg.downloadUrl} placeholder="https://..."
            onChange={(e) => setCfg({ ...cfg, downloadUrl: e.target.value })} className="bg-secondary border-border font-mono" />
        </div>
        <div className="space-y-2">
          <Label>رسالة التحديث</Label>
          <Textarea value={cfg.message} placeholder="يرجى تحديث التطبيق للاستمرار"
            onChange={(e) => setCfg({ ...cfg, message: e.target.value })} className="bg-secondary border-border min-h-[70px]" />
        </div>
        <div className="flex items-center justify-between gap-4 p-3 rounded-lg bg-destructive/10 border border-destructive/40">
          <div>
            <p className="text-sm font-medium text-foreground">إجبار التحديث على iOS</p>
            <p className="text-xs text-muted-foreground mt-0.5">يغطي التطبيق بالكامل حتى يثبّت المستخدم الإصدار الجديد.</p>
          </div>
          <Switch checked={cfg.forceUpdate} onCheckedChange={(v) => setCfg({ ...cfg, forceUpdate: v })} />
        </div>
        <div className="flex gap-2">
          <Button className="flex-1" disabled={saving}
            onClick={() => save(normalizeIosUpdate({ ...cfg, isActive: true, releasedAt: Date.now() }), 'تم إطلاق تحديث iOS')}>
            <Rocket className="w-4 h-4 ml-2" /> إطلاق التحديث
          </Button>
          <Button variant="outline" disabled={saving || !cfg.isActive}
            onClick={() => save(normalizeIosUpdate({ ...cfg, isActive: false, forceUpdate: false }), 'تم إيقاف تحديث iOS')}>
            <ShieldOff className="w-4 h-4 ml-2" /> إيقاف
          </Button>
        </div>
        <p className="text-xs text-muted-foreground">
          الحالة الحالية: {cfg.isActive ? (cfg.forceUpdate ? 'مفعّل (إجباري)' : 'مفعّل (اختياري)') : 'متوقف'}
        </p>
      </CardContent>
    </Card>
  );
};

export default IosUpdateManager;
