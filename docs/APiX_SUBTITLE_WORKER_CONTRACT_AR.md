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
| `imdbId` | عادةً نعم | IMDb ID مثل `tt0111161`، أو رقم TMDB عند عدم توفر IMDb؛ يمكن تركه فارغاً عند إرسال AniList ID + الحلقة المحلية |
| `type` | نعم | `movie` أو `series`؛ الأنمي يرسل `series` |
| `season` | للحلقات | رقم الموسم؛ مطلوب مع IMDb/TMDB، واختياري عند إرسال AniList ID + الحلقة المحلية |
| `episode` | للحلقات | رقم الحلقة داخل الموسم؛ مطلوب مع IMDb/TMDB، واختياري عند إرسال AniList ID + الحلقة المحلية |
| `absoluteEpisode` | اختياري للأنمي | رقم الحلقة المتسلسل عبر المواسم؛ يسمح للعامل بتجربة `S01E<absoluteEpisode>` أيضاً |
| `aniListId` | اختياري لمسلسلات الأنمي | رقم إدخال AniList الخاص بالموسم/الجزء المحدد |
| `aniListEpisode` | اختياري لمسلسلات الأنمي | رقم الحلقة المحلي داخل إدخال AniList المحدد |
| `languages` | لا | افتراضي `ar,en` |
| `maxPerLanguage` | لا | عدد أقصى لكل لغة؛ الافتراضي 20 والحد الأعلى 40 |

أمثلة:

```text
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0111161&type=movie&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0903747&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt2560140&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20
GET https://YOUR-WORKER.workers.dev/v1/subtitles?type=series&aniListId=21&aniListEpisode=5&languages=ar,en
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

- OpenSubtitles v3 Stremio addon: يستقبل IMDb ID ورقم الموسم/الحلقة المطابقين لـ IMDb.
- Vidy: `https://subtitles.vidy.st/search?id=...` ويستخدم IMDb أو TMDB ID بحسب مرحلة البحث.
- Wyzie: يستخدم AniList ID ورقم الحلقة المحلي مباشرة لمسلسلات الأنمي. يتطلب مفتاح API محفوظاً كسِرّ في Cloudflare باسم `WYZIE_API_KEY`.
- SubDL Stremio addon اختياري. عنوان الـ manifest الخاص به قد يحتوي إعداداً/مفتاح API؛ خزّنه كـ Cloudflare Secret باسم `SUBDL_STREMIO_MANIFEST_URL` ولا تضعه في APK أو في إعدادات التطبيق العامة.

## ترتيب هويات مسلسل الأنمي

يستقبل الـ Worker هوية واحدة في كل طلب حسب مرحلة محرك Android:
1. TMDB ID + TMDB S/E (ومعامل absolute اختياري).
2. IMDb ID + IMDb S/E بعد تحويل ترقيم الحلقة.
3. AniList ID + AniList episode المحلي.

في طلب AniList يمكن ترك `imdbId` و`tmdbId` فارغين، بشرط إرسال `aniListId` و`aniListEpisode` مع `type=series`، والموسم/الحلقة القياسيين لأغراض التوافق مع عقد v1.

## إعداد Worker

تُضبط الأسرار لكل Worker deployment بشكل مستقل:

```bash
npx wrangler secret put WYZIE_API_KEY
npx wrangler secret put SUBDL_STREMIO_MANIFEST_URL
npx wrangler deploy
```

يجب ضبط `WYZIE_API_KEY` في Worker 1 وWorker 2 كليهما حتى تتوفر مرحلة AniList المجانية في كليهما. عند عدم ضبطه، سيستمر الـ Worker في العمل مع هويات TMDB/IMDb ومصادرها المتاحة، لكنه لن ينفذ بحث Wyzie بالـ AniList.
