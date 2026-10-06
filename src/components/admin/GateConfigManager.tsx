import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { toast } from 'sonner';
import { Loader2, KeyRound, Send, DoorOpen, Server, Plus, Trash2 } from 'lucide-react';

type IptvServer = { code: string; name: string; url: string; format: 'm3u8' | 'ts'; enabled: boolean };

type GateConfig = {
  enabled: boolean;
  bypassCode: string;
  telegramUrl: string;
  title: string;
  subtitle: string;
  iptvServers: IptvServer[];
};

const DEFAULTS: GateConfig = {
  enabled: false,
  bypassCode: '2026',
  telegramUrl: 'https://t.me/apix_tv',
  title: 'تشغيل يدوي',
  subtitle: 'أدخل بيانات البث أو كود الدخول',
  iptvServers: [],
};

const GateConfigManager: React.FC = () => {
  const [cfg, setCfg] = useState<GateConfig>(DEFAULTS);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    (async () => {
      const { data } = await supabase
        .from('system_settings')
        .select('value')
        .eq('key', 'gateConfig')
        .maybeSingle();
      if (data?.value) setCfg({ ...DEFAULTS, ...(data.value as Partial<GateConfig>) });
      setLoading(false);
    })();
  }, []);

  const save = async () => {
    setSaving(true);
    try {
      await adminDb.upsert('system_settings', {
        key: 'gateConfig',
        value: cfg,
        description: 'Gate / login screen configuration',
      }, true);
      toast.success('تم الحفظ');
    } catch (e: any) {
      toast.error(`فشل الحفظ: ${e?.message || 'خطأ'}`);
    } finally {
      setSaving(false);
    }
  };

  if (loading) {
    return (
      <div className="flex items-center justify-center p-12">
        <Loader2 className="w-6 h-6 animate-spin text-muted-foreground" />
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="bg-card rounded-2xl p-6 border border-border space-y-5">
        <div className="flex items-start gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
            <DoorOpen className="w-5 h-5 text-primary" />
          </div>
          <div className="flex-1">
            <h3 className="text-lg font-bold text-foreground">شاشة الدخول الأمامية</h3>
            <p className="text-sm text-muted-foreground">
              تظهر قبل الصفحة الرئيسية وتسمح بإدخال روابط/مفاتيح يدوية أو كود تجاوز للدخول المباشر.
            </p>
          </div>
        </div>

        <div className="flex items-center justify-between gap-4 py-3 border-t border-border">
          <div>
            <p className="text-foreground font-medium">تفعيل شاشة الدخول</p>
            <p className="text-xs text-muted-foreground mt-1">عند الإيقاف يفتح التطبيق مباشرة على الصفحة الرئيسية.</p>
          </div>
          <Switch checked={cfg.enabled} onCheckedChange={(v) => setCfg({ ...cfg, enabled: v })} />
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="space-y-2">
            <Label className="flex items-center gap-2"><KeyRound className="w-4 h-4" /> كود التجاوز</Label>
            <Input
              dir="ltr"
              value={cfg.bypassCode}
              onChange={(e) => setCfg({ ...cfg, bypassCode: e.target.value })}
              placeholder="2026"
              className="font-mono"
            />
            <p className="text-xs text-muted-foreground">
              من يدخل هذا الكود سيُحفظ على هاتفه ويفتح التطبيق مباشرة في المرات القادمة.
            </p>
          </div>
          <div className="space-y-2">
            <Label className="flex items-center gap-2"><Send className="w-4 h-4" /> رابط قناة تلجرام</Label>
            <Input
              dir="ltr"
              value={cfg.telegramUrl}
              onChange={(e) => setCfg({ ...cfg, telegramUrl: e.target.value })}
              placeholder="https://t.me/your_channel"
            />
          </div>
          <div className="space-y-2">
            <Label>عنوان الشاشة</Label>
            <Input value={cfg.title} onChange={(e) => setCfg({ ...cfg, title: e.target.value })} />
          </div>
          <div className="space-y-2">
            <Label>وصف فرعي</Label>
            <Input value={cfg.subtitle} onChange={(e) => setCfg({ ...cfg, subtitle: e.target.value })} />
          </div>
        </div>

        <div className="flex justify-end pt-2">
          <Button onClick={save} disabled={saving} className="bg-primary text-primary-foreground">
            {saving ? <Loader2 className="w-4 h-4 mr-2 animate-spin" /> : null}
            حفظ الإعدادات
          </Button>
        </div>
      </div>

      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-start justify-between gap-3">
          <div>
            <h3 className="text-lg font-bold text-foreground flex items-center gap-2"><Server className="w-5 h-5 text-primary" /> بوابة سيرفرات IPTV</h3>
            <p className="text-sm text-muted-foreground">
              اربط كوداً قصيراً برابط السيرفر. المشترك يكتب الكود فقط (مثل 1 أو VIP1) في خانة الرابط داخل التطبيق، ولا يرى الرابط الحقيقي.
            </p>
          </div>
          <Button variant="outline" size="sm" onClick={() => setCfg({ ...cfg, iptvServers: [...cfg.iptvServers, { code: String(cfg.iptvServers.length + 1), name: '', url: '', format: 'm3u8', enabled: true }] })}>
            <Plus className="w-4 h-4 mr-1" /> إضافة سيرفر
          </Button>
        </div>

        {cfg.iptvServers.length === 0 && (
          <p className="text-sm text-muted-foreground border border-dashed border-border rounded-xl p-6 text-center">لا توجد سيرفرات بعد.</p>
        )}

        {cfg.iptvServers.map((s, i) => {
          const upd = (patch: Partial<IptvServer>) => {
            const list = [...cfg.iptvServers]; list[i] = { ...s, ...patch }; setCfg({ ...cfg, iptvServers: list });
          };
          return (
            <div key={i} className="grid grid-cols-1 md:grid-cols-12 gap-3 items-end border border-border rounded-xl p-3">
              <div className="md:col-span-2 space-y-1"><Label>الكود</Label><Input dir="ltr" className="font-mono" value={s.code} onChange={(e) => upd({ code: e.target.value.trim() })} /></div>
              <div className="md:col-span-3 space-y-1"><Label>الاسم</Label><Input value={s.name} onChange={(e) => upd({ name: e.target.value })} /></div>
              <div className="md:col-span-4 space-y-1"><Label>رابط السيرفر</Label><Input dir="ltr" placeholder="http://server.com:8080" value={s.url} onChange={(e) => upd({ url: e.target.value.trim() })} /></div>
              <div className="md:col-span-1 space-y-1"><Label>الصيغة</Label>
                <select className="h-10 w-full rounded-md border border-input bg-background px-2 text-sm text-foreground" value={s.format} onChange={(e) => upd({ format: e.target.value as 'm3u8' | 'ts' })}>
                  <option value="m3u8">m3u8</option><option value="ts">ts</option>
                </select>
              </div>
              <div className="md:col-span-1 flex items-center justify-center pb-2"><Switch checked={s.enabled} onCheckedChange={(v) => upd({ enabled: v })} /></div>
              <div className="md:col-span-1 flex justify-end">
                <Button variant="ghost" size="icon" className="text-destructive" onClick={() => setCfg({ ...cfg, iptvServers: cfg.iptvServers.filter((_, j) => j !== i) })}><Trash2 className="w-4 h-4" /></Button>
              </div>
            </div>
          );
        })}

        <div className="flex justify-end">
          <Button onClick={save} disabled={saving} className="bg-primary text-primary-foreground">
            {saving ? <Loader2 className="w-4 h-4 mr-2 animate-spin" /> : null}
            حفظ السيرفرات
          </Button>
        </div>
      </div>
    </div>
  );
};

export default GateConfigManager;
