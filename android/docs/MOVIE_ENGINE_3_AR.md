# APiX Movie Engine 3 — مواصفات التكامل

## الحالة الحالية

- عميل Android للمحرك 3 مضاف في `app/src/main/java/com/apix/app/ui/Home/Movies/engine/MovieEngine3Client.kt`.
- يقرأ إعدادات `movieEngine3` من كائن إعدادات الأفلام.
- يتصل بعنوان Worker واحد فقط في كل محاولة، وبالترتيب الموجود في `workers`.
- يرسل طلب JSON يتضمن نوع العمل والمعرّفات والعنوان والسنة والموسم والحلقة.
- يستقبل نتائج كل مصدر داخل `results[]` ويحّولها إلى `ExtractorLink` مع الحفاظ على هوية المصدر والترويسات وDRM والصوت والترجمات وبيانات المشغل.
- تضاف النتائج إلى تجميع المشغل الحالي. لم يتم حذف أو استبدال مساري التشغيل الأساسيين.
- Worker JS المرفق هو طبقة API والمنسّق. لا يحتوي بعد على مستخرجات مواقع حقيقية لأن نسخة Android الأحدث التي وصلت لا تتضمن ملفات إضافات Top Cinema أو فاصل أو Akwam أو غيرها.

## إعداد التطبيق الذي يجب أن يعيده movie-gateway

```json
{
  "movieEngine3": {
    "enabled": true,
    "workers": [
      "https://download.qpis.workers.dev/",
      "https://backup-worker.example.workers.dev/"
    ],
    "maxAttemptsPerWorker": 2,
    "timeoutMs": 18000,
    "maxTotalMs": 60000
  }
}
```

`workers` قائمة مرتبة. لا يتصل التطبيق بكل الروابط معاً. يطبّق المحرك محاولتين كحد أقصى لكل Worker، ثم ينتقل إلى التالي عند فشل النقل/الاستجابة أو عند إرجاع Worker حالة نفاد صريحة. المهلة الإجمالية الافتراضية للمحرك 60 ثانية.

الرابط يمكن أن يكون عنواناً أساسياً، وسيضيف Android `/v1/resolve`. إذا انتهى العنوان أصلاً بـ `/v1/resolve` فسيستخدم كما هو. يقبل التطبيق HTTPS فقط.

## طلب Android إلى Worker

`POST https://WORKER_HOST/v1/resolve`

```json
{
  "schemaVersion": 1,
  "engine": "apix-movie-engine-3",
  "type": "series",
  "kind": "series",
  "tmdbId": 1399,
  "imdbId": "tt0903747",
  "aniListId": null,
  "title": "Game of Thrones",
  "altTitles": [],
  "year": 2011,
  "season": 1,
  "episode": 2
}
```

للفيلم تكون `season` و`episode` مساويتين لـ `null`. للأنمي يرسل أيضاً `aniListId` متى توفر. لا تعتمد كل الإضافات على TMDB وحده، لذلك يجب أن تستخدم الإضافة العنوان والعناوين البديلة والسنة عند الحاجة.

## استجابة Worker

يجب أن تكون استجابة JSON واحدة. لا ترسل كائنات JSON متتابعة مفصولة بنقطة؛ هذا ليس JSON قياسياً.

```json
{
  "schemaVersion": 1,
  "ok": true,
  "provider": "apix-movie-engine-3",
  "workerStatus": "complete",
  "exhausted": false,
  "summary": {
    "total": 10,
    "success": 2,
    "partial": 0,
    "failed": 8,
    "links": 3
  },
  "results": [
    {
      "sourceId": "topcinema",
      "sourceName": "Top Cinema",
      "status": "success",
      "config": {
        "url": "https://media.example/video.m3u8",
        "name": "Example Movie",
        "player": "native",
        "backupUrl": "",
        "subtitleUrl": "",
        "headers": {
          "User-Agent": "Mozilla/5.0",
          "Referer": "https://source.example/",
          "Origin": "https://source.example",
          "Cookie": ""
        },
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

روابط المثال توضيحية فقط.

## قواعد الحالة والانتقال بين Workers

- `workerStatus: "complete"` مع نتيجة جزئية: التطبيق يعرض كل مصادر `success` و`partial` ويوقف failover. لا يطلب Worker الثاني لمجرد أن بعض مستخرجات Worker الأول فشلت.
- `workerStatus: "exhausted"` أو `exhausted: true`: يحتفظ التطبيق بأي نتائج صالحة وصلت ثم ينتقل إلى Worker التالي.
- HTTP 429 أو نفاد صريح: ينتقل مباشرة إلى Worker التالي ولا يكرر الطلب على Worker المنتهية حصته.
- timeout أو JSON تالف أو أخطاء HTTP مؤقتة/5xx: يعيد المحاولة مرة واحدة لنفس Worker، ثم ينتقل إلى التالي.
- `ok: false` غير القابل لإعادة المحاولة: ينتقل إلى التالي.
- التكرار في المصادر لا يمنع عرض مصادر مختلفة إذا كان عنوان URL نفسه لكن المصدر أو Headers أو طريقة المشغل مختلفة.

يجب أن يكون Worker دقيقاً في `workerStatus`: إذا نجح مصدر واحد أو أكثر، أعد `complete` حتى لو فشلت بقية المستخرجات. إذا لم ينتج Worker أي رابط صالح أو نفدت ميزانيته، أعد `exhausted` حتى ينتقل التطبيق إلى الرابط التالي.

## شكل config لكل مصدر

كل عنصر في `results[]` مستقل ولا تخلط بياناته مع مصادر أخرى. الحقول المدعومة:

- `url`, `name`, `player` (`native`, `jw`, `shaka`), `backupUrl`, `subtitleUrl`.
- `headers`: جميع ترويسات التشغيل، مثل `User-Agent`, `Referer`, `Origin`, `Cookie` وأي Headers مخصصة.
- `drm`: `scheme`, `keyId`, `key`, `licenseUrl`، و`drmLicenseHeaders` عند الحاجة.
- `servers[]`: مرايا أو سيرفرات فرعية للمصدر، وكل عنصر يمكن أن يحتوي `id`, `name`, `url`, `playerType`, `headers`, `drm`, `variants[]`, وصوت/ترجمة/توجيه منفصل.
- `variants[]`: جودات المصدر نفسه، وكل عنصر يحتوي `name`, `url`, `quality`, `type`, `headers`, `drm`.
- `audioSources[]`, `subtitleTracks[]`, `forcedAspectRatio`, `lockAspectRatio`, `webViewOrientation`.

إذا كان للمصدر `servers[]`، يعرض Android كل سيرفر فرعي مستقلاً باسم المصدر مع اسم السيرفر الفرعي. وإذا لم تكن هناك `servers[]`، يعرض `url` أو `variants[]` كسيرفر واحد مع جوداته.

## Worker

الملف `worker/apix-movie-engine-3.js` لا يحتاج KV أو D1 أو R2 أو حزم NPM. انسخه إلى Cloudflare Worker جديد. يوفر:

- `GET /health`
- `POST /v1/resolve`
- CORS وJSON موحداً.
- عزل فشل كل adapter عن بقية المصادر.
- حد أقصى 10 adapters، وبحد أقصى 4 تعمل بالتوازي داخل Worker.
- مهلة إجمالية داخلية، وحداً لحجم الطلب والاستجابة من المصدر.
- تطبيع بيانات المصدر إلى عقد APiX، ولا يمرر بايتات الفيديو.

**تنبيه:** قائمة `SOURCE_ADAPTERS` فارغة عمداً في هذه النسخة. يجب نقل شيفرات إضافات المواقع الحقيقية إليها. فحص `/health` يثبت أن Worker منشور، لكنه لا يثبت أن أي موقع مشاهدة تم استخراج روابطه؛ الحقل `adapterCount` يوضح ذلك.

## الاختبار

من مجلد `android` نفّذ:

```bash
node tests/MovieEngine3WorkerContractCheck.mjs
```

هذا الاختبار يراجع عقد Worker والتحقق من IDs وتطبيع config وحفظ headers وDRM/audio/subtitles/aspect وإرجاع exhausted حين لا توجد adapters. لا يثبت تشغيل مواقع مشاهدة فعلية لأن شيفرات المواقع غير موجودة في الأرشيف الحالي.

بناء Android الكامل لم يُثبت بعد: محاولة `./gradlew :app:compileDebugKotlin --offline` توقفت قبل بدء Gradle لأن Gradle Wrapper حاول تنزيل Gradle 8.9 وبيئة البناء لم تتصل بـ `services.gradle.org`.
