# محرك المصادر 3 — إضافات GitHub داخل Android

## الحالة الحالية

أصبح محرك المصادر 3 يقرأ مستودع مصادر عام من GitHub، وينزّل تعريفات المصادر بصيغة JSON، ثم يمررها إلى `UniversalExtractor` داخل التطبيق. لا يحتاج المحرك إلى Cloudflare Worker ولا ينفّذ JavaScript أو Kotlin أو ملفات APK/DEX قادمة من المستودع.

المحرك الحالي يحافظ على مسار التشغيل الموحد في APiX؛ كل رابط مستخرج يتحول إلى `ExtractorLink` وتبقى بيانات المصدر والجودات والترويسات ضمن جسر المشغل الموجود.

## رابط المستودع

من لوحة الإدارة > محرك المصادر 3، فعّل المحرك وأدخل رابط مستودع GitHub عام، مثل:

```
https://github.com/OWNER/REPOSITORY
```

أو رابط ملف الفهرس raw:

```
https://raw.githubusercontent.com/OWNER/REPOSITORY/BRANCH/apix-sources.json
```

يبحث رابط المستودع الجذري عن `apix-sources.json` في جذر الفرع `main`. إذا كان الفهرس في مكان آخر، أدخل رابط raw الكامل للملف.

## عقد الفهرس apix-sources.json

```json
{
  "schemaVersion": 1,
  "providers": [
    {
      "id": "sample-provider",
      "name": "Sample Provider",
      "path": "providers/sample-provider.json",
      "enabled": true
    }
  ]
}
```

يمكن أن تكون عناصر `providers` مسارات نصية مباشرة، أو كائنات تحتوي `path`. ويمكن أيضاً تضمين تعريف `ProviderRule` كاملاً داخل العنصر.

## تعريف كل مصدر

ملف المصدر هو كائن `ProviderRule` الحالي في APiX، مثال هيكلي:

```json
{
  "id": "sample-provider",
  "name": "Sample Provider",
  "enabled": true,
  "url": "https://example.org/search?q=${title:url}",
  "timeoutMs": 30000,
  "maxResults": 20,
  "workflow": [
    { "type": "html", "selector": "a.result", "attribute": "href", "multiple": true },
    { "type": "host_extractor" }
  ]
}
```

هذا مثال توضيحي للبنية فقط، وليس scraper جاهزاً أو موقعاً موصى به. يجب أن تكون خطوات كل مصدر متوافقة مع العمليات المدعومة فعلياً في `ProviderRules.kt` و`UniversalExtractor.kt`.

## الأمان والحدود

- يسمح فقط بروابط HTTPS على GitHub للفهرس وملفات الإضافات.
- يجب أن تبقى ملفات التعريف داخل المستودع نفسه.
- حد أقصى 50 مصدرًا.
- حد أقصى 512 KiB للفهرس و1 MiB لكل تعريف مصدر.
- تخزين مؤقت محلي لمدة 6 ساعات؛ عند تعذر التحديث يستخدم آخر فهرس صالح مخزن.
- يتحقق APiX من كل ProviderRule قبل تشغيله.
- التنفيذ محلي عبر محرك القواعد الأصلي؛ لا يتم تشغيل JavaScript أو bytecode من المستودع.
- لا يعني نجاح تنزيل الإضافة نجاح استخراج الفيديو. يجب اختبار البحث واستخراج الرابط وتشغيله على كل موقع.

## ما لا يزال مطلوباً

1. توفير مستودع GitHub الفعلي الذي يحتوي مصادر الأفلام والمسلسلات والأنمي.
2. تحويل تعريفات Vega TypeScript إلى تعريفات APiX JSON متوافقة؛ ملفات TypeScript لا تعمل مباشرة في هذا المحرك.
3. إضافة اختبارات لكل مصدر، ثم اختبار روابط التشغيل الفعلية والجودات والترويسات على Android.
