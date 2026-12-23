import React, { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Check, Copy, Download, Sparkles } from 'lucide-react';
import { toast } from 'sonner';
import prompt from '@/content/themeDesignPrompt.md?raw';

/** Copies the full theme-engine design prompt: paste it into any AI, add a style description, get a valid theme ZIP. */
const ThemePromptCopy: React.FC = () => {
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(prompt);
    } catch {
      const ta = document.createElement('textarea');
      ta.value = prompt; ta.style.position = 'fixed'; ta.style.opacity = '0';
      document.body.appendChild(ta); ta.select(); document.execCommand('copy'); ta.remove();
    }
    setCopied(true);
    toast.success('تم نسخ البرومبت — الصقه في أي ذكاء اصطناعي ثم اكتب وصف التصميم الذي تريده');
    setTimeout(() => setCopied(false), 2500);
  };

  const download = () => {
    const url = URL.createObjectURL(new Blob([prompt], { type: 'text/markdown;charset=utf-8' }));
    const a = document.createElement('a'); a.href = url; a.download = 'APiX-theme-prompt.md'; a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <Card className="border-border bg-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><Sparkles className="w-5 h-5 text-primary" />برومبت تصميم ثيم بالذكاء الاصطناعي</CardTitle>
        <CardDescription>
          يشرح محرك الثيمات بالكامل: مسارات ملف ZIP، كل الشاشات والأزرار والأيقونات والبيانات، تصميم الهاتف والتابلت والتلفاز، وطريقة التحقق.
          انسخه وأرسله لأي ذكاء اصطناعي، واكتب بعده الشكل الذي تريده، ليعطيك ملف ZIP يقبله التطبيق مباشرة.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col sm:flex-row gap-2">
        <Button type="button" className="flex-1" onClick={copy}>
          {copied ? <Check className="w-4 h-4 ml-2" /> : <Copy className="w-4 h-4 ml-2" />}
          {copied ? 'تم النسخ' : 'نسخ برومبت'}
        </Button>
        <Button type="button" variant="outline" onClick={download}>
          <Download className="w-4 h-4 ml-2" />تنزيل كملف
        </Button>
      </CardContent>
    </Card>
  );
};

export default ThemePromptCopy;
