import React, { useState, useEffect, useRef } from 'react';
import { supabase } from '@/integrations/supabase/client';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Button } from '@/components/ui/button';
import { Tabs, TabsList, TabsTrigger, TabsContent } from '@/components/ui/tabs';
import { Link, ImageOff, Upload, Loader2, CheckCircle2, Trash2, ShieldCheck, Globe } from 'lucide-react';
import { toast } from 'sonner';

interface ImageUploaderProps {
  value: string;
  onChange: (url: string) => void;
  label?: string;
}

const ImageUploader: React.FC<ImageUploaderProps> = ({ 
  value, 
  onChange, 
  label = 'صورة القناة' 
}) => {
  const [activeTab, setActiveTab] = useState<'upload' | 'url'>('upload');
  const [uploading, setUploading] = useState(false);
  const [previewError, setPreviewError] = useState(false);
  const [workerUrl, setWorkerUrl] = useState<string>('');
  const [isDragOver, setIsDragOver] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  // Load cloudflare worker url if configured
  useEffect(() => {
    let isMounted = true;
    (async () => {
      try {
        const { data } = await supabase
          .from('system_settings')
          .select('value')
          .eq('key', 'cloudflare_config')
          .maybeSingle();
        if (isMounted && data?.value) {
          const cfg = data.value as any;
          if (cfg.workerUrl && typeof cfg.workerUrl === 'string') {
            setWorkerUrl(cfg.workerUrl.trim().replace(/\/+$/, ''));
          }
        }
      } catch {
        // quiet fallback
      }
    })();
    return () => { isMounted = false; };
  }, []);

  const handleUrlChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    setPreviewError(false);
    onChange(e.target.value.trim());
  };

  const uploadFile = async (file: File) => {
    // Validate file type
    const validTypes = ['image/png', 'image/jpeg', 'image/jpg', 'image/webp', 'image/svg+xml'];
    if (!validTypes.includes(file.type.toLowerCase())) {
      toast.error('نوع الملف غير مدعوم. يرجى اختيار PNG أو JPG أو WEBP أو SVG');
      return;
    }

    if (file.size > 10 * 1024 * 1024) {
      toast.error('حجم الصورة كبير جداً (الحد الأقصى 10 ميغابايت)');
      return;
    }

    setUploading(true);
    setPreviewError(false);
    try {
      // Clean filename
      const ext = file.name.split('.').pop()?.toLowerCase() || 'png';
      const cleanBase = file.name
        .substring(0, file.name.lastIndexOf('.'))
        .replace(/[^a-zA-Z0-9_-]/g, '_')
        .substring(0, 30);
      const fileName = `${Date.now()}_${cleanBase || 'channel'}.${ext}`;
      const storagePath = `channel-icons/${fileName}`;

      const { error: uploadError } = await supabase.storage
        .from('app-builds')
        .upload(storagePath, file, {
          cacheControl: '31536000',
          upsert: true,
          contentType: file.type || 'image/png',
        });

      if (uploadError) throw uploadError;

      // Determine final URL (proxy via Worker if available, else direct Supabase storage)
      let finalUrl = '';
      if (workerUrl) {
        finalUrl = `${workerUrl}/cdn/channel-icons/${fileName}`;
      } else {
        const { data: pubData } = supabase.storage
          .from('app-builds')
          .getPublicUrl(storagePath);
        finalUrl = pubData.publicUrl;
      }

      onChange(finalUrl);
      toast.success('تم رفع الصورة بنجاح وتجهيز الرابط السحابي');
    } catch (e: any) {
      toast.error(`فشل رفع الصورة: ${e?.message || 'خطأ غير معروف'}`);
    } finally {
      setUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const handleFileSelect = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) uploadFile(file);
  };

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragOver(false);
    const file = e.dataTransfer.files?.[0];
    if (file) uploadFile(file);
  };

  const handleClear = () => {
    onChange('');
    setPreviewError(false);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const hasUrl = value && value.trim() !== '';
  const isWorkerProxied = hasUrl && ((value.includes('/cdn/') || value.includes('/img/')) || (workerUrl && value.startsWith(workerUrl)));
  const isSupabaseStored = hasUrl && value.includes('supabase.co');

  return (
    <div className="space-y-3 w-full min-w-0 max-w-full overflow-hidden">
      <div className="flex items-center justify-between">
        <Label className="text-foreground font-medium">{label} (اختياري)</Label>
        {hasUrl && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={handleClear}
            className="h-7 text-xs text-destructive hover:text-destructive hover:bg-destructive/10"
          >
            <Trash2 className="w-3.5 h-3.5 ml-1" />
            إزالة الصورة
          </Button>
        )}
      </div>

      <Tabs value={activeTab} onValueChange={(v) => setActiveTab(v as 'upload' | 'url')} className="w-full">
        <TabsList className="grid grid-cols-2 bg-secondary/60 mb-2">
          <TabsTrigger value="upload" className="text-xs">
            <Upload className="w-3.5 h-3.5 ml-1.5" />
            رفع من الجهاز
          </TabsTrigger>
          <TabsTrigger value="url" className="text-xs">
            <Link className="w-3.5 h-3.5 ml-1.5" />
            رابط مباشر (URL)
          </TabsTrigger>
        </TabsList>

        <TabsContent value="upload" className="mt-0">
          <input
            type="file"
            ref={fileInputRef}
            onChange={handleFileSelect}
            accept="image/png,image/jpeg,image/jpg,image/webp,image/svg+xml"
            className="hidden"
          />

          <div
            onDragOver={(e) => { e.preventDefault(); setIsDragOver(true); }}
            onDragLeave={() => setIsDragOver(false)}
            onDrop={handleDrop}
            onClick={() => fileInputRef.current?.click()}
            className={`border-2 border-dashed rounded-xl p-4 text-center cursor-pointer transition-colors ${
              isDragOver 
                ? 'border-primary bg-primary/10' 
                : 'border-border hover:border-primary/60 bg-secondary/30 hover:bg-secondary/50'
            }`}
          >
            {uploading ? (
              <div className="flex flex-col items-center justify-center py-2 text-primary">
                <Loader2 className="w-6 h-6 animate-spin mb-1" />
                <span className="text-xs font-medium">جارٍ رفع الصورة إلى السحابة...</span>
              </div>
            ) : (
              <div className="flex flex-col items-center justify-center py-1">
                <Upload className="w-5 h-5 text-muted-foreground mb-1" />
                <p className="text-xs font-medium text-foreground">
                  اضغط لاختيار صورة أو اسحبها هنا
                </p>
                <p className="text-[10px] text-muted-foreground mt-0.5">
                  PNG, JPG, WEBP, SVG (حتى 10MB) • تُخزن بالسحابة مباشرة
                </p>
              </div>
            )}
          </div>
        </TabsContent>

        <TabsContent value="url" className="mt-0">
          <div className="relative w-full min-w-0">
            <Link className="absolute right-3 top-1/2 -translate-y-1/2 w-4 h-4 text-muted-foreground" />
            <Input
              type="url"
              value={value}
              onChange={handleUrlChange}
              placeholder="https://..."
              className="pr-10 bg-secondary border-border font-mono text-xs w-full min-w-0"
              dir="ltr"
            />
          </div>
        </TabsContent>
      </Tabs>

      {/* Image Preview & Status */}
      {hasUrl && (
        <div className="flex items-center gap-3 p-3 rounded-xl bg-secondary/60 border border-border w-full min-w-0 max-w-full overflow-hidden">
          <div className="w-14 h-14 rounded-lg bg-background/80 border border-border flex items-center justify-center overflow-hidden shrink-0">
            {previewError ? (
              <ImageOff className="w-6 h-6 text-muted-foreground" />
            ) : (
              <img 
                src={value}
                alt="Preview"
                className="w-12 h-12 object-contain"
                onError={() => setPreviewError(true)}
                onLoad={() => setPreviewError(false)}
              />
            )}
          </div>
          <div className="flex-1 min-w-0 overflow-hidden">
            <div className="flex items-center gap-1.5 mb-0.5 flex-wrap min-w-0">
              <span className="text-xs font-semibold text-foreground shrink-0">
                {previewError ? 'فشل تحميل الصورة' : 'معاينة الشعار'}
              </span>
              {isWorkerProxied ? (
                <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded text-[10px] bg-primary/10 text-primary border border-primary/20 shrink-0">
                  <ShieldCheck className="w-3 h-3" /> بروكسي مشفر
                </span>
              ) : isSupabaseStored ? (
                <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded text-[10px] bg-emerald-500/10 text-emerald-500 border border-emerald-500/20 shrink-0">
                  <CheckCircle2 className="w-3 h-3" /> سحابة APiX
                </span>
              ) : (
                <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded text-[10px] bg-muted text-muted-foreground border border-border shrink-0">
                  <Globe className="w-3 h-3" /> رابط خارجي
                </span>
              )}
            </div>
            <p className="text-[11px] text-muted-foreground truncate font-mono block w-full min-w-0 overflow-hidden" dir="ltr" title={value}>
              {value}
            </p>
          </div>
        </div>
      )}
    </div>
  );
};

export default ImageUploader;
