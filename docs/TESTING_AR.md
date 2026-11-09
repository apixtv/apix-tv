# اختبارات محرك الترجمات

## 1. اختبار Worker محلياً

من داخل مجلد `cloudflare-worker`:

```bash
npm test
```

الاختبار يستبدل `fetch` باستجابات تجريبية، ويتحقق من دمج OpenSubtitles وVidy، وتحويل `ara` إلى `ar`، وحل تعارض `format=ssa` مع `fileName=.srt`، وإزالة التكرار.

## 2. نشر Worker

```bash
cp wrangler.toml.example wrangler.toml
# عدّل name في wrangler.toml
npx wrangler deploy
```

اختبر الصحة:

```bash
curl -i https://YOUR-WORKER.workers.dev/health
```

اختبار فيلم:

```bash
curl -s "https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0111161&type=movie&languages=ar,en&maxPerLanguage=20" | jq
```

اختبار مسلسل:

```bash
curl -s "https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt0903747&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20" | jq
```

اختبار أنمي:

```bash
curl -s "https://YOUR-WORKER.workers.dev/v1/subtitles?imdbId=tt2560140&type=series&season=1&episode=1&languages=ar,en&maxPerLanguage=20" | jq
```

## 3. تشخيص التطبيق

استخدم:

```bash
adb logcat -s APiXSubtitleEngine VidySubtitles
```

رسائل مهمة:
- `internal:vidy returned ...`
- `worker-1 accepted=...; missing=[...]`
- `worker-2 ...`
- `finished: total=..., languages=..., missing=...`

لا تسجل روابط خاصة أو مفاتيح API في Logcat.

## 4. حالات القبول

1. الداخلي فقط: `internal.enabled=true`, `worker.enabled=false`.
2. Workers فقط: `internal.enabled=false`, `worker.enabled=true`.
3. الاثنين: الداخلي أولاً، وWorker يبدأ فقط إذا بقيت لغة مطلوبة ناقصة.
4. Worker 1 يرجع العربية فقط؛ يجب أن يستدعي التطبيق Worker 2 لجلب الإنجليزية، ثم يحتفظ بنتائج الاثنين.
5. Worker 1 يرجع العربية والإنجليزية؛ يجب ألا يستدعي التطبيق Worker 2.
6. كل Worker يفشل؛ يجب أن يرجع المحرك القائمة الجزئية أو الفارغة دون إيقاف الفيديو.
7. روابط متكررة بين الداخلي وWorker؛ يجب أن تظهر مرة واحدة فقط.
8. رابط HTTP أو رابط ببيانات اعتماد أو استجابة أكبر من الحد؛ يجب رفضه.
