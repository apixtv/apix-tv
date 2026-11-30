import { useEffect, useState } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { adminDb } from '@/lib/adminDb';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { Switch } from '@/components/ui/switch';
import { useToast } from '@/hooks/use-toast';
import { Crown, Plus, Trash2, X, Shield, Tv, Smartphone, Key, Copy, Check, Ban, RefreshCw, ChevronDown, ChevronUp } from 'lucide-react';
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu';

interface VipAdsRow {
  id: string;
  username: string;
  notes: string | null;
  starts_at: string;
  expires_at: string;
  device_ids: string[];
  active: boolean;
}

export interface VipDeviceRecord {
  device_id: string;
  device_name?: string;
  first_linked_at: string;
  last_seen_at: string;
  banned?: boolean;
  ban_reason?: string;
}

export interface VipAccessAccount {
  id: string;
  username: string;
  code: string;
  max_devices: number;
  starts_at: string;
  expires_at: string;
  active: boolean;
  notes?: string;
  linked_devices: VipDeviceRecord[];
}

const emptyAds = { username: '', notes: '', expires_at: '', device_ids: ['', '', '', '', ''], active: true };

const emptyAccess = {
  username: '',
  code: '',
  max_devices: 2,
  expires_at: '',
  active: true,
  notes: '',
};

export default function VipManager() {
  const { toast } = useToast();
  const [activeTab, setActiveTab] = useState<'ads' | 'access'>('access');

  // --- Tab 1: Ads Bypass State ---
  const [adsRows, setAdsRows] = useState<VipAdsRow[]>([]);
  const [loadingAds, setLoadingAds] = useState(true);
  const [draftAds, setDraftAds] = useState(emptyAds);
  const [editingAdsId, setEditingAdsId] = useState<string | null>(null);

  // --- Tab 2: Server / IPTV Access State ---
  const [accessAccounts, setAccessAccounts] = useState<VipAccessAccount[]>([]);
  const [loadingAccess, setLoadingAccess] = useState(true);
  const [draftAccess, setDraftAccess] = useState(emptyAccess);
  const [editingAccessId, setEditingAccessId] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [expandedAccounts, setExpandedAccounts] = useState<Set<string>>(new Set());

  const toggleAccountExpansion = (accountId: string) => {
    setExpandedAccounts((prev) => {
      const next = new Set(prev);
      if (next.has(accountId)) {
        next.delete(accountId);
      } else {
        next.add(accountId);
      }
      return next;
    });
  };

  // Load Ads Subscriptions
  const loadAds = async () => {
    setLoadingAds(true);
    const { data, error } = await supabase.functions.invoke('list-vip', { body: {} });
    if (error || !data?.success) {
      toast({ title: 'فشل تحميل اشتراكات الإعلانات', description: data?.error || error?.message || '', variant: 'destructive' });
      setAdsRows([]);
    } else {
      setAdsRows((data.rows || []) as VipAdsRow[]);
    }
    setLoadingAds(false);
  };

  // Load Server / IPTV Access Accounts from system_settings
  const loadAccess = async () => {
    setLoadingAccess(true);
    try {
      const { data, error } = await supabase
        .from('system_settings')
        .select('value')
        .eq('key', 'vip_access_accounts')
        .maybeSingle();
      if (error) throw error;
      if (data?.value && Array.isArray((data.value as any)?.accounts)) {
        setAccessAccounts((data.value as any).accounts);
      } else if (Array.isArray(data?.value)) {
        setAccessAccounts(data.value as unknown as VipAccessAccount[]);
      } else {
        setAccessAccounts([]);
      }
    } catch (e: any) {
      toast({ title: 'فشل تحميل حسابات الوصول', description: e?.message || '', variant: 'destructive' });
      setAccessAccounts([]);
    } finally {
      setLoadingAccess(false);
    }
  };

  useEffect(() => {
    loadAds();
    loadAccess();
  }, []);

  // Realtime for Ads
  useEffect(() => {
    const ch = supabase.channel('vip_subs').on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'vip_subscriptions' },
      () => loadAds(),
    ).subscribe();
    return () => { supabase.removeChannel(ch); };
  }, []);

  // Save Ads Subscription
  const saveAds = async () => {
    const devices = draftAds.device_ids.map((d) => d.trim()).filter(Boolean);
    if (devices.length > 5) { toast({ title: 'الحد الأقصى 5 أجهزة', variant: 'destructive' }); return; }
    if (!draftAds.username.trim() || !draftAds.expires_at) {
      toast({ title: 'الاسم وتاريخ الانتهاء مطلوبان', variant: 'destructive' });
      return;
    }
    const payload = {
      username: draftAds.username.trim(),
      notes: draftAds.notes.trim() || null,
      expires_at: new Date(draftAds.expires_at).toISOString(),
      device_ids: devices,
      active: draftAds.active,
    };
    try {
      if (editingAdsId) {
        await adminDb.update('vip_subscriptions', { id: editingAdsId }, payload, true);
        toast({ title: 'تم تحديث اشتراك الإعلانات' });
      } else {
        await adminDb.insert('vip_subscriptions', payload, false, true);
        toast({ title: 'تمت إضافة اشتراك الإعلانات' });
      }
      setDraftAds(emptyAds);
      setEditingAdsId(null);
      loadAds();
    } catch (e: any) {
      toast({ title: 'فشل الحفظ', description: e?.message || '', variant: 'destructive' });
    }
  };

  const editAds = (r: VipAdsRow) => {
    setEditingAdsId(r.id);
    const devs = [...r.device_ids];
    while (devs.length < 5) devs.push('');
    setDraftAds({
      username: r.username,
      notes: r.notes || '',
      expires_at: r.expires_at.slice(0, 16),
      device_ids: devs.slice(0, 5),
      active: r.active,
    });
  };

  const deleteAds = async (id: string) => {
    if (!confirm('حذف اشتراك تخطي الإعلانات؟')) return;
    try {
      await adminDb.delete('vip_subscriptions', { id }, true);
      toast({ title: 'تم الحذف' });
      loadAds();
    } catch (e: any) {
      toast({ title: 'فشل الحذف', description: e?.message || '', variant: 'destructive' });
    }
  };

  // --- Helpers for Server Access Accounts ---
  const generateRandomCode = () => {
    const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    let code = 'APX-';
    for (let i = 0; i < 6; i++) {
      code += chars.charAt(Math.floor(Math.random() * chars.length));
    }
    setDraftAccess((prev) => ({ ...prev, code }));
  };

  const setQuickExpiry = (days: number) => {
    const d = new Date();
    d.setDate(d.getDate() + days);
    const iso = d.toISOString().slice(0, 16);
    setDraftAccess((prev) => ({ ...prev, expires_at: iso }));
  };

  const saveAccessAccount = async () => {
    if (!draftAccess.username.trim() || !draftAccess.code.trim() || !draftAccess.expires_at) {
      toast({ title: 'اسم المستخدم، كود الدخول، وتاريخ الانتهاء مطلوبة', variant: 'destructive' });
      return;
    }

    let updated: VipAccessAccount[];
    if (editingAccessId) {
      updated = accessAccounts.map((acc) => {
        if (acc.id === editingAccessId) {
          return {
            ...acc,
            username: draftAccess.username.trim(),
            code: draftAccess.code.trim(),
            max_devices: Math.max(1, Number(draftAccess.max_devices) || 1),
            expires_at: new Date(draftAccess.expires_at).toISOString(),
            active: draftAccess.active,
            notes: draftAccess.notes.trim() || undefined,
          };
        }
        return acc;
      });
    } else {
      const newAcc: VipAccessAccount = {
        id: 'acc_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 6),
        username: draftAccess.username.trim(),
        code: draftAccess.code.trim(),
        max_devices: Math.max(1, Number(draftAccess.max_devices) || 1),
        starts_at: new Date().toISOString(),
        expires_at: new Date(draftAccess.expires_at).toISOString(),
        active: draftAccess.active,
        notes: draftAccess.notes.trim() || undefined,
        linked_devices: [],
      };
      updated = [newAcc, ...accessAccounts];
    }

    try {
      await adminDb.upsert(
        'system_settings',
        {
          key: 'vip_access_accounts',
          value: { accounts: updated },
          description: 'IPTV / App Server VIP Access Subscriptions',
        },
        true,
      );
      toast({ title: editingAccessId ? 'تم تحديث حساب المشترك' : 'تم إنشاء حساب المشترك بنجاح' });
      setAccessAccounts(updated);
      setDraftAccess(emptyAccess);
      setEditingAccessId(null);
    } catch (e: any) {
      toast({ title: 'فشل الحفظ', description: e?.message || '', variant: 'destructive' });
    }
  };

  const editAccessAccount = (acc: VipAccessAccount) => {
    setEditingAccessId(acc.id);
    setDraftAccess({
      username: acc.username,
      code: acc.code,
      max_devices: acc.max_devices || 1,
      expires_at: acc.expires_at.slice(0, 16),
      active: acc.active,
      notes: acc.notes || '',
    });
  };

  const deleteAccessAccount = async (id: string) => {
    if (!confirm('حذف هذا الاشتراك بشكل نهائي؟')) return;
    const updated = accessAccounts.filter((a) => a.id !== id);
    try {
      await adminDb.upsert(
        'system_settings',
        {
          key: 'vip_access_accounts',
          value: { accounts: updated },
          description: 'IPTV / App Server VIP Access Subscriptions',
        },
        true,
      );
      setAccessAccounts(updated);
      toast({ title: 'تم حذف الاشتراك' });
    } catch (e: any) {
      toast({ title: 'فشل الحذف', description: e?.message || '', variant: 'destructive' });
    }
  };

  const toggleDeviceBan = async (accountId: string, deviceId: string) => {
    const updated = accessAccounts.map((acc) => {
      if (acc.id === accountId) {
        return {
          ...acc,
          linked_devices: acc.linked_devices.map((d) => {
            if (d.device_id === deviceId) {
              return { ...d, banned: !d.banned, ban_reason: !d.banned ? 'محظور من لوحة المشرف' : undefined };
            }
            return d;
          }),
        };
      }
      return acc;
    });

    try {
      await adminDb.upsert(
        'system_settings',
        {
          key: 'vip_access_accounts',
          value: { accounts: updated },
          description: 'IPTV / App Server VIP Access Subscriptions',
        },
        true,
      );
      setAccessAccounts(updated);
      toast({ title: 'تم تعديل حالة حظر الجهاز بنجاح' });
    } catch (e: any) {
      toast({ title: 'فشل التعديل', description: e?.message || '', variant: 'destructive' });
    }
  };

  const removeDevice = async (accountId: string, deviceId: string) => {
    if (!confirm('فصل هذا الجهاز عن الاشتراك لإتاحة مقعد لجهاز آخر؟')) return;
    const updated = accessAccounts.map((acc) => {
      if (acc.id === accountId) {
        return {
          ...acc,
          linked_devices: acc.linked_devices.filter((d) => d.device_id !== deviceId),
        };
      }
      return acc;
    });

    try {
      await adminDb.upsert(
        'system_settings',
        {
          key: 'vip_access_accounts',
          value: { accounts: updated },
          description: 'IPTV / App Server VIP Access Subscriptions',
        },
        true,
      );
      setAccessAccounts(updated);
      toast({ title: 'تم فصل الجهاز من الاشتراك' });
    } catch (e: any) {
      toast({ title: 'فشل فصل الجهاز', description: e?.message || '', variant: 'destructive' });
    }
  };

  const copyCodeOnly = (acc: VipAccessAccount) => {
    navigator.clipboard.writeText(acc.code);
    setCopiedId(acc.id);
    toast({ title: 'تم نسخ كود الدخول فقط' });
    setTimeout(() => setCopiedId(null), 2500);
  };

  const copyWithDetails = (acc: VipAccessAccount) => {
    const text = `بيانات اشتراك APiX TV PLUS:\nاسم المستخدم: ${acc.username}\nكود الدخول: ${acc.code}\nالأجهزة المسموحة: ${acc.max_devices}\nينتهي في: ${new Date(acc.expires_at).toLocaleDateString('ar')}`;
    navigator.clipboard.writeText(text);
    setCopiedId(acc.id);
    toast({ title: 'تم نسخ بيانات الاشتراك كاملة مع الرسالة' });
    setTimeout(() => setCopiedId(null), 2500);
  };

  return (
    <div className="bg-card rounded-2xl p-6 border border-border space-y-6">
      <div className="flex items-center justify-between border-b border-border pb-4 flex-wrap gap-4">
        <div className="flex items-center gap-2">
          <Crown className="w-6 h-6 text-primary" />
          <div>
            <h3 className="text-xl font-bold text-foreground">نظام اشتراكات VIP</h3>
            <p className="text-xs text-muted-foreground">إدارة اشتراكات تخطي الإعلانات واشتراكات الدخول الكامل للتطبيق كـ سيرفر</p>
          </div>
        </div>

        {/* Sub-tabs selector */}
        <div className="flex items-center gap-2 bg-secondary/80 p-1.5 rounded-xl border border-border">
          <button
            type="button"
            onClick={() => setActiveTab('access')}
            className={`flex items-center gap-2 px-4 py-2 rounded-lg text-sm font-bold transition-all ${
              activeTab === 'access'
                ? 'bg-primary text-primary-foreground shadow-md'
                : 'text-muted-foreground hover:text-foreground hover:bg-background/50'
            }`}
          >
            <Tv className="w-4 h-4" />
            <span>VIP الوصول للتطبيق (سيرفر)</span>
            <span className="text-xs bg-background/20 px-1.5 py-0.5 rounded-full">{accessAccounts.length}</span>
          </button>

          <button
            type="button"
            onClick={() => setActiveTab('ads')}
            className={`flex items-center gap-2 px-4 py-2 rounded-lg text-sm font-bold transition-all ${
              activeTab === 'ads'
                ? 'bg-primary text-primary-foreground shadow-md'
                : 'text-muted-foreground hover:text-foreground hover:bg-background/50'
            }`}
          >
            <Shield className="w-4 h-4" />
            <span>VIP تخطي الإعلانات</span>
            <span className="text-xs bg-background/20 px-1.5 py-0.5 rounded-full">{adsRows.length}</span>
          </button>
        </div>
      </div>

      {/* ======================================================== */}
      {/* TAB 1: VIP APP / SERVER ACCESS (IPTV / DATA ACCESS) */}
      {/* ======================================================== */}
      {activeTab === 'access' && (
        <div className="space-y-6">
          <div className="bg-primary/5 border border-primary/20 rounded-xl p-4 flex items-center justify-between gap-4 flex-wrap">
            <div>
              <h4 className="font-bold text-foreground flex items-center gap-2">
                <Tv className="w-4 h-4 text-primary" />
                اشتراكات الوصول المباشر للتطبيق
              </h4>
              <p className="text-xs text-muted-foreground mt-1">
                ينشئ كود دخول واسم مستخدم للعميل مع تحديد عدد الأجهزة المسموحة. يرتبط كل جهاز ببصمته تلقائياً، مع إمكانية حظر أو فصل أي جهاز مخالف بشكل منفرد.
              </p>
            </div>
            <Button size="sm" variant="outline" onClick={loadAccess}>
              <RefreshCw className="w-3.5 h-3.5 ml-1" />
              تحديث
            </Button>
          </div>

          {/* Form Create/Edit Server Account */}
          <div className="space-y-4 p-5 border border-border rounded-xl bg-secondary/20">
            <h4 className="font-bold text-sm text-foreground flex items-center gap-2">
              <Key className="w-4 h-4 text-primary" />
              {editingAccessId ? 'تعديل اشتراك وصول' : 'إضافة اشتراك وصول جديد (سيرفر)'}
            </h4>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
              <div>
                <Label>اسم المشترك / العميل</Label>
                <Input
                  placeholder="مثال: أحمد محمد"
                  value={draftAccess.username}
                  onChange={(e) => setDraftAccess({ ...draftAccess, username: e.target.value })}
                />
              </div>

              <div>
                <div className="flex items-center justify-between mb-1">
                  <Label>كود الدخول / كلمة المرور</Label>
                  <button
                    type="button"
                    onClick={generateRandomCode}
                    className="text-xs text-primary hover:underline font-bold"
                  >
                    توليد كود تلقائي
                  </button>
                </div>
                <Input
                  placeholder="مثال: APX-98214"
                  value={draftAccess.code}
                  onChange={(e) => setDraftAccess({ ...draftAccess, code: e.target.value })}
                  className="font-mono"
                  dir="ltr"
                />
              </div>

              <div>
                <Label>عدد الأجهزة المسموحة (Max Devices)</Label>
                <Input
                  type="number"
                  min={1}
                  max={20}
                  value={draftAccess.max_devices}
                  onChange={(e) => setDraftAccess({ ...draftAccess, max_devices: Number(e.target.value) })}
                />
              </div>
            </div>

            <div>
              <div className="flex items-center justify-between mb-1">
                <Label>تاريخ ووقت انتهاء الصلاحية</Label>
                <div className="flex items-center gap-1.5 text-xs">
                  <span className="text-muted-foreground">خيارات سريعة:</span>
                  <button type="button" onClick={() => setQuickExpiry(30)} className="text-primary hover:underline">+ شهر</button>
                  <span>•</span>
                  <button type="button" onClick={() => setQuickExpiry(90)} className="text-primary hover:underline">+ 3 أشهر</button>
                  <span>•</span>
                  <button type="button" onClick={() => setQuickExpiry(180)} className="text-primary hover:underline">+ 6 أشهر</button>
                  <span>•</span>
                  <button type="button" onClick={() => setQuickExpiry(365)} className="text-primary hover:underline">+ سنة</button>
                </div>
              </div>
              <Input
                type="datetime-local"
                value={draftAccess.expires_at}
                onChange={(e) => setDraftAccess({ ...draftAccess, expires_at: e.target.value })}
              />
            </div>

            <div>
              <Label>ملاحظات المشرف (اختياري)</Label>
              <Textarea
                placeholder="رقم هاتف المشترك، مدة الباقة، طريقة الدفع..."
                value={draftAccess.notes}
                onChange={(e) => setDraftAccess({ ...draftAccess, notes: e.target.value })}
                rows={2}
              />
            </div>

            <div className="flex items-center justify-between pt-2">
              <div className="flex items-center gap-3">
                <Switch checked={draftAccess.active} onCheckedChange={(v) => setDraftAccess({ ...draftAccess, active: v })} />
                <span className="text-sm font-medium">الاشتراك مفعّل</span>
              </div>

              <div className="flex gap-2">
                {editingAccessId && (
                  <Button
                    variant="ghost"
                    onClick={() => {
                      setDraftAccess(emptyAccess);
                      setEditingAccessId(null);
                    }}
                  >
                    <X className="w-4 h-4 ml-1" />
                    إلغاء التعديل
                  </Button>
                )}
                <Button onClick={saveAccessAccount} className="bg-primary text-primary-foreground hover:bg-primary/90">
                  <Plus className="w-4 h-4 ml-1" />
                  {editingAccessId ? 'تحديث الاشتراك' : 'حفظ الاشتراك'}
                </Button>
              </div>
            </div>
          </div>

          {/* Accounts List */}
          <div className="space-y-3">
            <h4 className="font-bold text-sm text-foreground">قائمة الاشتراكات الحالية ({accessAccounts.length})</h4>

            {loadingAccess ? (
              <p className="text-muted-foreground text-sm p-4 text-center">جارٍ تحميل الاشتراكات…</p>
            ) : accessAccounts.length === 0 ? (
              <div className="text-center p-8 border border-dashed border-border rounded-xl">
                <Tv className="w-8 h-8 text-muted-foreground mx-auto mb-2 opacity-50" />
                <p className="text-sm text-muted-foreground">لا توجد اشتراكات وصول حتى الآن. أضف اشتراكك الأول من النموذج أعلاه.</p>
              </div>
            ) : (
              accessAccounts.map((acc) => {
                const exp = new Date(acc.expires_at).getTime();
                const expired = exp < Date.now();
                const linkedCount = acc.linked_devices?.length || 0;
                const isFull = linkedCount >= acc.max_devices;

                return (
                  <div key={acc.id} className="p-4 border border-border rounded-xl bg-card space-y-3 shadow-sm">
                    <div className="flex items-start justify-between gap-3 flex-wrap">
                      <div>
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="font-bold text-base text-foreground">{acc.username}</span>
                          <span className="font-mono text-xs bg-primary/10 text-primary border border-primary/20 px-2 py-0.5 rounded font-bold">
                            {acc.code}
                          </span>
                          {!acc.active && <span className="text-xs bg-muted text-muted-foreground px-2 py-0.5 rounded font-bold">معطّل</span>}
                          {expired && <span className="text-xs bg-destructive/20 text-destructive px-2 py-0.5 rounded font-bold">منتهي الصلاحية</span>}
                          {isFull && !expired && acc.active && (
                            <span className="text-xs bg-amber-500/20 text-amber-500 px-2 py-0.5 rounded font-bold">مكتمل الأجهزة</span>
                          )}
                        </div>

                        <div className="flex items-center gap-4 text-xs text-muted-foreground mt-1.5 flex-wrap">
                          <span>ينتهي: <strong>{new Date(acc.expires_at).toLocaleString('ar')}</strong></span>
                          <span>الأجهزة المرتبطة: <strong className={isFull ? 'text-amber-500' : 'text-foreground'}>{linkedCount} / {acc.max_devices}</strong></span>
                          {acc.notes && <span className="text-muted-foreground/80">({acc.notes})</span>}
                        </div>
                      </div>

                      <div className="flex items-center gap-1.5">
                        <DropdownMenu>
                          <DropdownMenuTrigger asChild>
                            <Button
                              size="sm"
                              variant="outline"
                              className="h-8 text-xs gap-1"
                              title="خيارات نسخ الكود"
                            >
                              {copiedId === acc.id ? <Check className="w-3.5 h-3.5 text-green-500 ml-1" /> : <Copy className="w-3.5 h-3.5 ml-1" />}
                              <span>{copiedId === acc.id ? 'تم النسخ' : 'نسخ الكود'}</span>
                              <ChevronDown className="w-3 h-3 opacity-60" />
                            </Button>
                          </DropdownMenuTrigger>
                          <DropdownMenuContent align="end" className="bg-popover border-border z-50">
                            <DropdownMenuItem onClick={() => copyCodeOnly(acc)} className="cursor-pointer">
                              <Key className="w-4 h-4 ml-2 text-primary" />
                              نسخ الكود فقط ({acc.code})
                            </DropdownMenuItem>
                            <DropdownMenuItem onClick={() => copyWithDetails(acc)} className="cursor-pointer">
                              <Copy className="w-4 h-4 ml-2 text-muted-foreground" />
                              نسخ الكود مع رسالة التفاصيل
                            </DropdownMenuItem>
                          </DropdownMenuContent>
                        </DropdownMenu>
                        <Button size="sm" variant="ghost" onClick={() => editAccessAccount(acc)} className="h-8 text-xs">
                          تعديل
                        </Button>
                        <Button size="sm" variant="ghost" onClick={() => deleteAccessAccount(acc.id)} className="h-8 text-xs text-destructive">
                          <Trash2 className="w-3.5 h-3.5" />
                        </Button>
                      </div>
                    </div>

                    {/* Linked Devices Section */}
                    {linkedCount > 0 ? (
                      <div className="pt-2 border-t border-border/60">
                        <div className="flex items-center justify-between mb-1.5 flex-wrap gap-2">
                          <p className="text-xs font-bold text-muted-foreground flex items-center gap-1">
                            <Smartphone className="w-3.5 h-3.5" />
                            الأجهزة المسجلة على هذا الاشتراك ({linkedCount}):
                          </p>
                          {linkedCount > 3 && (
                            <button
                              type="button"
                              onClick={() => toggleAccountExpansion(acc.id)}
                              className="text-xs text-primary hover:underline font-bold flex items-center gap-1"
                            >
                              {expandedAccounts.has(acc.id) ? (
                                <>
                                  <ChevronUp className="w-3 h-3" />
                                  إخفاء بقية الأجهزة
                                </>
                              ) : (
                                <>
                                  <ChevronDown className="w-3 h-3" />
                                  عرض بقية المستخدمين ({linkedCount - 3})
                                </>
                              )}
                            </button>
                          )}
                        </div>
                        <div className="space-y-1.5">
                          {(expandedAccounts.has(acc.id)
                            ? acc.linked_devices
                            : acc.linked_devices.slice(0, 3)
                          ).map((dev, idx) => (
                            <div
                              key={dev.device_id || idx}
                              className={`flex items-center justify-between p-2 rounded-lg text-xs border ${
                                dev.banned
                                  ? 'bg-destructive/10 border-destructive/30 text-destructive'
                                  : 'bg-secondary/40 border-border text-foreground'
                              }`}
                            >
                              <div className="flex items-center gap-2 min-w-0">
                                <span className="font-mono text-[11px] truncate max-w-[200px] md:max-w-xs" title={dev.device_id}>
                                  {dev.device_id.slice(0, 16)}...{dev.device_id.slice(-8)}
                                </span>
                                {dev.banned && <span className="bg-destructive text-destructive-foreground px-1.5 py-0.2 rounded text-[10px]">محظور</span>}
                                <span className="text-[10px] text-muted-foreground hidden md:inline">
                                  آخر ظهور: {new Date(dev.last_seen_at || Date.now()).toLocaleDateString('ar')}
                                </span>
                              </div>

                              <div className="flex items-center gap-2">
                                <button
                                  type="button"
                                  onClick={() => toggleDeviceBan(acc.id, dev.device_id)}
                                  className={`px-2 py-0.5 rounded text-[11px] font-bold transition-all ${
                                    dev.banned
                                      ? 'bg-green-600/20 text-green-500 hover:bg-green-600/30'
                                      : 'bg-destructive/20 text-destructive hover:bg-destructive/30'
                                  }`}
                                >
                                  {dev.banned ? 'إلغاء حظر الجهاز' : 'حظر هذا الجهاز فقط'}
                                </button>

                                <button
                                  type="button"
                                  onClick={() => removeDevice(acc.id, dev.device_id)}
                                  className="text-muted-foreground hover:text-foreground p-1"
                                  title="فصل الجهاز عن الحساب"
                                >
                                  <X className="w-3.5 h-3.5" />
                                </button>
                              </div>
                            </div>
                          ))}
                        </div>
                      </div>
                    ) : (
                      <p className="text-[11px] text-muted-foreground/70 italic pt-1 border-t border-border/40">
                        لم يقم أي جهاز بتسجيل الدخول بهذا الكود حتى الآن.
                      </p>
                    )}
                  </div>
                );
              })
            )}
          </div>
        </div>
      )}

      {/* ======================================================== */}
      {/* TAB 2: VIP ADS BYPASS (EXISTING SYSTEM) */}
      {/* ======================================================== */}
      {activeTab === 'ads' && (
        <div className="space-y-6">
          <div className="bg-secondary/40 border border-border rounded-xl p-4 flex items-center justify-between gap-4 flex-wrap">
            <div>
              <h4 className="font-bold text-foreground flex items-center gap-2">
                <Shield className="w-4 h-4 text-primary" />
                اشتراكات إعفاء الأجهزة من الإعلانات
              </h4>
              <p className="text-xs text-muted-foreground mt-1">
                تخطي إعلانات التطبيق المدمجة ومصادر المشغل للأجهزة المحددة عبر بصمة الـ Device ID.
              </p>
            </div>
            <Button size="sm" variant="outline" onClick={loadAds}>
              <RefreshCw className="w-3.5 h-3.5 ml-1" />
              تحديث
            </Button>
          </div>

          {/* Form */}
          <div className="space-y-3 p-4 border border-border rounded-xl bg-secondary/20">
            <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
              <div>
                <Label>اسم المستخدم</Label>
                <Input value={draftAds.username} onChange={(e) => setDraftAds({ ...draftAds, username: e.target.value })} />
              </div>
              <div>
                <Label>تاريخ الانتهاء</Label>
                <Input type="datetime-local" value={draftAds.expires_at} onChange={(e) => setDraftAds({ ...draftAds, expires_at: e.target.value })} />
              </div>
            </div>
            <div>
              <Label>ملاحظات</Label>
              <Textarea value={draftAds.notes} onChange={(e) => setDraftAds({ ...draftAds, notes: e.target.value })} rows={2} />
            </div>
            <div>
              <Label>الأجهزة المرتبطة (حتى 5)</Label>
              <div className="space-y-2 mt-2">
                {draftAds.device_ids.map((d, i) => (
                  <Input
                    key={i}
                    placeholder={`Device ID ${i + 1}`}
                    value={d}
                    onChange={(e) => {
                      const next = [...draftAds.device_ids];
                      next[i] = e.target.value;
                      setDraftAds({ ...draftAds, device_ids: next });
                    }}
                  />
                ))}
              </div>
            </div>
            <div className="flex items-center gap-3">
              <Switch checked={draftAds.active} onCheckedChange={(v) => setDraftAds({ ...draftAds, active: v })} />
              <span className="text-sm">مفعّل</span>
            </div>
            <div className="flex gap-2">
              <Button onClick={saveAds}><Plus className="w-4 h-4 mr-1" />{editingAdsId ? 'تحديث' : 'إضافة'}</Button>
              {editingAdsId && (
                <Button variant="ghost" onClick={() => { setDraftAds(emptyAds); setEditingAdsId(null); }}>
                  <X className="w-4 h-4 mr-1" />إلغاء
                </Button>
              )}
            </div>
          </div>

          {/* List */}
          <div className="space-y-2">
            {loadingAds ? <p className="text-muted-foreground text-sm">جارٍ التحميل…</p>
              : adsRows.length === 0 ? <p className="text-muted-foreground text-sm">لا توجد اشتراكات إعلانات.</p>
              : adsRows.map((r) => {
                const exp = new Date(r.expires_at).getTime();
                const expired = exp < Date.now();
                return (
                  <div key={r.id} className="flex items-start justify-between gap-3 p-3 border border-border rounded-xl">
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-medium">{r.username}</span>
                        {!r.active && <span className="text-xs bg-muted px-2 py-0.5 rounded">معطّل</span>}
                        {expired && <span className="text-xs bg-destructive/20 text-destructive px-2 py-0.5 rounded">منتهٍ</span>}
                      </div>
                      <p className="text-xs text-muted-foreground mt-1">ينتهي: {new Date(r.expires_at).toLocaleString('ar')}</p>
                      <p className="text-xs text-muted-foreground">أجهزة: {r.device_ids.length}/5</p>
                      {r.device_ids.length > 0 && (
                        <p className="text-[10px] font-mono text-muted-foreground/70 break-all mt-1">{r.device_ids.join(' • ')}</p>
                      )}
                    </div>
                    <div className="flex flex-col gap-1">
                      <Button size="sm" variant="ghost" onClick={() => editAds(r)}>تعديل</Button>
                      <Button size="sm" variant="ghost" onClick={() => deleteAds(r.id)}>
                        <Trash2 className="w-4 h-4 text-destructive" />
                      </Button>
                    </div>
                  </div>
                );
              })}
          </div>
        </div>
      )}
    </div>
  );
}
