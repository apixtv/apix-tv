import React, { useEffect, useRef, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { Badge } from '@/components/ui/badge';
import { Upload, Loader2, Rocket, Package, ShieldCheck, Power, CheckCircle2 } from 'lucide-react';
import { toast } from 'sonner';

const LAUNCHER_PACKAGE = 'com.apix.launcher';
const MAX_APK_BYTES = 180 * 1024 * 1024;

interface LauncherUpdateConfig {
  packageName: string;
  targetVersionCode: number;
  versionName: string;
  message: string;
  downloadUrl: string;
  storagePath: string;
  sha256: string;
  isActive: boolean;
  forceUpdate: boolean;
  requiredVersionCode: number;
  releasedAt: number;
  deleted?: boolean;
}

const sha256 = async (file: File): Promise<string> => {
  if (!globalThis.crypto?.subtle) throw new Error('SHA-256 غير متاح في هذا المتصفح');
  const digest = await globalThis.crypto.subtle.digest('SHA-256', await file.arrayBuffer());
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
};

const LauncherUpdateManager: React.FC = () => {
  const [versionName, setVersionName] = useState('1.0');
  const [targetVersionCode, setTargetVersionCode] = useState('16');
  const [message, setMessage] = useState('');
  const [forceUpdate, setForceUpdate] = useState(false);
  const [currentUpdate, setCurrentUpdate] = useState<LauncherUpdateConfig | null>(null);
  const [uploaded, setUploaded] = useState<{ path: string; url: string; sha256: string; name: string } | null>(null);
  const [uploading, setUploading] = useState(false);
  const [saving, setSaving] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    let mounted = true;
    (async () => {
      try {
        const { data, error } = await supabase
          .from('system_settings')
          .select('value')
          .eq('key', 'launcherUpdate')
          .maybeSingle();
        if (error) throw error;
        if (mounted && data?.value) setCurrentUpdate(data.value as unknown as LauncherUpdateConfig);
      } catch (error: any) {
        toast.error(`تعذّر تحميل إعداد تحديث Launcher: ${error?.message ?? 'خطأ'}`);
      }
    })();
    return () => { mounted = false; };
  }, []);

  const handleUpload = async (file: File) => {
    if (!file.name.toLowerCase().endsWith('.apk')) {
      toast.error('اختر ملف APK فقط');
      return;
    }
    if (file.size <= 0 || file.size > MAX_APK_BYTES) {
      toast.error('حجم ملف APK غير صالح أو يتجاوز 180 MB');
      return;
    }
    setUploading(true);
    try {
      const hash = await sha256(file);
      const safeVersion = (versionName.trim() || 'launcher').replace(/[^\w.-]+/g, '_');
      const safeFile = file.name.replace(/[^\w.-]+/g, '_');
      const path = `launcher/releases/${safeVersion}-${targetVersionCode || 'new'}-${Date.now()}-${safeFile}`;
      const { error } = await supabase.storage
        .from('app-builds')
        .upload(path, file, {
          contentType: 'application/vnd.android.package-archive',
          upsert: false,
        });
      if (error) throw error;
      const { data } = supabase.storage.from('app-builds').getPublicUrl(path);
      setUploaded({ path, url: data.publicUrl, sha256: hash, name: file.name });
      toast.success('تم رفع APK وحساب SHA-256');
    } catch (error: any) {
      toast.error(`فشل رفع APK: ${error?.message ?? 'خطأ'}`);
    } finally {
      setUploading(false);
      if (fileRef.current) fileRef.current.value = '';
    }
  };

  const handlePublish = async () => {
    const code = Number.parseInt(targetVersionCode, 10);
    if (!uploaded) {
      toast.error('ارفع ملف APK قبل نشر التحديث');
      return;
    }
    if (!Number.isInteger(code) || code < 1) {
      toast.error('أدخل versionCode صحيحاً يطابق النسخة المبنية');
      return;
    }
    if (!versionName.trim() || !message.trim()) {
      toast.error('أدخل اسم الإصدار ورسالة التحديث');
      return;
    }

    setSaving(true);
    const update: LauncherUpdateConfig = {
      packageName: LAUNCHER_PACKAGE,
      targetVersionCode: code,
      versionName: versionName.trim(),
      message: message.trim(),
      downloadUrl: uploaded.url,
      storagePath: uploaded.path,
      sha256: uploaded.sha256,
      isActive: true,
      forceUpdate,
      requiredVersionCode: forceUpdate ? code : 0,
      releasedAt: Date.now(),
      deleted: false,
    };
    try {
      await adminDb.upsert('system_settings', {
        key: 'launcherUpdate',
        value: update,
        description: 'APiX TV Launcher update',
      });
      setCurrentUpdate(update);
      toast.success('تم نشر تحديث APiX TV Launcher');
    } catch (error: any) {
      toast.error(`فشل نشر التحديث: ${error?.message ?? 'خطأ'}`);
    } finally {
      setSaving(false);
    }
  };

  const handleDisable = async () => {
    if (!currentUpdate) return;
    const update = { ...currentUpdate, isActive: false, forceUpdate: false, requiredVersionCode: 0 };
    try {
      await adminDb.upsert('system_settings', {
        key: 'launcherUpdate',
        value: update,
        description: 'APiX TV Launcher update',
      });
      setCurrentUpdate(update);
      setForceUpdate(false);
      toast.success('تم إيقاف عرض تحديث Launcher');
    } catch (error: any) {
      toast.error(`تعذّر إيقاف التحديث: ${error?.message ?? 'خطأ'}`);
    }
  };

  return (
    <div className="space-y-6">
      <Card className="border-border bg-card">
        <CardHeader>
          <CardTitle className="flex items-center gap-2">
            <Package className="w-5 h-5 text-primary" />
            تحديث APiX TV Launcher
          </CardTitle>
          <CardDescription>
            هذا القسم مستقل عن تحديث تطبيق APiX الأساسي. ارفع APK الخاص بالمشغّل وحدد versionCode ورسالة الإصدار.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="rounded-lg border border-border bg-secondary/40 p-3 space-y-1">
            <p className="text-sm text-muted-foreground">Package name المستهدف</p>
            <p dir="ltr" className="font-mono text-sm text-foreground">{LAUNCHER_PACKAGE}</p>
          </div>

          <div className="space-y-2">
            <Label>ملف APK للمشغّل</Label>
            <input
              ref={fileRef}
              type="file"
              accept=".apk,application/vnd.android.package-archive"
              className="hidden"
              onChange={(event) => {
                const file = event.target.files?.[0];
                if (file) void handleUpload(file);
              }}
            />
            <Button type="button" variant="outline" className="w-full" onClick={() => fileRef.current?.click()} disabled={uploading}>
              {uploading
                ? <><Loader2 className="w-4 h-4 ml-2 animate-spin" /> جارٍ الرفع والتحقق...</>
                : <><Upload className="w-4 h-4 ml-2" /> رفع ملف APK</>}
            </Button>
            {uploaded && (
              <div className="rounded-lg border border-emerald-500/30 bg-emerald-500/5 p-3 space-y-1">
                <div className="flex items-center gap-2 text-sm text-foreground">
                  <CheckCircle2 className="w-4 h-4 text-emerald-500" />
                  {uploaded.name}
                </div>
                <p dir="ltr" className="break-all font-mono text-xs text-muted-foreground">SHA-256: {uploaded.sha256}</p>
              </div>
            )}
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-2">
              <Label>اسم الإصدار</Label>
              <Input value={versionName} onChange={(e) => setVersionName(e.target.value)} placeholder="مثال: 1.2" />
            </div>
            <div className="space-y-2">
              <Label>versionCode داخل APK</Label>
              <Input type="number" min="1" dir="ltr" value={targetVersionCode} onChange={(e) => setTargetVersionCode(e.target.value)} placeholder="16" />
            </div>
          </div>

          <div className="space-y-2">
            <Label>رسالة التحديث</Label>
            <Textarea value={message} onChange={(e) => setMessage(e.target.value)} placeholder="اكتب ملاحظات الإصدار التي ستظهر على التلفزيون..." className="min-h-[90px]" />
          </div>

          <div className="flex items-center justify-between gap-4 rounded-lg border border-border bg-secondary/30 p-3">
            <div>
              <p className="text-sm font-medium text-foreground">إجبار التحديث</p>
              <p className="mt-1 text-xs text-muted-foreground">يمنع تخطي شاشة التحديث؛ ويظل تثبيت APK بموافقة Android.</p>
            </div>
            <Switch checked={forceUpdate} onCheckedChange={setForceUpdate} />
          </div>

          <Button onClick={handlePublish} disabled={saving || uploading || !uploaded} className="w-full">
            {saving ? <Loader2 className="w-4 h-4 ml-2 animate-spin" /> : <Rocket className="w-4 h-4 ml-2" />}
            نشر تحديث Launcher
          </Button>
        </CardContent>
      </Card>

      {currentUpdate && (
        <Card className="border-border bg-card">
          <CardHeader>
            <CardTitle className="flex items-center justify-between gap-3 text-base">
              <span className="flex items-center gap-2"><ShieldCheck className="w-4 h-4 text-primary" /> الإصدار المنشور للمشغّل</span>
              <Badge variant={currentUpdate.isActive ? 'default' : 'secondary'}>{currentUpdate.isActive ? 'مفعّل' : 'متوقف'}</Badge>
            </CardTitle>
          </CardHeader>
          <CardContent className="space-y-3 text-sm">
            <div className="flex justify-between gap-3"><span className="text-muted-foreground">الإصدار</span><span>{currentUpdate.versionName}</span></div>
            <div className="flex justify-between gap-3"><span className="text-muted-foreground">versionCode</span><span dir="ltr">{currentUpdate.targetVersionCode}</span></div>
            <div className="flex justify-between gap-3"><span className="text-muted-foreground">إجبار التحديث</span><span>{currentUpdate.forceUpdate ? 'نعم' : 'لا'}</span></div>
            <p className="text-muted-foreground">{currentUpdate.message}</p>
            <Button type="button" variant="outline" className="w-full" onClick={handleDisable} disabled={!currentUpdate.isActive}>
              <Power className="w-4 h-4 ml-2" /> إيقاف هذا التحديث
            </Button>
          </CardContent>
        </Card>
      )}
    </div>
  );
};

export default LauncherUpdateManager;
