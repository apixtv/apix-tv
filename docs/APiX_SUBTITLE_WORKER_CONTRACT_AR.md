# عقد APiX Subtitle Worker API v1

## الفكرة

يضع المستخدم في لوحة التحكم **رابط Worker الأساسي فقط** مثل:

`https://apix-subtitles-1.example.workers.dev`

ولا يضيف `/v1/subtitles` أو معاملات أو IMDb ID. تطبيق Android يضيف المسار والمعاملات تلقائياً.

## طلب التطبيق

`GET {WORKER_BASE_URL}/v1/subtitles`

المعاملات:

| الاسم | مطلوب | الوصف |
|---|---|---|
| `imdbId` | نعم | IMDb ID مثل `tt0111161`، أو رقم TMDB عند عدم توفر IMDb |
| `type` | نعم | `movie` أو `series`؛ الأنمي يرسل `series` |
| `season` | للحلقات | رقم الموسم في TMDB |
| `episode` | للحلقات | رقم الحلقة داخل الموسم |
| `absoluteEpisode` | اختياري للأنمي | رقم الحلقة المتسلسل عبر المواسم؛ يسمح للعامل بتجربة `S01E<absoluteEpisode>` أيضاً |
| `languages` | لا | افتراضي `ar,en` |
| `maxPerLanguage` | لا | عدد أقصى لكل لغة؛ الافتراضي 20 والحد الأعلى 40 |

أمثلة:

```text
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0111161&type=movie&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0903747&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt2560140&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=16498&type=series&season=2&episode=8&absoluteEpisode=56&languages=ar,en
```

## استجابة موحدة إلزامية

```json
{
  "schemaVersion": 1,
  "ok": true,
  "provider": "apix-subtitle-worker",
  "request": {
    "imdbId": "tt0903747",
    "type": "series",
    "season": 1,
    "episode": 1,
    "languages": ["ar", "en"],
    "maxPerLanguage": 20
  },
  "providers": [
    { "id": "opensubtitles-v3", "ok": true, "count": 5 },
    { "id": "vidy", "ok": true, "count": 6 },
    { "id": "subdl-stremio", "ok": false, "count": 0, "error": "not_configured" }
  ],
  "subtitles": [
    {
      "id": "opensubtitles:unique-id-1",
      "url": "https://subtitle-host.example/subtitle.srt",
      "language": "ar",
      "displayLanguage": "Arabic",
      "format": "srt",
      "mimeType": "application/x-subrip",
      "release": "S01E01 WEB-DL",
      "source": "opensubtitles-v3",
      "downloadCount": 10000,
      "trusted": true,
      "hearingImpaired": false,
      "headers": {}
    }
  ],
  "languagesFound": ["ar", "en"],
  "missingLanguages": [],
  "complete": true
}
```

### قواعد مهمة

1. `subtitles[].url` يجب أن يكون رابط ملف الترجمة المباشر بصيغة HTTPS، لا صفحة تفاصيل ولا صفحة HTML.
2. `language` يستخدم ISO 639-1/2؛ الرموز `ar` و`ara` و`arb` تتحول إلى `ar`، و`en` و`eng` تتحول إلى `en`.
3. يمكن إرجاع عدة ترجمات للغة الواحدة، ولكل ترجمة `id` فريد.
4. يجب إرجاع `format` و`mimeType` بدقة. عند تعارض `format` مع امتداد الملف الحقيقي، الأولوية للامتداد الحقيقي.
5. `headers` كائن اختياري للترويسات الضرورية لتنزيل ملف الترجمة لاحقاً، ولا يعاد فيه أي سر API.
6. `source` و`release` للاستخدام الداخلي/التشخيص، ولا يعرض التطبيق اسم المصدر للمستخدم.
7. لا ترسل ملف الترجمة في JSON كـ Base64؛ أرسل رابط التنزيل المباشر.
8. Worker يعيد HTTP 200 حتى لو كانت النتائج جزئية، ويملأ `missingLanguages`. يعيد 502 فقط عندما تفشل جميع المصادر الخلفية.
9. محرك Android يجرب Worker الأول، وإذا بقيت لغة مطلوبة ناقصة ينتقل للثاني، ثم الثالث، ويجمع النتائج دون تكرار.
10. `/health` يرجع `{ "ok": true, "apiVersion": 1 }`.

## مصادر Worker الخلفية

- OpenSubtitles v3 Stremio addon: مصدر أول. يرد كائن `subtitles` يحتوي `url` و`lang` و`id`/`label` وفق بروتوكول Stremio.
- Vidy: `https://subtitles.vidy.st/search?id=...` وهو متوافق مع سجل HAR المرسل سابقاً.
- SubDL Stremio addon اختياري. عنوان الـ manifest الخاص به قد يحتوي إعداداً/مفتاح API؛ خزّنه في Cloudflare Worker Secret باسم `SUBDL_STREMIO_MANIFEST_URL` ولا تضعه في APK أو في إعدادات التطبيق العامة.

## إعداد Worker

```bash
npx wrangler secret put SUBDL_STREMIO_MANIFEST_URL
npx wrangler deploy
```

عند عدم ضبط سر SubDL، يعمل Worker مع OpenSubtitles v3 وVidy فقط.
