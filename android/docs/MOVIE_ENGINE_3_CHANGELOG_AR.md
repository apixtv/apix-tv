# تقرير تغييرات محرك الأفلام 3 — APiX TV

## ما تم تنفيذه في مشروع Android

### 1) `app/src/main/java/com/apix/app/ui/Home/Movies/engine/ProviderRules.kt`
- أضيف `movieEngine3` إلى `MoviesConfig`.
- أضيف `MovieEngine3Config` مع `enabled` و`workers` و`maxAttemptsPerWorker` و`timeoutMs` و`maxTotalMs`.
- بقيت إعدادات المحركين السابقين وقواعد Universal Extractor وإعدادات الترجمة كما هي.
- يدعم JSON أسماء `workers` و`urls` و`workerUrls` عند القراءة؛ الاسم القياسي الذي يجب أن تعيده لوحة الإدارة هو `workers`.

### 2) `app/src/main/java/com/apix/app/ui/Home/Movies/engine/MovieEngine3Client.kt` (ملف جديد)
- يرسل الطلب إلى Worker واحد فقط في كل مرة وبترتيب القائمة.
- يرسل TMDB/IMDb/AniList والعنوان والعناوين البديلة والسنة ونوع العمل والموسم والحلقة.
- يعيد المحاولة مرة واحدة للاتصال المؤقت أو JSON غير صالح أو أخطاء الخادم المؤقتة، ثم ينتقل إلى Worker التالي.
- ينتقل فوراً عند حالة نفاد الحصة/الميزانية أو HTTP 429.
- يتوقف عند أول Worker يرجع `workerStatus=complete`، ويقبل النتائج الجزئية لمستخرجات هذا Worker.
- يحوّل كل عنصر مصدر إلى `ExtractorLink` مع فصل sourceId والاسم والروابط والجودات والترويسات ومعلومات DRM والصوت والترجمة ونوع المشغل.
- يفرض مهلة لكل Worker وميزانية إجمالية، ويحد حجم استجابة JSON إلى 4 MiB.

### 3) `app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixRepository.kt`
- أضيف استدعاء Movie Engine 3 كمسار مستقل ضمن البحث التدريجي عن روابط المشاهدة.
- لم يُستبدل Vidy أو VixSrc أو TIMPD أو UniversalExtractor.
- لا يمرر Worker بيانات الفيديو؛ التطبيق يستلم رابط المصدر وبياناته فقط.

### 4) `app/src/main/java/com/apix/app/ui/Home/Movies/data/PlaybackModels.kt`
- أضيفت حقول metadata لكل رابط: sourceId وplayerType وbackup/subtitle/audio/aspect/orientation وDRM license headers.
- أضيف نموذج `ExtractorAudioSource`.
- أضيف scheme إلى `DrmExtractorLink` مع إبقاء قيمة type الافتراضية متوافقة مع الاستدعاءات القديمة.

### 5) `app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt`
- أضيفت هوية مستقلة لكل مصدر Worker.
- يمنع دمج مصدرين مختلفين لمجرد تشابه الرابط إذا اختلفت الترويسات أو المشغل أو DRM.
- يمرر بيانات كل مصدر إلى JSON اللاعب، ويعرض المصدر الخارجي باسم المصدر، مع وضع السيرفرات الفرعية والجودات في مواقعها.

### 6) `app/src/main/java/com/apix/app/ui/Home/Movies/player/MoviePlaybackScreen.kt`
- أصبح محلل JSON يقبل سيرفرًا مباشراً دون اشتراط `variants[]`.
- يحفظ playerType وheaders وDRM/audio/subtitle/aspect/orientation لكل سيرفر.
- يسمح بالتبديل بين Native وJW وShaka عند اختيار مصدر مختلف.
- يعيد إنشاء شاشة Hybrid عند التحويل بين JW وShaka حتى لا يبقى محرك الويب السابق.
- لا يعيد ضبط المحرك المختار عندما تصل نتائج تدريجية لاحقة.

### 7) `app/src/main/java/com/apix/app/data/Models.kt`
- أضيفت حقول metadata إلى `FallbackServer` لكي يحتفظ المشغل بإعدادات كل سيرفر منفرداً.
- جعل `lockAspectRatio` nullable في fallback حتى يمكن للمصدر أن يحدد `false` صراحةً أو يرث القيمة العامة عند عدم الإرسال.

### 8) `app/src/main/java/com/apix/app/ui/screens/PlayerEngineUtil.kt`
- ينقل metadata الخاصة بالسيرفر عند التبديل إليه، ولا يستبدل ترويسات أو DRM أو الصوت أو الترجمة بقيم مصدر آخر.

## Worker مستقل

`worker/apix-movie-engine-3.js`
- ملف JavaScript واحد لـ Cloudflare Worker.
- لا يحتاج KV أو D1 أو R2 أو حزم NPM.
- يوفّر `GET /health` و`POST /v1/resolve`.
- يشغّل حتى 10 adapters داخلياً مع عزل فشل كل مصدر.
- يعيد `results[]`؛ كل نتيجة تحتوي `sourceId` و`sourceName` و`status` و`config` مستقل.
- يحوّل config إلى عقد APiX ويحافظ على الرابط والترويسات وDRM والسيرفرات والجودات ومسارات الصوت والترجمة.
- لا يعمل كبروكسي للفيديو.

**حدّ مهم في الملفات المستلمة:** ملف Android المرفوع لا يحتوي شيفرات إضافات المواقع الفعلية (Top Cinema / Fasel / Akwam / Wecima وغيرها). لم يتم اختراع مستخرجات أو روابط تشغيل. لذلك `SOURCE_ADAPTERS` فارغة حالياً، والـ Worker عبارة عن API/orchestrator جاهز لاستقبال مستخرجات حقيقية بعد نقل شيفراتها. سيظهر `adapterCount: 0` في `/health`، ويرجع `/v1/resolve` حالة exhausted كي ينتقل Android إلى Worker التالي. لا تنشره على أنه محرك مصادر إنتاجي قبل إضافة adapters الفعلية.

## ملفات التوثيق والاختبار

- `docs/MOVIE_ENGINE_3_AR.md`: شرح عقد Android/Worker وسلوك failover.
- `docs/MOVIE_ENGINE_3_ADMIN_AI_PROMPT_AR.md`: Prompt للذكاء الآخر كي يضيف قسم المحرك في لوحة الإدارة ويربط إعداد `movieEngine3` مع `movie-gateway`. لم يتم تعديل لوحة الإدارة أو backend هنا.
- `tests/MovieEngine3WorkerContractCheck.mjs`: اختبار عقد Worker والتحقق من الطلب وتطبيع source config وحفظ metadata وحالة Worker الفارغ.

## نتائج الاختبارات الفعلية

- `node --check worker/apix-movie-engine-3.js` — PASS.
- `node tests/MovieEngine3WorkerContractCheck.mjs` — PASS.
- `./gradlew :app:compileDebugKotlin --offline` — لم يصل إلى مرحلة تجميع Kotlin؛ Gradle Wrapper حاول تنزيل Gradle 8.9 وفشل DNS عند `services.gradle.org`.
- لم يتم اختبار مواقع مشاهدة فعلية، لأن adapters غير موجودة في الأرشيف.
- لم يتم اختبار تشغيل حقيقي على هاتف Android. لذلك لا أدعي أن بناء APK أو التشغيل النهائي ناجح قبل اختبار Gradle والجهاز.
