import React, { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import { SunMedium } from 'lucide-react';
import { toast } from 'sonner';

/**
 * system_settings.playerUiConfig.showHdrButton — read by the Android, iOS and Windows
 * players. When off, the HDR button is hidden and the colour layer is disabled for everyone.
 */
const PlayerHdrSettings: React.FC = () => {
  const [enabled, setEnabled] = useState(false);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    (async () => {
      const { data } = await supabase.from('system_settings').select('value').eq('key', 'playerUiConfig').maybeSingle();
      const v = (data?.value as Record<string, unknown> | null) || {};
      setEnabled(!!v.showHdrButton);
    })();
  }, []);

  const persist = async (val: boolean) => {
    setSaving(true);
    try {
      const { data } = await supabase.from('system_settings').select('value').eq('key', 'playerUiConfig').maybeSingle();
      const next = { ...((data?.value as Record<string, unknown> | null) || {}), showHdrButton: val };
      await adminDb.upsert('system_settings', { key: 'playerUiConfig', value: next, description: 'Player UI Config' });
      setEnabled(val);
      toast.success(val ? 'زر HDR ظاهر الآن في مشغل التطبيق' : 'تم إخفاء زر HDR وتعطيله للمستخدمين');
    } catch {
      toast.error('فشل تحديث الإعداد');
    } finally {
      setSaving(false);
    }
  };

  return (
    <Card className="border-border bg-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><SunMedium className="w-5 h-5 text-primary" />زر HDR في المشغل</CardTitle>
        <CardDescription>
          طبقة ألوان فوق الفيديو فقط (Android وiOS وWindows): لا تعيد ترميز البث ولا تضغط على المعالج.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <div className="flex items-center justify-between p-3 rounded-md bg-background border border-border">
          <Label className="text-sm">إظهار زر HDR في مشغل التطبيق</Label>
          <Switch checked={enabled} disabled={saving} onCheckedChange={persist} />
        </div>
      </CardContent>
    </Card>
  );
};

export default PlayerHdrSettings;
