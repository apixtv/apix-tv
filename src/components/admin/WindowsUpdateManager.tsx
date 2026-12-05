import React, { useEffect, useRef, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { Link2, Loader2, Monitor, Rocket, ShieldOff, Upload } from 'lucide-react';
import { toast } from 'sonner';

/**
 * Windows in-app updater config, read by the desktop app at startup
 * (system_settings.windowsAppUpdate). The installer is either uploaded to the
 * app-builds bucket or given as a direct link.
 */
interface WindowsUpdateConfig {
  isActive: boolean;
  forceUpdate: boolean;
  versionName: string;
  message: string;
  downloadUrl: string;
  fileType: 'msi' | 'exe';
  source: 'upload' | 'link';
  storagePath?: string;
  releasedAt?: number;
}

const KEY = 'windowsAppUpdate';
const VERSION_RE = /^\d+\.\d+\.\d+$/;

const typeFromName = (name: string): 'msi' | 'exe' =>
  name.toLowerCase().split('?')[0].endsWith('.exe') ? 'exe' : 'msi';

const WindowsUpdateManager: React.FC = () => {
  const [current, setCurrent] = useState<WindowsUpdateConfig | null>(null);
  const [versionName, setVersionName] = useState('');
  const [message, setMessage] = useState('');
  const [source, setSource] = useState<'upload' | 'link'>('upload');
  const [uploadedUrl, setUploadedUrl] = useState('');
  const [storagePath, setStoragePath] = useState<string | undefined>();
  const [fileType, setFileType] = useState<'msi' | 'exe'>('msi');
  const [directUrl, setDirectUrl] = useState('');
  const [forceUpdate, setForceUpdate] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [progressText, setProgressText] = useState('');
  const [saving, setSaving] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    (async () => {
      const { data } = await supabase.from('system_settings').select('value').eq('key', KEY).maybeSingle();
      const v = data?.value as unknown as WindowsUpdateConfig | undefined;
      if (!v) return;
      setCurrent(v);
      setVersionName(v.versionName ?? '');
      setMessage(v.message ?? '');
      setSource(v.source ?? 'upload');
      setForceUpdate(v.forceUpdate ?? true);
      setFileType(v.fileType ?? 'msi');
      if ((v.source ?? 'upload') === 'upload') {
        setUploadedUrl(v.downloadUrl ?? '');
        setStoragePath(v.storagePath);
      } else {
        setDirectUrl(v.downloadUrl ?? '');
      }
    })();
  }, []);

  const handleUpload = async (file: File) => {
    const lower = file.name.toLowerCase();
    if (!lower.endsWith('.msi') && !lower.endsWith('.exe')) {
      toast.error('الملف يجب أن يكون MSI أو EXE');
      return;
    }
    setUploading(true);
    setProgressText(`جارٍ رفع ${(file.size / 1024 / 1024).toFixed(1)} MB…`);
    try {
      const type = typeFromName(lower);
      const safeVersion = (versionName.trim() || `build-${Date.now()}`).replace(/[^\w.-]+/g, '_');
      const path = `windows/APiX-TV-${safeVersion}-${Date.now()}.${type}`;
      const { error } = await supabase.storage
        .from('app-builds')
        .upload(path, file, {
          contentType: type === 'msi' ? 'application/x-msi' : 'application/vnd.microsoft.portable-executable',
          upsert: true,
        });
      if (error) throw error;
      // remove the previous un-released upload, never the one the apps are downloading now
      if (storagePath && storagePath !== current?.storagePath) {
        await supabase.storage.from('app-builds').remove([storagePath]).catch(() => null);
      }
      const { data: pub } = supabase.storage.from('app-builds').getPublicUrl(path);
      setUploadedUrl(pub.publicUrl);
      setStoragePath(path);
      setFileType(type);
      toast.success('تم رفع ملف التثبيت');
    } catch (e: any) {
      toast.error(`فشل الرفع: ${e?.message ?? 'خطأ'}`);
    } finally {
      setUploading(false);
      setProgressText('');
      if (fileRef.current) fileRef.current.value = '';
    }
  };

  const downloadUrl = source === 'upload' ? uploadedUrl : directUrl.trim();
  const versionOk = VERSION_RE.test(versionName.trim());
  const canRelease = versionOk && !!downloadUrl && !uploading && !saving;

  const handleRelease = async () => {
    if (!canRelease) return;
    setSaving(true);
    const update: WindowsUpdateConfig = {
      isActive: true,
      forceUpdate,
      versionName: versionName.trim(),
      message: message.trim(),
      downloadUrl,
      fileType: source === 'upload' ? fileType : typeFromName(downloadUrl),
      source,
      storagePath: source === 'upload' ? storagePath : undefined,
      releasedAt: Date.now(),
    };
    try {
      await adminDb.upsert('system_settings', { key: KEY, value: update, description: 'Windows App Update Config' });
      if (current?.storagePath && current.storagePath !== update.storagePath) {
        await supabase.storage.from('app-builds').remove([current.storagePath]).catch(() => null);
      }
      setCurrent(update);
      toast.success(`تم إطلاق تحديث ويندوز ${update.versionName}`);
    } catch {
      toast.error('فشل حفظ التحديث');
    } finally {
      setSaving(false);
    }
  };

  const handleDisable = async () => {
    if (!current) return;
    const updated = { ...current, isActive: false, forceUpdate: false };
    try {
      await adminDb.upsert('system_settings', { key: KEY, value: updated, description: 'Windows App Update Config' });
      setCurrent(updated);
      toast.success('تم إيقاف تحديث ويندوز');
    } catch {
      toast.error('فشل الإيقاف');
    }
  };

  return (
    <Card className="border-primary/30" dir="rtl">
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <Monitor className="w-5 h-5 text-primary" /> تحديث نسخة الويندوز
        </CardTitle>
        <CardDescription>
          ضع رقم الإصدار وارفع ملف التثبيت أو ضع رابطاً مباشراً. تظهر شاشة التحديث في تطبيق الويندوز عند التشغيل
          لكل نسخة أقدم من هذا الرقم.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {current && (
          <div className="rounded-md border border-border p-3 text-sm flex flex-wrap items-center justify-between gap-2">
            <span>
              الحالي: <b>{current.versionName}</b> — {current.isActive ? (current.forceUpdate ? 'إجباري' : 'اختياري') : 'متوقف'}
            </span>
            {current.isActive && (
              <Button variant="outline" size="sm" onClick={handleDisable}>
                <ShieldOff className="w-4 h-4 ml-1" /> إيقاف التحديث
              </Button>
            )}
          </div>
        )}

        <div className="space-y-1.5">
          <Label>رقم الإصدار</Label>
          <Input dir="ltr" placeholder="1.0.1" value={versionName} onChange={(e) => setVersionName(e.target.value)} />
          {!versionOk && versionName.trim() !== '' && (
            <p className="text-xs text-destructive">الصيغة: رقم.رقم.رقم مثل 1.0.1 (نفس رقم نسخة الويندوز المبنية)</p>
          )}
        </div>

        <div className="flex gap-2">
          <Button type="button" variant={source === 'upload' ? 'default' : 'outline'} size="sm" onClick={() => setSource('upload')}>
            <Upload className="w-4 h-4 ml-1" /> رفع الملف
          </Button>
          <Button type="button" variant={source === 'link' ? 'default' : 'outline'} size="sm" onClick={() => setSource('link')}>
            <Link2 className="w-4 h-4 ml-1" /> رابط مباشر
          </Button>
        </div>

        {source === 'upload' ? (
          <div className="space-y-2">
            <input
              ref={fileRef}
              type="file"
              accept=".msi,.exe"
              className="hidden"
              onChange={(e) => e.target.files?.[0] && handleUpload(e.target.files[0])}
            />
            <Button type="button" variant="secondary" disabled={uploading} onClick={() => fileRef.current?.click()}>
              {uploading ? <Loader2 className="w-4 h-4 ml-1 animate-spin" /> : <Upload className="w-4 h-4 ml-1" />}
              {uploading ? progressText : 'اختر ملف MSI أو EXE'}
            </Button>
            {uploadedUrl && <p dir="ltr" className="text-xs text-muted-foreground break-all">{uploadedUrl}</p>}
          </div>
        ) : (
          <div className="space-y-1.5">
            <Label>رابط التحميل المباشر</Label>
            <Input dir="ltr" placeholder="https://…/APiX-TV-1.0.1.msi" value={directUrl} onChange={(e) => setDirectUrl(e.target.value)} />
            <p className="text-xs text-muted-foreground">
              رابط ينتهي بـ ‎.msi أو ‎.exe يُنزَّل ويُثبَّت داخل التطبيق؛ أي رابط آخر يُفتح في المتصفح.
            </p>
          </div>
        )}

        <div className="space-y-1.5">
          <Label>رسالة التحديث (اختياري)</Label>
          <Textarea rows={3} placeholder="ما الجديد في هذا الإصدار…" value={message} onChange={(e) => setMessage(e.target.value)} />
        </div>

        <div className="flex items-center justify-between rounded-md border border-border p-3">
          <div>
            <p className="font-medium text-sm">تحديث إجباري</p>
            <p className="text-xs text-muted-foreground">لا يمكن تجاوز الشاشة حتى يتم التحديث</p>
          </div>
          <Switch checked={forceUpdate} onCheckedChange={setForceUpdate} />
        </div>

        <Button className="w-full" disabled={!canRelease} onClick={handleRelease}>
          {saving ? <Loader2 className="w-4 h-4 ml-1 animate-spin" /> : <Rocket className="w-4 h-4 ml-1" />}
          إطلاق التحديث
        </Button>
      </CardContent>
    </Card>
  );
};

export default WindowsUpdateManager;
