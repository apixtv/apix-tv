# Prompt — تكامل لوحة الإدارة مع APiX Movie Engine 3

أنت تعمل على مشروع APiX TV. أريد إضافة إعدادات محرك الأفلام 3 إلى لوحة الإدارة وربطها مع Backend ومصدر إعدادات Android. اقرأ المشروع الحالي قبل التعديل ولا تفترض أسماء الملفات أو الجداول.

## المعمارية المعتمدة

1. Android يحتوي محركاً مستقلاً اسمه `Movie Engine 3`، ولا يتصل إلا بأول Worker في قائمة الترتيب في كل مرة.
2. كل Worker هو حزمة مصادر مستقلة. Worker الواحد يشغّل بداخله عدة مستخرجات مواقع مشاهدة (حتى 10 تقريباً) ويرجع نتيجة JSON مستقلة لكل مصدر داخل `results[]`.
3. إذا أكمل Worker البحث وأعاد نتيجة واحدة أو أكثر، يوقف Android الانتقال إلى Worker التالي حتى لو فشلت بعض مستخرجات المواقع الداخلية.
4. إذا أعاد Worker `workerStatus: "exhausted"` أو `exhausted: true`، أو انتهت الحصة/حدث HTTP 429، ينتقل Android إلى Worker التالي.
5. إذا فشل الاتصال أو تأخر أو رجع JSON غير صالح أو خطأ مؤقت، يعيد Android الطلب مرة واحدة فقط على Worker نفسه، ثم ينتقل إلى التالي.
6. لا ترسل الطلب إلى كل Workers بالتوازي. ترتيب القائمة هو ترتيب الأولوية.
7. لا يمر الفيديو عبر Cloudflare. Workers تستخرج بيانات التشغيل فقط، والمشغل يتصل برابط المصدر الأصلي مع Headers.

## المطلوب في لوحة الإدارة

في قسم الأفلام، أضف في نهاية الصفحة قسماً واضحاً بعنوان **محرك الأفلام 3** يتضمن:

- مفتاح تفعيل/إيقاف `enabled`.
- قائمة مرتبة من روابط Workers الأساسية، كل عنصر رابط HTTPS مستقل.
- أزرار إضافة رابط، حذف رابط، نقل للأعلى/للأسفل أو إعادة ترتيب بالسحب.
- زر اختبار لكل Worker يستدعي `GET {workerBaseUrl}/health`.
- اعرض الفرق بين: اتصال ناجح مع `adapterCount > 0`، اتصال ناجح لكن `adapterCount = 0` (Worker منشور ولا يحتوي مستخرجات حقيقية بعد)، وفشل الاتصال.
- لا تجعل اختبار `/health` يدّعي أن استخراج المشاهدة يعمل؛ هو اختبار صحة Worker فقط.
- لا تعدّل إعدادات المحركين الأساسيين أو محرك الترجمات ولا تعِد تسميتهما.

## كائن الإعداد المطلوب حفظه

احفظ هذا الكائن داخل نفس سجل/JSON إعدادات الأفلام الذي يستخدمه `MovieGateway` الحالي، مع المحافظة على جميع الحقول القديمة وعدم حذفها:

```json
{
  "movieEngine3": {
    "enabled": true,
    "workers": [
      "https://download.qpis.workers.dev/"
    ],
    "maxAttemptsPerWorker": 2,
    "timeoutMs": 18000,
    "maxTotalMs": 60000
  }
}
```

المعاني:
- `enabled`: تفعيل المحرك أو إيقافه.
- `workers`: عناوين Worker الأساسية بترتيب الأولوية. احفظها كـ Array من Strings. لا تكتب `/v1/resolve` في قاعدة الإعدادات عادة؛ Android يضيف المسار تلقائياً.
- `maxAttemptsPerWorker`: القيمة 2 (المحاولة الأساسية + إعادة محاولة واحدة).
- `timeoutMs`: 18000 افتراضياً.
- `maxTotalMs`: 60000 افتراضياً للبحث عبر قائمة Workers كلها.

استخدم اسم المفتاح `workers` في الإخراج إلى Android. لا تنشئ بنية إعدادات ثانية ولا تضع هذا الكائن داخل `subtitleEngines`.

## تكامل Backend / movie-gateway

- افحص كيف يحفظ Admin إعدادات الأفلام حالياً وكيف يقرأ `MovieGateway` الإعدادات.
- عدّل الحفظ والقراءة/الاستجابة بحيث يحتوي JSON الذي يصل إلى Android على `config.movieEngine3` أو الحقل المباشر الذي يتوقعه `MoviesConfig` بعد نفس نمط التغليف الحالي. لا تغيّر شكل بقية `config`.
- لا تجعل Backend يتصل بجميع Workers نيابة عن Android. وظيفته حفظ/إرجاع القائمة فقط؛ Android هو من يطبق الترتيب وإعادة المحاولة.
- تحقق من عدم قص قائمة الروابط أو إعادة ترتيبها أو تحويلها إلى Object بدلاً من Array.
- لا تسجل أسرار أو Cookies أو روابط تشغيل موقعة في logs.

## عقد Worker الذي يجب الحفاظ عليه

طلب Android هو `POST /v1/resolve` ويحتوي:

```json
{
  "schemaVersion": 1,
  "engine": "apix-movie-engine-3",
  "type": "movie|series|anime",
  "kind": "movie|series|anime",
  "tmdbId": 278,
  "imdbId": "tt0111161",
  "aniListId": null,
  "title": "Example",
  "altTitles": [],
  "year": 1994,
  "season": null,
  "episode": null
}
```

استجابة Worker القياسية:

```json
{
  "schemaVersion": 1,
  "ok": true,
  "provider": "apix-movie-engine-3",
  "workerStatus": "complete",
  "exhausted": false,
  "summary": { "total": 10, "success": 2, "partial": 0, "failed": 8, "links": 3 },
  "results": [
    {
      "sourceId": "topcinema",
      "sourceName": "Top Cinema",
      "status": "success",
      "config": {
        "url": "https://media.example/stream.m3u8",
        "name": "Example",
        "player": "native",
        "backupUrl": "",
        "subtitleUrl": "",
        "headers": { "User-Agent": "...", "Referer": "...", "Origin": "", "Cookie": "" },
        "drm": null,
        "servers": [],
        "audioSources": [],
        "subtitleTracks": [],
        "forcedAspectRatio": "16:9",
        "lockAspectRatio": false,
        "webViewOrientation": "landscape"
      }
    }
  ],
  "failures": []
}
```

كل عنصر داخل `results[]` مصدر مستقل. لا تدمج Headers أو DRM أو player type أو الجودة لمصدر في مصدر آخر. صيغة JSON واحدة بمصفوفة `results[]`؛ لا ترسل عدة كائنات JSON مفصولة بنقطة.

## اختبارات إلزامية قبل إنهاء العمل

1. احفظ `enabled=false` وتأكد أن Android لا يطلب أي Worker.
2. احفظ Worker واحداً وتأكد أن إعداد Android المسترجع يحتويه حرفياً.
3. احفظ ثلاثة Workers وتأكد من بقاء ترتيبها كما أدخله المدير.
4. اختبر `/health` لرابط صحيح وآخر خطأ، وأظهر `adapterCount`.
5. اختبر أن `movie-gateway` يعيد `movieEngine3` مع بقية إعدادات الأفلام دون حذف أو تغيير.
6. لا تنشئ fallback على السيرفر من Backend ولا تطلب كل Workers بالتوازي؛ هذا موجود في عميل Android.
7. اختبر صلاحية الروابط HTTPS ورفض روابط غير صالحة.
8. لا تدّع أن المصادر الحقيقية تعمل بمجرد نجاح `/health`. يجب أن يكون `adapterCount > 0` ثم اختبار `/v1/resolve` على فيلم ومسلسل وأنمي بعد تركيب مستخرجات المصدر.
9. اكتب تقريراً بكل الملفات التي عدّلتها وسبب تعديل كل ملف، ونتائج الاختبارات الفعلية.

## قيود مهمة

- لا تلمس مشغل الفيديو أو المحركين الأساسيين إلا إذا أثبت الاختبار ضرورة ذلك.
- لا تغيّر API المحرك 3 الموجود في Android دون سبب موثق.
- لا تستخدم KV أو D1 أو R2 لمجرد تخزين قائمة Workers؛ المطلوب تخزين إعدادات المحرك داخل سجل config الحالي.
- لا تكتب نجاحاً وهمياً ولا تعتبر Worker بلا adapters مصدراً صالحاً.
- لا تحذف إعدادات لوحة موجودة ولا تغيّر معرفاتها أو بنية قاعدة البيانات دون ترحيل متوافق.

ابدأ بفحص المشروع، نفّذ التعديلات، اختبر الحفظ والقراءة من Backend إلى Android، ثم قدّم قائمة الملفات المعدلة وأسبابها ونتائج الاختبار.
