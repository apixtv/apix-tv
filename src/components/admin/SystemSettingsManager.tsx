import React, { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Loader2, Cloud, Upload, Download, HardDrive, Volume2, Plus, Trash2, RefreshCw, Rocket, Image as ImageIcon, ShieldCheck, CheckCircle2, AlertTriangle, Play } from 'lucide-react';
import { adminDb } from '@/lib/adminDb';
import { toast } from 'sonner';
import { supabase } from '@/integrations/supabase/client';

type Settings = {
  github_repo?: string;
  github_branch?: string;
  encrypted_file_url?: string;
  fetch_strategy?: 'local_first' | 'remote_first';
  rotation_days?: number;
};

type AudioSource = { name: string; url: string };
type SubChannelOption = { id: string; name: string; side_menu_id: string; android_stream?: any; menuName?: string };

const SETTINGS_KEY = 'hybrid_cloud_config';

const SystemSettingsManager: React.FC = () => {
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [appDisplayMode, setAppDisplayMode] = useState<'hybrid' | 'live' | 'movies'>('hybrid');
  const [bulkCaching, setBulkCaching] = useState<null | 'on' | 'off'>(null);
  const [importing, setImporting] = useState(false);
  const [exportingJson, setExportingJson] = useState(false);
  const [uploadingAudio, setUploadingAudio] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);
  const [audioSources, setAudioSources] = useState<AudioSource[]>([{ name: '', url: '' }]);
  const [subChannelOptions, setSubChannelOptions] = useState<SubChannelOption[]>([]);
  const [selectedSubChannels, setSelectedSubChannels] = useState<string[]>([]);

  // Auto-Migrate Channel Images state
  const [migratingImages, setMigratingImages] = useState(false);
  const [scanningImages, setScanningImages] = useState(false);
  const [scanStats, setScanStats] = useState<{
    totalChannels: number;
    extChannels: number;
    totalSubs: number;
    extSubs: number;
    uniqueUrls: number;
    workerUrl: string;
  } | null>(null);
  const [migrateProgress, setMigrateProgress] = useState<{ current: number; total: number; stage: string } | null>(null);
  const [migrateLogs, setMigrateLogs] = useState<string[]>([]);
  const [useWorkerProxy, setUseWorkerProxy] = useState(true);
  const [settings, setSettings] = useState<Settings>({
    fetch_strategy: 'local_first',
    rotation_days: 7,
    github_branch: 'main',
  });

  useEffect(() => {
    (async () => {
      const { data: modeRes } = await supabase
        .from('system_settings')
        .select('value')
        .eq('key', 'app_display_mode')
        .maybeSingle();
      if (modeRes?.value) {
        const m = typeof modeRes.value === 'string' ? modeRes.value : (modeRes.value as any)?.mode || (modeRes.value as any)?.app_display_mode;
        if (m === 'live' || m === 'movies' || m === 'hybrid') setAppDisplayMode(m);
      }
    })();
  }, []);

  useEffect(() => {
    (async () => {
      const { data } = await supabase
        .from('system_settings')
        .select('value')
        .eq('key', SETTINGS_KEY)
        .maybeSingle();
      if (data?.value) setSettings((s) => ({ ...s, ...(data.value as Settings) }));
      setLoading(false);
    })();
  }, []);

  useEffect(() => {
    (async () => {
      const [{ data: subs }, { data: menus }] = await Promise.all([
        supabase.from('sub_channels').select('id,name,side_menu_id,android_stream').order('sort_order'),
        supabase.from('side_menus').select('id,name'),
      ]);
      const menuMap = new Map((menus ?? []).map((m: any) => [m.id, m.name]));
      setSubChannelOptions((subs ?? []).map((s: any) => ({ ...s, menuName: menuMap.get(s.side_menu_id) || '' })));
    })();
  }, []);

  const handleSave = async () => {
    setSaving(true);
    try {
      const { data, error } = await supabase.functions.invoke('save-system-settings', {
        body: { key: SETTINGS_KEY, value: settings, description: 'Hybrid Cloud Config' },
      });
      if (error) throw error;
      if (!data?.success) throw new Error(data?.error ?? 'فشل الحفظ');
      await adminDb.upsert(
        'system_settings',
        { key: 'app_display_mode', value: { mode: appDisplayMode }, description: 'App Display Mode: hybrid, live, or movies' },
        true,
      );
      toast.success('تم حفظ الإعدادات');
    } catch (e: any) {
      toast.error(`فشل الحفظ: ${e?.message ?? 'خطأ غير معروف'}`);
    } finally {
      setSaving(false);
    }
  };


  const handleScanChannelImages = async () => {
    setScanningImages(true);
    try {
      const [{ data: chList }, { data: subList }, { data: cfConfig }] = await Promise.all([
        supabase.from('channels').select('id, name, image_url'),
        supabase.from('sub_channels').select('id, name, image_url'),
        supabase.from('system_settings').select('value').eq('key', 'cloudflare_config').maybeSingle(),
      ]);

      const wUrl = ((cfConfig?.value as any)?.workerUrl || '').trim().replace(/\/+$/, '');
      const isInternal = (url: string | null) => {
        if (!url) return true;
        const u = url.trim().toLowerCase();
        if (wUrl && u.startsWith(wUrl.toLowerCase())) return true;
        if (u.includes('/storage/v1/object/public/app-builds')) return true;
        return false;
      };

      const channels = chList ?? [];
      const subs = subList ?? [];

      const extCh = channels.filter((c: any) => c.image_url && !isInternal(c.image_url));
      const extSubs = subs.filter((s: any) => s.image_url && !isInternal(s.image_url));

      const uniqueSet = new Set<string>();
      extCh.forEach((c: any) => uniqueSet.add(c.image_url!.trim()));
      extSubs.forEach((s: any) => uniqueSet.add(s.image_url!.trim()));

      setScanStats({
        totalChannels: channels.length,
        extChannels: extCh.length,
        totalSubs: subs.length,
        extSubs: extSubs.length,
        uniqueUrls: uniqueSet.size,
        workerUrl: wUrl,
      });

      toast.success(`اكتمل الفحص: تم العثور على ${uniqueSet.size} صورة فريدة بحاجة للترحيل`);
    } catch (e: any) {
      toast.error(`فشل فحص الصور: ${e?.message || 'خطأ غير معروف'}`);
    } finally {
      setScanningImages(false);
    }
  };

  const handleStartImageMigration = async () => {
    if (migratingImages) return;
    setMigratingImages(true);
    setMigrateLogs(['بدء عملية سحب وترحيل صور القنوات...']);

    try {
      const [{ data: chList }, { data: subList }, { data: cfConfig }] = await Promise.all([
        supabase.from('channels').select('id, name, image_url'),
        supabase.from('sub_channels').select('id, name, image_url'),
        supabase.from('system_settings').select('value').eq('key', 'cloudflare_config').maybeSingle(),
      ]);

      const wUrl = ((cfConfig?.value as any)?.workerUrl || '').trim().replace(/\/+$/, '');
      const SUPA_URL = import.meta.env.VITE_SUPABASE_URL as string;

      const isInternal = (url: string | null) => {
        if (!url) return true;
        const u = url.trim().toLowerCase();
        if (wUrl && u.startsWith(wUrl.toLowerCase())) return true;
        if (u.includes('/storage/v1/object/public/app-builds')) return true;
        return false;
      };

      const channels = chList ?? [];
      const subs = subList ?? [];

      const extCh = channels.filter((c: any) => c.image_url && !isInternal(c.image_url));
      const extSubs = subs.filter((s: any) => s.image_url && !isInternal(s.image_url));

      const uniqueUrls = Array.from(new Set([
        ...extCh.map((c: any) => c.image_url!.trim()),
        ...extSubs.map((s: any) => s.image_url!.trim()),
      ]));

      if (uniqueUrls.length === 0) {
        setMigrateLogs((prev) => [...prev, '✓ جميع صور القنوات مرفوعة ومخزنة بالسحابة بالفعل. لا يوجد صور للترحيل.']);
        toast.info('جميع الصور مرحلة مسبقاً');
        setMigratingImages(false);
        return;
      }

      setMigrateLogs((prev) => [
        ...prev,
        `تم تحديد ${uniqueUrls.length} صورة فريدة للتحميل والرفع...`,
      ]);

      // Rows grouped by image URL, so each uploaded image is saved to the database
      // immediately (one bulk update per table). Progress survives if the page is
      // closed or the phone puts the browser in the background mid-run.
      const chIdsByUrl = new Map<string, string[]>();
      const subIdsByUrl = new Map<string, string[]>();
      for (const c of extCh as any[]) {
        const k = c.image_url!.trim();
        chIdsByUrl.set(k, [...(chIdsByUrl.get(k) ?? []), c.id]);
      }
      for (const sRow of extSubs as any[]) {
        const k = sRow.image_url!.trim();
        subIdsByUrl.set(k, [...(subIdsByUrl.get(k) ?? []), sRow.id]);
      }

      // Keep the screen awake while migrating (ignored where unsupported).
      let wakeLock: any = null;
      try { wakeLock = await (navigator as any).wakeLock?.request('screen'); } catch { /* ignore */ }

      let uploadedCount = 0;
      let updatedCh = 0;
      let updatedSub = 0;
      let done = 0;

      const migrateOne = async (rawUrl: string) => {
        try {
          const resp = await fetch(rawUrl);
          if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
          const blob = await resp.blob();

          let ext = 'png';
          if (blob.type.includes('jpeg') || blob.type.includes('jpg')) ext = 'jpg';
          else if (blob.type.includes('webp')) ext = 'webp';
          else if (blob.type.includes('svg')) ext = 'svg';
          else {
            const urlExt = rawUrl.split('?')[0].split('.').pop()?.toLowerCase();
            if (urlExt && ['png', 'jpg', 'jpeg', 'webp', 'svg'].includes(urlExt)) ext = urlExt;
          }

          const cleanPart = (rawUrl.split('?')[0].split('/').pop()?.replace(/\.[^/.]+$/, '').replace(/[^a-zA-Z0-9_-]/g, '_') || 'img').slice(0, 40) || 'img';
          const fileName = `${cleanPart}_${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}.${ext}`;
          const storagePath = `channel-icons/${fileName}`;

          const { error: upErr } = await supabase.storage
            .from('app-builds')
            .upload(storagePath, blob, {
              upsert: true,
              cacheControl: '31536000',
              contentType: blob.type || `image/${ext}`,
            });
          if (upErr) throw upErr;

          let targetUrl = '';
          if (useWorkerProxy && wUrl) {
            targetUrl = `${wUrl}/cdn/channel-icons/${fileName}`;
          } else {
            const { data: pub } = supabase.storage.from('app-builds').getPublicUrl(storagePath);
            targetUrl = pub.publicUrl;
          }
          uploadedCount++;

          const chIds = chIdsByUrl.get(rawUrl) ?? [];
          const subIds = subIdsByUrl.get(rawUrl) ?? [];
          if (chIds.length) {
            await adminDb.update('channels', { id: { in: chIds } }, { image_url: targetUrl }, true);
            updatedCh += chIds.length;
          }
          if (subIds.length) {
            await adminDb.update('sub_channels', { id: { in: subIds } }, { image_url: targetUrl }, true);
            updatedSub += subIds.length;
          }

          setMigrateLogs((prev) => [
            ...prev.slice(-40),
            `✓ ${fileName} (${chIds.length} رئيسية، ${subIds.length} فرعية)`,
          ]);
        } catch (err: any) {
          setMigrateLogs((prev) => [
            ...prev.slice(-40),
            `❌ فشل ترحيل الصورة (${rawUrl.substring(0, 60)}): ${err?.message || 'خطأ'}`,
          ]);
        } finally {
          done++;
          setMigrateProgress({ current: done, total: uniqueUrls.length, stage: `ترحيل صورة ${done}/${uniqueUrls.length}` });
        }
      };

      // Small worker pool: 4 images at a time.
      let cursor = 0;
      const worker = async () => {
        while (cursor < uniqueUrls.length) {
          const url = uniqueUrls[cursor++];
          await migrateOne(url);
        }
      };
      await Promise.all(Array.from({ length: Math.min(4, uniqueUrls.length) }, worker));
      try { await wakeLock?.release?.(); } catch { /* ignore */ }

      setMigrateLogs((prev) => [
        ...prev,
        `تم تحديث ${updatedCh} قناة رئيسية و ${updatedSub} قناة فرعية.`,
        'جاري إعادة التشفير التلقائي لكاش القنوات والنظام (Force Re-encrypt)...',
      ]);

      // Step 4: Force re-encrypt
      try {
        await adminDb.forceReencrypt();
        setMigrateLogs((prev) => [...prev, '✓ تم إعادة التشفير وحفظ الكاش السحابي بنجاح!']);
      } catch (encErr: any) {
        setMigrateLogs((prev) => [...prev, `تحذير أثناء إعادة التشفير: ${encErr?.message || 'خطأ'}`]);
      }

      toast.success(`اكتمل ترحيل الصور بنجاح (${uploadedCount} صورة، ${updatedCh} قناة، ${updatedSub} قناة فرعية)`);
      setMigrateLogs((prev) => [...prev, '🎉 اكتملت المهمة بالكامل!']);
      handleScanChannelImages();
    } catch (globalErr: any) {
      toast.error(`حدث خطأ أثناء الترحيل: ${globalErr?.message || 'خطأ'}`);
      setMigrateLogs((prev) => [...prev, `❌ خطأ عام: ${globalErr?.message || 'غير معروف'}`]);
    } finally {
      setMigratingImages(false);
      setMigrateProgress(null);
    }
  };

  const handleBulkCache = async (enabled: boolean) => {
    const label = enabled ? 'تفعيل' : 'تعطيل';
    if (!confirm(`سيتم ${label} التخزين المحلي المشفّر لجميع القنوات والقنوات الفرعية. هل أنت متأكد؟`)) return;
    setBulkCaching(enabled ? 'on' : 'off');
    try {
      const [chRes, subRes] = await Promise.all([
        supabase.from('channels').select('id'),
        supabase.from('sub_channels').select('id'),
      ]);
      const chIds = (chRes.data ?? []).map((r) => r.id);
      const subIds = (subRes.data ?? []).map((r) => r.id);

      // Single bulk update per table using `.in()` (handled by admin-write)
      if (chIds.length > 0) {
        await adminDb.update('channels', { id: { in: chIds } }, { offline_cache_enabled: enabled }, true);
      }
      if (subIds.length > 0) {
        await adminDb.update('sub_channels', { id: { in: subIds } }, { offline_cache_enabled: enabled }, true);
      }

      // Trigger re-encrypt + push once at the end
      await adminDb.forceReencrypt().catch(() => null);
      toast.success(`تم ${label} التخزين المحلي لـ ${chIds.length} قناة و ${subIds.length} قناة فرعية`);
    } catch (e: any) {
      toast.error(`فشل العملية: ${e?.message ?? 'خطأ غير معروف'}`);
    } finally {
      setBulkCaching(null);
    }
  };

  const handleImportFile = async (file: File) => {
    setImporting(true);
    try {
      const text = await file.text();
      const json = JSON.parse(text);
      const { data, error } = await supabase.functions.invoke('import-json', { body: json });
      if (error) throw error;
      if (!data?.success) throw new Error(data?.error ?? 'فشل الاستيراد');
      const c = data.counts;
      toast.success(
        `تم الاستيراد: ${c.categories} أقسام • ${c.sideMenus} قوائم • ${c.subChannels} أقسام فرعية • ${c.channels} قنوات`
      );
    } catch (e: any) {
      toast.error(`فشل الاستيراد: ${e?.message ?? 'خطأ غير معروف'}`);
    } finally {
      setImporting(false);
      if (fileRef.current) fileRef.current.value = '';
    }
  };

  const handleExportJson = async () => {
    setExportingJson(true);
    try {
      const [catsRes, chansRes, menusRes, subsRes] = await Promise.all([
        supabase.from('categories').select('*').order('sort_order'),
        supabase.from('channels').select('*').order('sort_order'),
        supabase.from('side_menus').select('*').order('sort_order'),
        supabase.from('sub_channels').select('*').order('sort_order'),
      ]);

      const errors: string[] = [];
      if (catsRes.error) errors.push(`categories: ${catsRes.error.message}`);
      if (chansRes.error) errors.push(`channels: ${chansRes.error.message}`);
      if (menusRes.error) errors.push(`side_menus: ${menusRes.error.message}`);
      if (subsRes.error) errors.push(`sub_channels: ${subsRes.error.message}`);
      if (errors.length) throw new Error(errors.join(' • '));

      const categories = catsRes.data ?? [];
      const channels = chansRes.data ?? [];
      const sideMenus = menusRes.data ?? [];
      const subChannels = subsRes.data ?? [];

      const categoriesWithChannels = categories.map((cat) => ({
        ...cat,
        channels: channels
          .filter((ch) => ch.category_id === cat.id)
          .map((ch) => ({
            ...ch,
            web_stream: ch.web_stream,
            android_stream: ch.android_stream,
          })),
      }));

      const sideMenusWithSubs = sideMenus.map((menu) => ({
        ...menu,
        sub_channels: subChannels
          .filter((sc) => sc.side_menu_id === menu.id)
          .map((sc) => ({
            ...sc,
            web_stream: sc.web_stream,
            android_stream: sc.android_stream,
          })),
      }));

      const orphanChannels = channels.filter(
        (ch) => !ch.category_id || !categories.some((c) => c.id === ch.category_id)
      );

      const payload = {
        meta: {
          source: 'supabase-cloud',
          exportedAt: new Date().toISOString(),
          version: 2,
          counts: {
            categories: categories.length,
            channels: channels.length,
            sideMenus: sideMenus.length,
            subChannels: subChannels.length,
          },
          warnings: errors,
        },
        data: {
          categories: categoriesWithChannels,
          sideMenus: sideMenusWithSubs,
          orphanChannels,
          raw: {
            categories,
            channels,
            side_menus: sideMenus,
            sub_channels: subChannels,
          },
        },
      };

      if (categories.length === 0 && channels.length === 0) {
        toast.warning('لا توجد بيانات لتنزيلها حالياً');
        return;
      }

      const blob = new Blob([JSON.stringify(payload, null, 2)], {
        type: 'application/json',
      });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      const stamp = new Date().toISOString().replace(/[:.]/g, '-');
      a.href = url;
      a.download = `apix-channels-backup-${stamp}.json`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);

      toast.success(
        `تم تنزيل النسخة الاحتياطية (${categories.length} أقسام • ${channels.length} قنوات • ${sideMenus.length} باقات)`
      );
    } catch (e: any) {
      toast.error(`فشل التصدير: ${e?.message ?? 'خطأ غير معروف'}`);
    } finally {
      setExportingJson(false);
    }
  };

  const handleApplyAudioSources = async () => {
    const sources = audioSources.map((a) => ({ name: a.name.trim(), url: a.url.trim() })).filter((a) => a.name && a.url);
    if (sources.length === 0 || selectedSubChannels.length === 0) {
      toast.error('أضف مصدر صوت واحد على الأقل واختر القنوات الفرعية');
      return;
    }
    setUploadingAudio(true);
    try {
      for (const id of selectedSubChannels) {
        const target = subChannelOptions.find((s) => s.id === id);
        const currentStream = target?.android_stream && typeof target.android_stream === 'object' ? target.android_stream : {};
        const existing = Array.isArray(currentStream.audioSources) ? currentStream.audioSources : [];
        const merged = [...existing.filter((a: any) => !sources.some((s) => s.url === a?.url)), ...sources];
        await adminDb.update('sub_channels', { id }, { android_stream: { ...currentStream, audioSources: merged } }, true);
      }
      await adminDb.forceReencrypt().catch(() => null);
      toast.success(`تم رفع ${sources.length} مصدر صوت إلى ${selectedSubChannels.length} قناة فرعية`);
    } catch (e: any) {
      toast.error(`فشل رفع الأصوات: ${e?.message ?? 'خطأ غير معروف'}`);
    } finally {
      setUploadingAudio(false);
    }
  };

  const handleResetCache = async () => {
    if (!confirm('سيتم مسح كاش القنوات القديم وإجبار جميع الأجهزة على إعادة الجلب من الكلاود الحالي. هل أنت متأكد؟')) return;
    try {
      // 1. Clear stale cloud config keys saved from old projects
      await adminDb.delete('system_settings', { key: 'legacy_cloud_url' }).catch(() => null);
      await adminDb.delete('system_settings', { key: 'old_cloud_config' }).catch(() => null);

      // 2. Bump cache_version on every channel/sub_channel so clients invalidate local cache
      const [chRes, subRes] = await Promise.all([
        supabase.from('channels').select('id,cache_version'),
        supabase.from('sub_channels').select('id,cache_version'),
      ]);
      for (const c of chRes.data ?? []) {
        await adminDb.update('channels', { id: c.id }, { cache_version: (c.cache_version ?? 1) + 1 }, true);
      }
      for (const s of subRes.data ?? []) {
        await adminDb.update('sub_channels', { id: s.id }, { cache_version: (s.cache_version ?? 1) + 1 }, true);
      }

      // 3. Mark a global cache reset timestamp the apps read on launch
      await adminDb.upsert('system_settings', {
        key: 'cache_reset',
        value: { resetAt: Date.now() },
        description: 'Force clients to flush local cache and refetch from current cloud',
      }, true);

      // 4. Re-encrypt + push so the new payload reaches GitHub immediately
      await adminDb.forceReencrypt().catch(() => null);

      toast.success('تم إعادة ضبط الكاش — ستجلب الأجهزة البيانات من الكلاود الحالي');
    } catch (e: any) {
      toast.error(`فشل إعادة الضبط: ${e?.message ?? 'خطأ'}`);
    }
  };

  if (loading) {
    return (
      <div className="bg-card rounded-2xl p-8 border border-border flex items-center justify-center">
        <Loader2 className="w-6 h-6 animate-spin text-muted-foreground" />
      </div>
    );
  }

  return (
    <div className="space-y-6">


      {/* Import & Export JSON (Unified Card) */}
      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
            <Upload className="w-5 h-5 text-primary" />
          </div>
          <div>
            <h3 className="text-lg font-bold text-foreground">إدارة ملفات القنوات JSON (استيراد ونسخ احتياطي)</h3>
            <p className="text-sm text-muted-foreground">
              تصدير نسخة احتياطية من كافة الأقسام والقنوات الحالية كملف JSON، أو استيراد ملف جديد واستبدال القنوات.
            </p>
          </div>
        </div>
        <input
          ref={fileRef}
          type="file"
          accept="application/json,.json"
          className="hidden"
          onChange={(e) => {
            const f = e.target.files?.[0];
            if (f) handleImportFile(f);
          }}
        />
        <div className="flex flex-wrap gap-3">
          <Button
            onClick={() => fileRef.current?.click()}
            disabled={importing}
            variant="outline"
            className="gap-2"
          >
            {importing ? (
              <><Loader2 className="w-4 h-4 animate-spin" /> جارٍ الاستيراد...</>
            ) : (
              <><Upload className="w-4 h-4" /> استيراد ملف قنوات JSON</>
            )}
          </Button>

          <Button
            onClick={handleExportJson}
            disabled={exportingJson}
            variant="outline"
            className="gap-2 border-primary/40 bg-primary/10 text-primary hover:bg-primary/20 hover:text-primary font-bold"
          >
            {exportingJson ? (
              <><Loader2 className="w-4 h-4 animate-spin" /> جارٍ تجهيز الملف...</>
            ) : (
              <><Download className="w-4 h-4" /> تنزيل القنوات كجيسون (نسخ احتياطي)</>
            )}
          </Button>
        </div>
      </div>

      {/* Bulk offline cache toggle */}
      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
            <HardDrive className="w-5 h-5 text-primary" />
          </div>
          <div>
            <h3 className="text-lg font-bold text-foreground">فرض التخزين المحلي المشفّر لجميع القنوات</h3>
            <p className="text-sm text-muted-foreground">
              يفعّل (أو يعطّل) خاصية "Offline Cache" لكل القنوات والقنوات الفرعية دفعة واحدة، ثم يُعيد التشفير ويرفع الملف تلقائياً.
            </p>
          </div>
        </div>
        <div className="flex flex-wrap gap-3">
          <Button
            onClick={() => handleBulkCache(true)}
            disabled={bulkCaching !== null}
            className="bg-primary text-primary-foreground hover:bg-primary/90"
          >
            {bulkCaching === 'on' ? (
              <><Loader2 className="w-4 h-4 mr-2 animate-spin" /> جارٍ التفعيل...</>
            ) : (
              <><HardDrive className="w-4 h-4 mr-2" /> تفعيل لكل القنوات</>
            )}
          </Button>
          <Button
            onClick={() => handleBulkCache(false)}
            disabled={bulkCaching !== null}
            variant="outline"
          >
            {bulkCaching === 'off' ? (
              <><Loader2 className="w-4 h-4 mr-2 animate-spin" /> جارٍ التعطيل...</>
            ) : (
              <>تعطيل لكل القنوات</>
            )}
          </Button>
        </div>
      </div>

      {/* Reset cache */}
      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-destructive/10 flex items-center justify-center">
            <RefreshCw className="w-5 h-5 text-destructive" />
          </div>
          <div>
            <h3 className="text-lg font-bold text-foreground">إعادة ضبط الكاش</h3>
            <p className="text-sm text-muted-foreground">
              يمسح بيانات القنوات و Cloud URL القديمة المخزنة في الأجهزة، ويجبر التطبيقات على إعادة الجلب من الكلاود الحالي.
            </p>
          </div>
        </div>
        <Button onClick={handleResetCache} variant="destructive" className="w-full">
          <RefreshCw className="w-4 h-4 ml-2" /> إعادة ضبط الكاش الآن
        </Button>
      </div>

      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
            <Volume2 className="w-5 h-5 text-primary" />
          </div>
          <div>
            <h3 className="text-lg font-bold text-foreground">نظام الأصوات الخارجية</h3>
            <p className="text-sm text-muted-foreground">أنشئ مجموعة أصوات ثم ارفعها دفعة واحدة إلى القنوات الفرعية المحددة.</p>
          </div>
        </div>
        <div className="space-y-2">
          {audioSources.map((audio, index) => (
            <div key={index} className="grid grid-cols-1 md:grid-cols-[180px_1fr_40px] gap-2 items-center">
              <Input value={audio.name} onChange={(e) => setAudioSources((list) => list.map((a, i) => i === index ? { ...a, name: e.target.value } : a))} placeholder="اسم المصدر" className="bg-secondary border-border" />
              <Input value={audio.url} onChange={(e) => setAudioSources((list) => list.map((a, i) => i === index ? { ...a, url: e.target.value } : a))} placeholder="https://audio.example.com/live.m3u8" className="bg-secondary border-border font-mono text-sm" dir="ltr" />
              <Button type="button" variant="ghost" size="icon" onClick={() => setAudioSources((list) => list.filter((_, i) => i !== index).length ? list.filter((_, i) => i !== index) : [{ name: '', url: '' }])}>
                <Trash2 className="w-4 h-4 text-destructive" />
              </Button>
            </div>
          ))}
          <Button type="button" variant="outline" size="sm" onClick={() => setAudioSources((list) => [...list, { name: '', url: '' }])}>
            <Plus className="w-4 h-4 ml-2" /> إضافة مصدر صوتي
          </Button>
        </div>
        <div className="space-y-2">
          <Label>القنوات الفرعية</Label>
          <div className="max-h-64 overflow-auto rounded-lg border border-border bg-secondary/40 p-2 space-y-1">
            {subChannelOptions.length === 0 ? <p className="text-sm text-muted-foreground p-3">لا توجد قنوات فرعية</p> : subChannelOptions.map((ch) => (
              <label key={ch.id} className="flex items-center gap-3 rounded-md px-3 py-2 hover:bg-background cursor-pointer">
                <input
                  type="checkbox"
                  className="w-4 h-4 accent-primary"
                  checked={selectedSubChannels.includes(ch.id)}
                  onChange={(e) => setSelectedSubChannels((ids) => e.target.checked ? [...ids, ch.id] : ids.filter((id) => id !== ch.id))}
                />
                <span className="text-sm text-foreground">{ch.name}</span>
                {ch.menuName && <span className="text-xs text-muted-foreground">{ch.menuName}</span>}
              </label>
            ))}
          </div>
        </div>
        <Button onClick={handleApplyAudioSources} disabled={uploadingAudio || selectedSubChannels.length === 0} className="w-full bg-primary text-primary-foreground hover:bg-primary/90">
          {uploadingAudio ? <Loader2 className="w-4 h-4 ml-2 animate-spin" /> : <Upload className="w-4 h-4 ml-2" />}
          رفع الأصوات إلى القنوات المحددة
        </Button>
      </div>

      {/* أداة سحب وترحيل صور القنوات الشاملة */}
      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
              <ImageIcon className="w-5 h-5 text-primary" />
            </div>
            <div>
              <h3 className="text-lg font-bold text-foreground">أداة سحب وترحيل صور القنوات الشاملة (Auto-Migrate Images)</h3>
              <p className="text-sm text-muted-foreground">
                تقوم بسحب جميع صور القنوات من الروابط الخارجية (مثل iili.io) ورفعها مباشرة إلى سحابة التخزين وتوجيهها عبر بروكسي Worker لتسريع التحميل وإخفاء عنوان السحابة.
              </p>
            </div>
          </div>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={handleScanChannelImages}
            disabled={scanningImages || migratingImages}
          >
            {scanningImages ? <Loader2 className="w-4 h-4 ml-1.5 animate-spin" /> : <RefreshCw className="w-4 h-4 ml-1.5" />}
            فحص روابط الصور
          </Button>
        </div>

        {scanStats && (
          <div className="grid grid-cols-2 md:grid-cols-4 gap-3 p-4 rounded-xl bg-secondary/50 border border-border">
            <div>
              <p className="text-xs text-muted-foreground">قنوات رئيسية تحتاج ترحيل</p>
              <p className="text-lg font-bold text-foreground mt-0.5">
                <span className="text-primary">{scanStats.extChannels}</span> / {scanStats.totalChannels}
              </p>
            </div>
            <div>
              <p className="text-xs text-muted-foreground">قنوات فرعية تحتاج ترحيل</p>
              <p className="text-lg font-bold text-foreground mt-0.5">
                <span className="text-primary">{scanStats.extSubs}</span> / {scanStats.totalSubs}
              </p>
            </div>
            <div>
              <p className="text-xs text-muted-foreground">إجمالي الروابط الفريدة</p>
              <p className="text-lg font-bold text-primary mt-0.5">{scanStats.uniqueUrls} صورة</p>
            </div>
            <div>
              <p className="text-xs text-muted-foreground">حالة بروكسي Worker</p>
              <p className="text-xs font-semibold mt-1 flex items-center gap-1">
                {scanStats.workerUrl ? (
                  <span className="text-emerald-500 inline-flex items-center gap-1">
                    <ShieldCheck className="w-3.5 h-3.5" /> جاهز ومفعل
                  </span>
                ) : (
                  <span className="text-amber-500 inline-flex items-center gap-1">
                    <AlertTriangle className="w-3.5 h-3.5" /> غير محدد (تخزين مباشر)
                  </span>
                )}
              </p>
            </div>
          </div>
        )}

        <div className="flex items-center justify-between gap-4 p-3 rounded-lg bg-secondary/30 border border-border flex-wrap">
          <div className="space-y-0.5">
            <Label className="text-sm font-medium text-foreground">توجيه الصور عبر Cloudflare Worker Proxy</Label>
            <p className="text-xs text-muted-foreground">
              يخفي عنوان Supabase ويخزن الصور مؤقتاً في كاش إيدج Cloudflare لتسريع فتح القنوات على شاشات الأندرويد وTV Box.
            </p>
          </div>
          <div className="flex items-center gap-2">
            <input
              type="checkbox"
              id="workerProxyToggle"
              checked={useWorkerProxy}
              onChange={(e) => setUseWorkerProxy(e.target.checked)}
              className="w-4 h-4 accent-primary rounded cursor-pointer"
            />
            <Label htmlFor="workerProxyToggle" className="text-xs cursor-pointer">تفعيل البروكسي</Label>
          </div>
        </div>

        {migrateProgress && (
          <div className="space-y-2 p-3 rounded-lg bg-primary/10 border border-primary/20">
            <div className="flex justify-between text-xs font-medium text-foreground">
              <span>{migrateProgress.stage}</span>
              <span>{Math.round((migrateProgress.current / migrateProgress.total) * 100)}%</span>
            </div>
            <div className="w-full bg-secondary h-2 rounded-full overflow-hidden">
              <div
                className="bg-primary h-full transition-all duration-300"
                style={{ width: `${(migrateProgress.current / migrateProgress.total) * 100}%` }}
              />
            </div>
          </div>
        )}

        {migrateLogs.length > 0 && (
          <div className="space-y-1.5">
            <Label className="text-xs text-muted-foreground">سجل تقدم العملية</Label>
            <div className="max-h-40 overflow-y-auto rounded-lg bg-black/60 p-2.5 font-mono text-[11px] text-green-400 space-y-0.5 border border-border" dir="ltr">
              {migrateLogs.map((log, idx) => (
                <div key={idx}>{log}</div>
              ))}
            </div>
          </div>
        )}

        <Button
          type="button"
          onClick={handleStartImageMigration}
          disabled={migratingImages}
          className="w-full bg-primary text-primary-foreground hover:bg-primary/90 font-medium"
        >
          {migratingImages ? (
            <>
              <Loader2 className="w-4 h-4 ml-2 animate-spin" />
              جارٍ سحب ورفع الصور وتحديث القنوات...
            </>
          ) : (
            <>
              <Play className="w-4 h-4 ml-2 fill-current" />
              بدء الترحيل التلقائي لجميع الصور إلى السحابة الآن
            </>
          )}
        </Button>
      </div>

      {/* وضع واجهة التطبيق */}
      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary/10 flex items-center justify-center">
            <Rocket className="w-5 h-5 text-primary" />
          </div>
          <div>
            <h3 className="text-lg font-bold text-foreground">وضع واجهة التطبيق (App Display Mode)</h3>
            <p className="text-sm text-muted-foreground">
              حدد وضع العرض في واجهة المستخدم: عرض البث والأفلام معاً، أو بث مباشر فقط، أو أفلام ومسلسلات فقط.
            </p>
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
          <div
            onClick={() => setAppDisplayMode('hybrid')}
            className={`p-4 rounded-xl border cursor-pointer transition-all ${
              appDisplayMode === 'hybrid'
                ? 'border-primary bg-primary/10 text-primary'
                : 'border-border bg-secondary/40 text-foreground hover:bg-secondary'
            }`}
          >
            <div className="font-bold flex items-center gap-2">
              <input type="radio" name="app_mode" checked={appDisplayMode === 'hybrid'} onChange={() => setAppDisplayMode('hybrid')} className="accent-primary" />
              <span>وضع هجين (Hybrid)</span>
            </div>
            <p className="text-xs text-muted-foreground mt-2">عرض قنوات البث المباشر والأفلام معاً [افتراضي]</p>
          </div>

          <div
            onClick={() => setAppDisplayMode('live')}
            className={`p-4 rounded-xl border cursor-pointer transition-all ${
              appDisplayMode === 'live'
                ? 'border-primary bg-primary/10 text-primary'
                : 'border-border bg-secondary/40 text-foreground hover:bg-secondary'
            }`}
          >
            <div className="font-bold flex items-center gap-2">
              <input type="radio" name="app_mode" checked={appDisplayMode === 'live'} onChange={() => setAppDisplayMode('live')} className="accent-primary" />
              <span>بث مباشر فقط (Live TV Only)</span>
            </div>
            <p className="text-xs text-muted-foreground mt-2">إخفاء أقسام الأفلام والتركيز على قنوات البث الحي</p>
          </div>

          <div
            onClick={() => setAppDisplayMode('movies')}
            className={`p-4 rounded-xl border cursor-pointer transition-all ${
              appDisplayMode === 'movies'
                ? 'border-primary bg-primary/10 text-primary'
                : 'border-border bg-secondary/40 text-foreground hover:bg-secondary'
            }`}
          >
            <div className="font-bold flex items-center gap-2">
              <input type="radio" name="app_mode" checked={appDisplayMode === 'movies'} onChange={() => setAppDisplayMode('movies')} className="accent-primary" />
              <span>أفلام ومسلسلات فقط (Movies Only)</span>
            </div>
            <p className="text-xs text-muted-foreground mt-2">إخفاء القنوات وتوجيه الواجهة لمكتبة وسلاسل الأفلام</p>
          </div>
        </div>
      </div>

      <div className="bg-card rounded-2xl p-6 border border-border space-y-4">
        <div className="flex items-center gap-3">
          <Cloud className="w-5 h-5 text-foreground" />
          <h3 className="text-lg font-bold text-foreground">سلوك التطبيق</h3>
        </div>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="space-y-2">
            <Label>استراتيجية الجلب</Label>
            <select
              className="w-full bg-background border border-border rounded-md h-10 px-3 text-foreground"
              value={settings.fetch_strategy ?? 'local_first'}
              onChange={(e) =>
                setSettings({ ...settings, fetch_strategy: e.target.value as Settings['fetch_strategy'] })
              }
            >
              <option value="local_first">المفتاح المحلي أولاً (موصى به)</option>
              <option value="remote_first">جلب المفتاح من السحابة دائماً</option>
            </select>
          </div>
          <div className="space-y-2">
            <Label>دورة تدوير المفتاح (أيام)</Label>
            <Input
              type="number"
              min={1}
              value={settings.rotation_days ?? 7}
              onChange={(e) => setSettings({ ...settings, rotation_days: Number(e.target.value) })}
            />
          </div>
        </div>
      </div>

      <div className="flex justify-end">
        <Button onClick={handleSave} disabled={saving}
          className="bg-primary text-primary-foreground hover:bg-primary/90">
          {saving ? (
            <><Loader2 className="w-4 h-4 mr-2 animate-spin" /> جارٍ الحفظ...</>
          ) : 'حفظ الإعدادات'}
        </Button>
      </div>
    </div>
  );
};

export default SystemSettingsManager;
