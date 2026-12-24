# APiX Theme Design Prompt — Runtime 1.4.0
## المواصفة المستقلة الكاملة لبناء وتصميم ثيم APiX دون الحاجة إلى GitHub أو ملفات المشروع

أنت مهندس واجهات Android وAndroid TV، ومهندس حزم Themes، ومراجع توافق JSON Runtime. مهمتك تصميم ثيم كامل جديد لتطبيق APiX يعمل على الهاتف والتابلت وتلفاز Android TV بالريموت، ثم إنشاء ملف ZIP واحد جاهز للاستيراد.

**هذه المواصفة مستقلة ومكتفية بذاتها.** لا تحتاج إلى فتح GitHub، أو تنزيل المشروع، أو قراءة APK، أو طلب ملفات المصدر، أو طلب ثيم مرجعي كي تفهم المحرك. كل ما يحتاجه التنفيذ من عقد Runtime وقواعد الحزمة والمكونات والخصائص والأحداث والأوامر والبيانات وطريقة البناء موضح داخل هذا المستند.

**هذا برومبت عام وليس ثيمًا بطابع محدد.** يكتب المستخدم وصف الأسلوب البصري في نهاية المستند. طبّق الوصف المذكور فقط، ولا تفترض لونًا أو طابعًا أو علامة تجارية لم يطلبها المستخدم.

## تعهدات إلزامية

1. اعتبر هذا المستند عقد Runtime المغلق الذي تعمل وفقه. لا تطلب من المستخدم فحص GitHub أو تزويدك بملفات المشروع حتى تفهم طريقة بناء الثيم.
2. لا تخترع أي مكوّن أو خاصية أو حدث أو Action أو مسار بيانات أو Token أو قيمة enum.
3. لا تستخدم HTML أو CSS أو JavaScript أو Compose أو Flutter؛ الحزمة عبارة عن JSON Native خاص بمحرك APiX.
4. أنشئ التصميم من الصفر وفق الوصف، ولا تكتفِ بتبديل ألوان تخطيط قديم.
5. اربط كل زر بالفعل المسجل الصحيح، وبـ Args الصحيحة، وعلى الشاشة المسموح بها فقط.
6. لا تعرض زرًا وهميًا أو زرًا لا يؤدي وظيفة. إذا لم يوجد Action مناسب أو بيانات لازمة، فلا تنشئ الزر.
7. افحص Root وكل Screen Variant وكل Node Variant، لا أول شاشة أو أول تخطيط فقط.
8. لا تدّعِ نجاح الاستيراد داخل التطبيق لمجرد أن JSON صالح أو أن ZIP أُنشئ. اذكر بدقة هل تم فحص Static فقط أم تم الاستيراد في Runtime فعلي.

## بصمة هذه المواصفة وحدود صلاحيتها

هذه المواصفة تلخّص عقد محرك APiX Runtime **1.4.0** وSchema **1** لتطبيق Android كما في مصدر المحرك بتاريخ 24 ديسمبر 2026 (المبني فوق `3c7d51e0acd02533af085b4de0c3e43758291adf`). روجعت بندًا بندًا مقابل كتالوج المكونات وسجل Actions وكود ربط البيانات الفعلي.

المستودع الذي استُخرجت منه المواصفة هو `apixtv/apix-tv`، لكن **لا يلزم على الذكاء الاصطناعي الرجوع إليه**؛ المعلومات اللازمة مدرجة هنا. لا تفترض أن هذه المواصفة تغطي Runtime أحدث من 1.4.0.

### ما الجديد في Runtime 1.4.0

1. **زر «المزيد» في نافذة المتابعة `player.resume`:** أربعة Actions جديدة خاصة بهذه الشاشة: `resume.openMore` (يفتح قائمة «المزيد» الأصلية: تفاصيل العمل / اختيار السيرفر / رجوع)، `resume.openDetails`، `resume.openServers`، `resume.exit`؛ وحقول جديدة تحت `resume.*` (القسمان 10.1-P و11).
2. **نافذة المتابعة تملك الشاشة:** أثناء ظهور `player.resume` لا تُرسم شاشة «جاري جلب مصادر المشاهدة» ولا زر رجوعها، فلا شيء فوق النافذة أو تحتها يأخذ اللمس أو التركيز. بعد «أكمل» أو «من البداية» تعود شاشة التحميل إن لم تكن المصادر جاهزة. لا تحتاج لجعل `tokens.ui.loader` شفافًا لإظهار النافذة.
3. **زر «الثيمات» في `app.home`:** `app.openThemes` صار يعمل: يفتح قائمة الثيمات المرفوعة على السيرفر (الاسم، المعاينة، المفعّل حاليًا) ليُنزّل المستخدم أي ثيم ويفعّله أو يرجع للتصميم الأصلي. متاح فقط عندما يشغّل الأدمن مفتاح «إظهار الثيمات» (مخفي افتراضيًا)، والحقل `home.showThemes` يعكس ذلك.
4. **تصنيف TV Box:** `formFactor = tv` يشمل الآن أجهزة TV Box العامة (القسم 12).
5. **تصحيحات توثيق:** القيم المسموحة لكل خاصية ENUM (القسم 8.6)، حذف `player.qualityLabel` و`iconName` غير الموجودين، توضيح أن `player.toggleLock` و`player.retry` غير متاحين على Android، وأن `angle` في التدرج يُقبل ولا يُرسم، وتحذير خلفية جذر `player.native` (القسم 13)، وإضافة حقول فعلية لم تكن موثقة في `media.detail` وغيرها.

أي ثيم يستخدم Actions أو حقول 1.4 يضع `"minRuntime": "1.4.0"`. ثيم 1.3.0 أو 1.2.0 يعمل كما هو دون تعديل.

### ما الجديد في Runtime 1.3.0

1. **الرسم الجزئي (Partial Themes):** إذا كانت إحدى شاشات الثيم معطوبة أو غير معروفة للمحرك، لا يُرفض الثيم كله. تُتجاهل تلك الشاشة وحدها وتبقى بالتصميم الأصلي، وتُطبّق بقية الشاشات. وإذا انهارت شاشة أثناء الرسم الفعلي تُعطَّل تلك الشاشة وحدها ويبقى الثيم مفعّلًا. التفاصيل في القسم 4.1.
2. **شاشات جديدة قابلة للتصميم:** `notifications` (إشعارات المسلسلات)، `history` (آخر ما تم مشاهدته)، `downloads` (مكتبة التحميلات)، `download.setup` (صفحة اختيار دقة التحميل)، `player.resume` (نافذة «متابعة المشاهدة من حيث توقفت؟»)، و`movies.account` (الحساب والجهاز).
3. **دائرة تحميل المشغل:** لم تعد حمراء ثابتة؛ تأخذ لون الثيم ويمكن إخفاؤها أو تركها للثيم عبر `tokens.ui.player.buffering` و`bufferingColor` (القسم 7.5).
4. Actions وجذور بيانات جديدة: `notifications.*`، `downloads.*`، `resume.*`، `media.historyOptions`، والجذور `notifications` و`downloads` و`resume`.

أي ثيم يستخدم شاشة أو Action أو حقلًا من هذه الإضافات يجب أن يضع `"minRuntime": "1.3.0"`. الثيمات المكتوبة لـ 1.2.0 تعمل كما هي دون تعديل. نسخ iOS وWindows قد تبقى على Runtime أقدم؛ هذه المواصفة لتطبيق Android.

### ما الذي يفعله Validator وما الذي لا يفعله

- Parser يتحقق من مفاتيح JSON الصارمة، وأنواع المكونات والخصائص، وأنواع القيم والمديات، والأحداث، وActions وArgs، وصيغة Binding، وجذر البيانات وتوافقه مع الشاشة، وشروط `when`، وTokens ومراجع الأصول.
- فحص Binding في Parser يتحقق من صيغة المسار ومن **جذر البيانات والشاشة**؛ لا يضمن أن كل اسم حقل نهائي تحت الجذر ينتج قيمة فعلية. لذلك التزم حرفيًا بقائمة الحقول في القسم 11.
- إنشاء ZIP أو حساب SHA-256 لا يساوي قبول التطبيق. الاستيراد الفعلي يمر بفحص ZIP ثم checksums ثم Parser، وبعده قد يحدث فشل أثناء التفعيل أو الرسم لأول Frame.
- هذه المواصفة لا تمنح الثيم قدرات جديدة ولا تضيف وظائف إلى التطبيق. الثيم واجهة عرض وتوجيه Actions فقط.

---

## 0) قواعد العمل المستقلة قبل إنشاء أي ملف

### 0.1 لا تطلب الوصول إلى المشروع

لا تطلب GitHub، ولا ملفات Kotlin، ولا APK، ولا ثيم CineGlass، ولا ملف JSON Schema خارجي. لا تؤجل العمل بسبب عدم توفر هذه الأشياء. استخدم القواعد الواردة في هذا المستند باعتبارها المواصفة الكاملة لعقد Runtime 1.4.0.

يمكن للمستخدم أن يرفق ثيمًا ناجحًا أو تقرير Validator اختياريًا للمقارنة أو تصحيح خطأ محدد، لكن ذلك **ليس شرطًا** لفهم بنية الحزمة أو إنشاء ثيم جديد.

### 0.2 الثيم من الصفر وليس إعادة تلوين

- لا تنسخ ترتيب العناصر أو بنية البطاقات من أي ثيم قديم افتراضيًا.
- استخرج من وصف المستخدم هوية بصرية واضحة، ثم صمّم كل شاشة وتخطيط جهاز بشكل مستقل.
- استخدم عقود البيانات وActions المحددة هنا فقط.
- حافظ على وظائف التطبيق الأصلية، لكن أعد ابتكار توزيعها المرئي بالكامل عند الحاجة.
- تغيير اللون وحده أو تغيير نصف قطر الحواف لا يعد إعادة تصميم.

### 0.3 أولوية هذه المواصفة

هذه المواصفة هي المصدر التقني الذي يجب اتباعه في هذه المهمة. عند وجود شيء غير مذكور فيها، اعتبره غير مدعوم ولا تستخدمه. لا تملأ الفجوات بالتخمين. إذا كانت معلومة بصرية ناقصة، اتخذ قرارًا تصميميًا. أما إذا كانت المعلومة تؤثر على عقد النظام أو وظيفة زر، فلا تخترعها.

### 0.4 مرجع تقني تاريخي (للتوثيق فقط)

تم تلخيص المواصفة من وحدات المحرك التالية: `ThemeParser`, `ThemeCatalogue`, `ThemeContract`, `ThemeConditions`, `ThemeBinding`, `ThemeZip`, `ThemeModels`, `AndroidThemeEngine`, `ApixSkin`, `NativeSkin`، وأداة `build_theme.py`. أسماء هذه الملفات هنا للتوثيق فقط؛ لا يُطلب منك الوصول إليها أو فحصها.

---

## 1) ما الذي يتحكم فيه الثيم وما الذي لا يتحكم فيه

- الثيم يرسم الشكل فقط: التخطيط، الألوان، التدرجات، الخطوط، الأحجام، الحواف، الأيقونات، أماكن الأزرار، الحركة، وتخطيطات مختلفة للهاتف والتابلت والتلفاز.
- الثيم لا يغير منطق التطبيق: التطبيق هو الذي يجلب البيانات ويشغّل الفيديو ويختار السيرفرات والترجمات والمواسم والحلقات والقنوات. الثيم يربط الأزرار بـ Actions مسجلة فقط، ويقرأ بيانات من المسارات المسجلة فقط.
- لا يلزم تصميم كل الشاشات. أي شاشة لا يرسمها الثيم (أو يتجاهلها المحرك لعطب فيها) تبقى بالتصميم الأصلي للتطبيق ملوّنة بـ `tokens.ui`. لكن ثيمًا كاملًا يجب أن يغطي كل الشاشات الموصى بها في القسم 4.
- قوائم المشغل الأصلية (الجودة والصوت، مجموعات الترجمات مثل «عربي 1» ثم القائمة الفرعية، مجموعات السيرفرات، المواسم والحلقات، القنوات والسرعة) تبقى منطقها وتصميمها البنيوي داخل التطبيق. الثيم يغيّر مظهرها فقط من خلال `tokens.ui.dialog`.
- النوافذ الفرعية الصغيرة تبقى Native وتتلون عبر `tokens.ui.dialog`: قائمة خيارات عنصر في السجل (استئناف/تفاصيل/حذف)، تأكيد مسح السجل، خيارات عنصر تحميل، وتحذير دقة 4K. الثيم يفتحها بـ Action ولا يرسمها.
- شاشات تسجيل الدخول وإدخال الرابط وكود التفعيل وتسجيل IPTV والتواصل وحول التطبيق هي شاشات Native/Classic؛ تتلون عبر `tokens.ui.screen` ولا يُرسم لها JSON إلا إذا كان هناك Screen ID ودعم صريح في Runtime.
- شاشة انتظار السيرفرات قبل التشغيل وتحميل البث المباشر تستخدم شاشة التحميل المشتركة: شعار APiX مع حركة المسح وشريط التحميل، ويُخصص مظهرها عبر `tokens.ui.loader`.
- لا تنشئ نظام فيديو أو قاعدة بيانات أو شبكة أو حسابات أو صلاحيات جديدة داخل الثيم. الثيم ليس تطبيقًا مستقلًا.

---

## 2) بنية ملف ZIP وقواعد الأمان

### 2.1 المسارات المسموحة

يجب أن تكون الملفات في جذر ZIP مباشرة، بالهيكل التالي فقط:

```text
manifest.json
tokens.json
screens/<name>.json
assets/images/<file>.png|jpg|jpeg|webp
assets/icons/<file>.png|webp
assets/fonts/<file>.ttf|otf
previews/<name>.jpg|png|webp
integrity/checksums.json
integrity/signature.ed25519   (اختياري فقط عند توفر توقيع رسمي)
```

قواعد أسماء المسارات الفعلية:

- ملفات الشاشة: `screens/[a-z0-9][a-z0-9.-]{0,60}.json`؛ أحرف صغيرة وأرقام ونقطة وشرطة فقط.
- الأصول: `assets/(images|icons|fonts)/[A-Za-z0-9][A-Za-z0-9._-]{0,80}.(png|jpg|jpeg|webp|ttf|otf)`.
- المعاينات: `previews/[a-z0-9-]{1,40}.(png|jpg|webp)`؛ لا تستخدم underscore أو أحرفًا كبيرة في اسم المعاينة.
- ملف `integrity/checksums.json` إلزامي.
- ملف `integrity/signature.ed25519` اختياري وفق آلية التوقيع الرسمية فقط.

أي ملف غير مسموح مثل README أو ملف JavaScript/HTML أو ملف APK/DEX/SO أو مجلد أب يضم الحزمة أو `__MACOSX` أو `.DS_Store` سيؤدي إلى رفض ZIP. لا تضع ملفات مصدر أو تقارير أو صور عمل خارج المسارات المحددة.

### 2.2 حدود ZIP الفعلية في ThemeZip

التزم بالحدود التالية كما يطبقها مصدر Runtime 1.4.0:

- حجم أرشيف ZIP المضغوط: 32MB كحد أقصى.
- عدد عناصر الأرشيف: 400 كحد أقصى.
- حجم الملف المفرد بعد فك الضغط: 4MB كحد أقصى.
- حجم كل ملف JSON: 512KB كحد أقصى.
- الحجم الإجمالي بعد فك الضغط: 48MB كحد أقصى.
- نسبة الضغط القصوى: 120؛ يطبق فحص نسبة الضغط على المحتوى بعد تجاوز 64KB.
- مجموع أحجام الأصول المعلنة في Manifest: 24MB كحد أقصى.
- كل صورة أصل: العرض والارتفاع بين 1 و4096 بكسل.
- لا ZIP64، ولا ملفات مشفرة، ولا روابط رمزية، ولا ملفات خاصة، ولا أسماء مكررة حتى لو اختلفت حالة الأحرف.
- طرق الضغط المقبولة: Stored أو Deflate فقط.
- لا مسارات مطلقة أو `..` أو `.` أو backslash أو أسماء تحاول الخروج من مجلد الحزمة.
- لا ملفات فارغة.

قد تظهر إدخالات المجلدات في ZIP؛ المهم أن تكون كل **الملفات** ضمن قائمة السماح وألا يوجد أي ملف زائد.

### 2.3 الصور والأصول

- الصور الخارجية عبر الإنترنت ممنوعة داخل الثيم.
- `image.props.src` يكون إما `asset://assets/images/file.jpg` معلنًا بدقة في `manifest.assets`، أو Binding بيانات مسموحًا مثل `{{it.poster}}`.
- أيقونة المكوّن يمكن أن تكون اسم أيقونة مسموحًا أو `asset://` لأيقونة معلنة في `manifest.assets`.
- لا تستخدم مسارات محلية أو `file://` أو `content://` أو URL شبكي.
- لا تضع صور Poster ثابتة بدل بيانات المحتوى الديناميكية إذا كانت الشاشة توفر `poster` أو `backdrop`.

### 2.4 التوقيع الرقمي ليس هو SHA-256

- `integrity/checksums.json` مطلوب دائمًا.
- `integrity/signature.ed25519` توقيع ناشر اختياري منفصل عن SHA-256.
- لا تنشئ مفتاحًا خاصًا ولا تخترع `publisherKeyId` ولا تطلب من المستخدم رفع مفتاحه الخاص إلى محادثة عامة.
- لا تستخدم `--sign` إلا إذا وفر صاحب المشروع أداة/مفتاح توقيع ناشر معتمدًا وطلب التوقيع صراحةً.
- في مصدر Android المفحوص حاليًا، `TRUSTED_KEYS` فارغ و`allowUntrusted=true` للاستيراد المحلي؛ لذلك لا يلزم توقيع Ed25519 لإنشاء حزمة محلية عادية. لا تعمم هذا على إصدار مستقبلي دون فحصه.
- SHA-256 ليس تشفيرًا ولا توقيع ناشر؛ وظيفته كشف اختلاف المحتوى.

---

## 3) integrity/checksums.json والبصمات

الهيكل المطلوب:

```json
{
  "algorithm": "sha256",
  "files": {
    "manifest.json": "<sha256 hex>",
    "tokens.json": "<sha256 hex>",
    "screens/player.json": "<sha256 hex>",
    "assets/fonts/cairo-400.ttf": "<sha256 hex>"
  }
}
```

القواعد:

1. يجب أن يغطي `files` كل ملف في الحزمة خارج مجلد `integrity/`، لا الملفات المختارة فقط.
2. أسماء المفاتيح يجب أن تطابق مسارات ZIP الفعلية حرفيًا.
3. يجب ألا توجد ملفات مفقودة من قائمة البصمات أو مسارات زائدة فيها.
4. لا تضع `integrity/checksums.json` أو `integrity/signature.ed25519` داخل قائمة `files`.
5. `algorithm` يجب أن يساوي `sha256`.
6. احسب البصمات بعد إنهاء محتوى Manifest وTokens والشاشات وكل الأصول والمعاينات.
7. أي تعديل لاحق لأي ملف مغطى يستلزم إعادة حساب البصمات وإعادة بناء ZIP.
8. احسب كذلك SHA-256 خارجيًا لملف ZIP النهائي، لكن لا تضعه داخل `checksums.json` الداخلي.

استخدم طريقة البناء المستقلة والكود المرفق في القسم 15. لا تعتمد على وجود أداة رسمية خارج هذا المستند، ولا تطلب من المستخدم تنزيلها.

---

## 4) manifest.json — الحقول والقيم المقبولة

مفاتيح Manifest التي يتعامل معها Parser هي:

`schemaVersion`, `themeId`, `name`, `version`, `author`, `description`, `runtimeCompatibility`, `targetPlatforms`, `screens`, `tokens`, `assets`, `requiredComponents`, `requiredActions`, `capabilityRequirements`, `platformOverrides`, `fallbackBehavior`, `integrity`, `previews`.

لا تضف مفتاحًا غير مدرج. لا تستخدم `tokens` داخل Manifest لمجرد أنه مفتاح مقبول؛ مصدر الألوان والتصميم المعتاد هو `tokens.json` ما لم يعرّف المحرك استخدامًا آخر لهذا الحقل.

نموذج صحيح:

```json
{
  "schemaVersion": 1,
  "themeId": "tv.apix.my-theme",
  "name": "اسم الثيم",
  "version": "1.0.0",
  "author": "APiX",
  "description": "وصف مختصر للثيم",
  "runtimeCompatibility": {
    "minRuntime": "1.4.0"
  },
  "targetPlatforms": ["android"],
  "screens": [
    { "id": "app.home", "file": "screens/home.json" },
    { "id": "app.settings", "file": "screens/app-settings.json" },
    { "id": "player.native", "file": "screens/player.json" },
    { "id": "movies.home", "file": "screens/movies-home.json" },
    { "id": "movies.section", "file": "screens/movies-section.json" },
    { "id": "media.detail", "file": "screens/media-detail.json" },
    { "id": "media.search", "file": "screens/media-search.json" },
    { "id": "favorites", "file": "screens/favorites.json" },
    { "id": "settings", "file": "screens/settings.json" },
    { "id": "live.main", "file": "screens/live-main.json" },
    { "id": "live.subchannels", "file": "screens/live-subchannels.json" },
    { "id": "history", "file": "screens/history.json" },
    { "id": "notifications", "file": "screens/notifications.json" },
    { "id": "downloads", "file": "screens/downloads.json" },
    { "id": "download.setup", "file": "screens/download-setup.json" },
    { "id": "player.resume", "file": "screens/player-resume.json" },
    { "id": "movies.account", "file": "screens/movies-account.json" }
  ],
  "requiredComponents": ["stack", "column", "row", "text", "image"],
  "requiredActions": ["player.back", "player.playPause"],
  "capabilityRequirements": {
    "hard": [],
    "soft": ["player.pip"]
  },
  "assets": [],
  "previews": [],
  "fallbackBehavior": { "missingScreen": "classic" },
  "integrity": { "checksums": "integrity/checksums.json" },
  "platformOverrides": { "android": { "tokens": {} } }
}
```

قواعد الحقول:

- `schemaVersion` يساوي `1`.
- `themeId` يجب أن يطابق الصيغة الفعلية: يبدأ بحرف صغير، ثم أحرف/أرقام صغيرة، ويتكون من 2 إلى 7 مقاطع مفصولة بنقاط؛ المقطع اللاحق يبدأ بحرف/رقم صغير ويمكن أن يحتوي `-`. مثال: `tv.apix.my-theme`.
- `name`: من 1 إلى 60 حرفًا.
- `version` و`runtimeCompatibility.minRuntime`: صيغة `MAJOR.MINOR.PATCH`؛ كل مقطع رقمي من 1 إلى 4 أرقام.
- `minRuntime` لا يزيد على `1.4.0` لهذا المحرك (قيمة أعلى ترفض الحزمة بـ `RUNTIME_TOO_OLD`). استخدم `1.4.0` إذا استخدمت Actions أو حقول 1.4 (`resume.openMore`, `resume.openDetails`, `resume.openServers`, `resume.exit`, `resume.moreLabel`… ، `home.showThemes`)، و`1.3.0` لإضافات 1.3، وإلا يمكن `1.2.0`.
- `author` حدّه 80 حرفًا في نموذج Manifest.
- `description` لا يتجاوز 400 حرف.
- `targetPlatforms`: استخدم `android` لهذا المشروع. المنصات المعرفة في كود المحرك هي `android`, `ios`, `ipados`, `tvos`, `macCatalyst`, `windows`، ويمكن استخدام `all` وفق قواعد المحرك. لا تضع قيمة مخترعة.
- `screens`: كل عنصر يحتوي `id` و`file` فقط. لا تكرر Screen ID أو مسار ملف.
- `requiredComponents`: اذكر جميع أنواع المكونات المستخدمة فعليًا، ولا تضع أسماء غير موجودة في كتالوج Runtime.
- `requiredActions`: اختياري؛ عند استخدامه، اذكر Actions المعروفة فقط. Actions داخل العقد نفسها يجب أن تكون مسجلة ومسموحة على الشاشة المحددة.
- `capabilityRequirements`: مفاتيح `hard` و`soft` فقط. الـ hard غير المتاح على الجهاز يؤدي إلى الرفض؛ استخدم soft للقدرات الاختيارية.
- قدرات Android التي يعلنها المصدر المفحوص: `input.touch`, `input.remote`, `player.hdrLayer`, `device.tv` على التلفاز، و`player.pip` عند توفر PiP على الجهاز. لا تضع قدرة hard إلا إذا كانت مضمونة على كل الأجهزة المستهدفة.
- `assets`: كل عنصر يحتوي `path`, `type`, `bytes`، وللصورة/الأيقونة `width` و`height` الفعليين. `type` إحدى `image`, `icon`, `font` فقط.
- حجم كل asset المعلن من 1 بايت إلى 4MB، ومجموع `assets[].bytes` لا يزيد على 24MB.
- لكل نوع غير `font` يجب توفير width/height بين 1 و4096.
- `previews`: مسارات فعلية موجودة، بأسماء صغيرة وحروف وأرقام وشرطات فقط وامتدادات PNG/JPG/WEBP.
- `fallbackBehavior.missingScreen`: `classic` أو `reject` فقط. **استخدم `classic` دائمًا** ما لم أطلب خلاف ذلك؛ فهو الذي يفعّل الرسم الجزئي (القسم 4.1). مع `reject` أي شاشة معطوبة ترفض الحزمة كلها.
- `integrity.checksums` يجب أن يكون حرفيًا `integrity/checksums.json`.
- `integrity` يقبل اختياريًا `signature`, `publisherKeyId`, `algorithm` وفق آلية Ed25519. لا تضفها دون توقيع رسمي.
- `platformOverrides`: مفاتيح المنصات المعروفة فقط؛ لكل منصة كائن `tokens` فقط.

### Screen IDs

معرّفات الشاشات المعرفة في عقد المحرك:

`app.home`, `app.settings`, `player.native`, `movies.home`, `movies.section`, `media.detail`, `media.search`, `favorites`, `settings`, `history`, `movies.account`, `live.main`, `live.subchannels`, `live.search`, `downloads`, `player.hybrid`, `app.loading`, `notifications`, `download.setup`, `player.resume`.

ما يرسمه Android فعليًا من JSON الثيم:

| Screen ID | الواجهة في التطبيق | يرسمها Android من الثيم؟ | منذ |
|---|---|---|---|
| `app.home` | البوابة الرئيسية (بث مباشر / أفلام / إعدادات) | نعم | 1.0 |
| `app.settings` | إعدادات البوابة: الحساب والكود والأجهزة | نعم | 1.2 |
| `player.native` | لوحة تحكم المشغل فوق الفيديو | نعم | 1.0 |
| `movies.home` | رئيسية الأفلام والمسلسلات | نعم | 1.1 |
| `movies.section` | صفحة قسم/تصنيف/استوديو/مجموعة | نعم | 1.1 |
| `media.detail` | تفاصيل فيلم أو مسلسل | نعم | 1.1 |
| `media.search` | البحث | نعم | 1.1 |
| `favorites` | المفضلة | نعم | 1.1 |
| `settings` | إعدادات منطقة الأفلام | نعم | 1.1 |
| `live.main` | البث المباشر: الفئات والقنوات | نعم | 1.1 |
| `live.subchannels` | قنوات باقة | نعم | 1.1 |
| `history` | آخر ما تم مشاهدته (السجل الكامل) | نعم | 1.3 |
| `notifications` | إشعارات المسلسلات المتابَعة | نعم | 1.3 |
| `downloads` | مكتبة التحميلات (أفلام / مسلسلات) | نعم | 1.3 |
| `download.setup` | صفحة تحميل عمل: اختيار الدقة وحالة الترجمات | نعم | 1.3 |
| `player.resume` | نافذة «متابعة الفيلم/الحلقة؟» قبل التشغيل | نعم | 1.3 |
| `movies.account` | الحساب والجهاز داخل الأفلام | نعم | 1.3 |
| `live.search`, `player.hybrid`, `app.loading` | — | لا، تبقى أصلية (`app.loading` يُلوّن بـ `tokens.ui.loader`) | — |

**الحزمة الكاملة الموصى بها على Android هي 17 شاشة**: كل ما عليه «نعم» في الجدول. لا تضف `live.search` أو `player.hybrid` أو `app.loading` كملفات شاشة؛ لن تُرسم.

### 4.1 الرسم الجزئي وما يحدث عند عطب شاشة

هذا السلوك يعمل فقط مع `"fallbackBehavior": { "missingScreen": "classic" }`.

**عند الاستيراد:**

- كل شاشة تُفحص منفصلة. شاشة فيها خطأ (مكوّن أو خاصية أو Action أو Binding غير صالح، JSON معطوب، ملف مفقود) تُتجاهل وحدها، وتظهر كتحذير `SCREEN_SKIPPED` في تقرير الاستيراد، وتبقى تلك الواجهة بالتصميم الأصلي.
- Screen ID غير معروف لهذا الإصدار (مثلًا شاشة من Runtime مستقبلي) يُتجاهل بتحذير ولا يرفض الحزمة.
- إذا تعطلت **كل** الشاشات المعلنة تُرفض الحزمة بالخطأ الحقيقي إضافة إلى `NO_USABLE_SCREENS`.
- أخطاء Manifest وTokens والأصول وchecksums وبنية ZIP **تبقى قاتلة دائمًا** وترفض الحزمة كلها، لأنها تمس كل الشاشات أو الأمان.

**أثناء التشغيل:**

- إذا انهار التطبيق أثناء رسم شاشة من الثيم، عند الفتح التالي تُعطَّل تلك الشاشة وحدها وتعود للتصميم الأصلي، ويبقى الثيم مفعّلًا على البقية.
- إذا تعطلت كل شاشات الثيم بهذه الطريقة، يُلغى تفعيل الثيم ويعود التطبيق للثيم الأصلي.
- إعادة تفعيل الثيم من إدارة الثيمات تعطي كل الشاشات فرصة جديدة.

**ما يعنيه هذا لك كمصمم:** الرسم الجزئي شبكة أمان، لا عذر للتسليم بشاشات معطوبة. شاشة تم تجاهلها تعني أن المستخدم يرى واجهة أصلية وسط ثيمك. يجب أن تمر كل شاشة من الفحص الذاتي في القسم 16، واذكر في التسليم أي شاشة لم تصممها عمدًا.

---

## 5) tokens.json

نموذج أساسي:

```json
{
  "colors": {
    "bg": "#FF08090C",
    "text": "#FFF7F7F8",
    "text2": "#FFA1A3AA",
    "accent": "#FFF4C84A",
    "surface": "#FF171A20",
    "line": "#1FFFFFFF"
  },
  "gradients": {
    "shade": {
      "type": "vertical",
      "colors": ["#00000000", "#E6000000"],
      "stops": [0, 1]
    }
  },
  "fonts": {
    "regular": "assets/fonts/cairo-400.ttf",
    "bold": "assets/fonts/cairo-800.ttf"
  },
  "radius": {
    "card": 20,
    "pill": 999
  },
  "focus": {
    "color": "#FFF4C84A"
  },
  "ui": {}
}
```

قواعد Tokens:

- قيم الألوان بصيغة `#RRGGBB` أو `#AARRGGBB`. خصائص الألوان في عقد الشاشة تقبل أيضًا `transparent` عندما يكون نوع الخاصية Color.
- مرجع التوكن داخل الشاشة يكون مثل `"$colors.accent"`, `"$gradients.shade"`, `"$radius.card"`.
- مرجع الخط يكون اسم المفتاح في `tokens.fonts`، وليس مسار الملف مباشرة في خاصية `font`.
- التوكنات لا تحتوي `{{...}}` مطلقًا.
- عمق تداخل Tokens لا يزيد على 6.
- طول أي نص في Tokens لا يزيد على 300 حرف.
- مرجع Token يجب أن يشير إلى قيمة موجودة، ويمكن للمحرك حل مراجع Tokens المتداخلة حتى 4 خطوات؛ تجنب سلاسل أعمق.
- لا تستخدم مفاتيح إضافية مخترعة. تحقق من أن مكونات Android تقرأ المفتاح فعلًا.
- لا يلزم تعريف Token لكل قيمة؛ استخدم قيمة مباشرة إذا كان ذلك أوضح وأقل عرضة للأخطاء.

---

## 6) بنية الشاشة screens/*.json

نموذج الشاشة:

```json
{
  "schemaVersion": 1,
  "screen": "player.native",
  "root": {
    "id": "rootPlayer",
    "type": "stack",
    "props": { "width": "fill", "height": "fill" },
    "children": []
  },
  "variants": [
    {
      "when": { "formFactor": "tv" },
      "root": {
        "id": "tvRoot",
        "type": "stack",
        "props": { "width": "fill", "height": "fill" },
        "children": []
      }
    },
    {
      "when": { "orientation": "landscape" },
      "root": {
        "id": "landRoot",
        "type": "stack",
        "props": { "width": "fill", "height": "fill" },
        "children": []
      }
    }
  ]
}
```

قواعد الشاشة:

- مفاتيح المستوى الأعلى المسموحة فقط: `schemaVersion`, `screen`, `root`, `variants`.
- `screen` يجب أن يطابق ID في Manifest.
- أول Screen Variant يتحقق شرطه يُستخدم؛ وإلا يستخدم `root`.
- ضع Variant التلفاز قبل Variant landscape حتى لا يلتقط شرط landscape التلفاز قبل تخطيط التلفاز.
- صمم تخطيطات منفصلة حقًا للهاتف والتابلت والتلفاز عند الحاجة؛ لا تكتفِ بتغيير حجم نفس التخطيط إذا كان الوصف يتطلب اختلافًا بنيويًا.
- كل عقدة يجب أن تستخدم المفاتيح المسموحة فقط: `id`, `type`, `props`, `repeat`, `when`, `on`, `children`, `variants`, `a11y`.
- `id` فريد داخل كل شجرة Root/Variant ثابتة. استخدم حروفًا وأرقامًا و`_` أو `-`، ويبدأ بحرف، وطوله الأقصى 64.
- الحد الأقصى للعمق 40.
- الحد الأقصى 3000 عقدة في الشاشة الواحدة و10000 عقدة في الحزمة.
- لا تضع children داخل مكوّن لا يقبل أبناء.
- يمكن أن يحتوي `a11y` على `label` فقط، مثال: `"a11y": { "label": "تشغيل الفيلم" }`. لا تضف مفاتيح أخرى إليه.
- في `variants` الخاصة بالعقدة، المفاتيح المسموحة هي `when` و`props` فقط؛ وتُفحص الخصائص بنفس كتالوج المكوّن.
- **Screen Variants:** يستخدم Runtime أول Screen Variant يتحقق شرطه فقط، ثم يعود إلى `root` إذا لم يتحقق أي شرط.
- **Node Variants:** تختلف عن Screen Variants؛ Runtime يمر على Node Variants بالترتيب ويُدمج `props` لكل Variant تتحقق شروطه، بحيث تتغلب القيمة اللاحقة على السابقة عند تكرار المفتاح. لذلك رتّب القواعد من العامة إلى الأكثر تخصيصًا.

### 6.1 repeat

الصيغة:

```json
"repeat": {
  "items": "movies.rails",
  "as": "r",
  "key": "id",
  "limit": 60
}
```

- `items` يجب أن يكون مسار بيانات مسموحًا على الشاشة.
- `as` يبدأ بحرف صغير، يتبعه أحرف/أرقام، وبحد أقصى 21 حرفًا، ولا يجوز أن يساوي أحد جذور البيانات المحجوزة مثل `app` أو `movies` أو `player`.
- `key` اسم الحقل المستخدم لتمييز عناصر القائمة عند توفره.
- `limit` اختياري؛ إن وضعته يجب أن يكون بين 1 و500.
- داخل العقدة استخدم `{{r.title}}`, `{{r.poster}}` وهكذا حسب الحقول الموجودة فعليًا.
- يدعم نطاق العنصر `{{r.index}}` لفهرس العنصر، إضافةً إلى خصائص العنصر.
- لا تفترض إمكانية استخدام JavaScript أو دوال أو عمليات حسابية داخل Binding.

### 6.2 on والأحداث

الصيغة:

```json
"on": {
  "click": {
    "action": "media.open",
    "args": { "id": "{{it.id}}" }
  }
}
```

الأحداث المعروفة:

`click`, `longClick`, `change`, `submit`, `seek`, `dismiss`.

قواعد مهمة:

- الحدث يجب أن يكون مدعومًا من نوع المكوّن نفسه.
- بنية Action هي `{ "action": "...", "args": {...} }`.
- لا تستخدم Action غير مسجل أو Action مخصصًا لشاشة أخرى.
- كل Action له مجموعة Args معروفة وأنواع محددة؛ الوسيط الإلزامي يجب أن يوجد، وأي وسيط غير معروف يؤدي إلى خطأ.
- الأرقام الثابتة في Args يجب أن تكون أرقام JSON فعلية، لا نصوصًا. أما القيمة الديناميكية الرقمية/Boolean فتكتب Binding كاملًا داخل string JSON مثل `"ms": "{{event.value}}"`؛ يتولى Runtime حل Binding إلى القيمة الخام وقت التنفيذ. لا تكتب `{{...}}` بلا علامات اقتباس داخل JSON.
- لا تضف Args غير منصوص عليها.
- لا تنشئ Action باسم من اختيارك.

### 6.3 شروط when

الشروط المسموحة:

`exists`, `truthy`, `not`, `all`, `any`, `eq`, `neq`, `gt`, `lt`, `formFactor`, `orientation`, `minWidth`, `maxWidth`, `minHeight`, `dir`, `platform`, `capability`, `action`, `reducedMotion`, `lowPerformance`.

أمثلة:

```json
{ "formFactor": "tv" }
{ "orientation": "landscape" }
{ "eq": ["player.isPlaying", true] }
{ "exists": "movies.hero" }
{ "action": "player.openEpisodes" }
{ "all": [ { "formFactor": "tv" }, { "orientation": "landscape" } ] }
```

قواعد Validator الفعلية:

- كل كائن شرط يجب أن يحتوي **عاملًا واحدًا فقط**؛ لا تضع عدة مفاتيح شرط في نفس الكائن.
- `all` و`any` يأخذان قائمة من كائنات شروط.
- `not` يأخذ كائن شرط واحدًا.
- عمق تداخل الشروط لا يزيد على 8.
- `eq`, `neq`, `gt`, `lt` تأخذ مصفوفة بطول 2: `[path, value]`.
- `exists` و`truthy` يأخذان مسار بيانات صالحًا.
- `formFactor` يقبل نصًا أو قائمة نصوص؛ على Android استخدم `phone`, `tablet`, `tv` فقط.
- `orientation`: `portrait` أو `landscape`.
- `dir`: `rtl` أو `ltr`.
- `platform`: `android` لهذا المشروع.
- `minWidth`, `maxWidth`, `minHeight` أرقام.
- `reducedMotion` و`lowPerformance` قيمتان Boolean.
- `capability` يجب أن تكون قدرة مسجلة.
- `action` يجب أن يكون Action مسجلًا؛ عندما لا يكون متاحًا يخفي Runtime العنصر المشروط به.

### 6.4 Binding وربط البيانات

لغة Binding محدودة وآمنة وليست JavaScript:

- `{{ player.title }}` يعيد القيمة الخام.
- `{{ player.position | time }}` يطبق فلترًا.
- `النص {{ movies.detail.title }} نص آخر` يدمج القيمة داخل نص.
- `$colors.accent` مرجع Token وليس Binding بيانات.

الجذور والمسارات يجب أن تكون من القسم 11 فقط، مع مراعاة الشاشة التي يتوفر فيها كل جذر.

الفلاتر المسجلة فقط:

`time`, `upper`, `lower`, `count`, `default`, `percent`, `number`, `year`, `first`, `isolate`.

صيغة الفلتر ذات الوسيط النصي تستخدم اقتباسًا مفردًا مثل `default:'غير متوفر'` وبحد أقصى 60 حرفًا للوسيط. لا تخترع Filters.

قواعد المسار:

- مسار على شكل معرفات مفصولة بنقاط، بحد أقصى 13 مقطعًا.
- لا تستخدم استدعاءات مثل `foo()` أو تعبيرات مثل `a+b` أو `||` أو ternary أو indexing بصيغة أقواس مربعة.
- لا تستخدم Binding في Tokens.
- لا تضع Binding في خاصية لا تدعمه.
- لا تضع Binding في خاصية تتطلب قيمة ثابتة، مثل أشياء Enum أو أرقام ثابتة، ما لم يسمح نوع Prop صراحةً بذلك.
- عند تمرير قيمة إلى Action Arg، استخدم Binding كاملًا إذا كان المطلوب قيمة رقمية/Boolean خامًا؛ لا تستخدم نصًا مركبًا.

---

## 7) tokens.ui — تلوين الشاشات الأصلية غير المرسومة JSON

قسم `ui` يؤثر على الشاشات الأصلية فقط، ولا يحوّل قوائم المشغل إلى شاشات JSON جديدة.

### 7.1 dialog

المفاتيح التي يقرأها Android:

```json
"dialog": {
  "panel": "#F20D0F13",
  "panelColor": "#F20D0F13",
  "border": "#33FFFFFF",
  "borderWidth": 1,
  "radius": 26,
  "rowRadius": 16,
  "title": "$colors.accent",
  "text": "#FFF7F7F8",
  "subText": "#FFA1A3AA",
  "accent": "$colors.accent",
  "onAccent": "#FF08090C",
  "rowBackground": "#0BFFFFFF",
  "rowActive": "#29FFFFFF",
  "rowFocus": "#26FFFFFF",
  "focusBorder": "$colors.accent",
  "divider": "#1FFFFFFF",
  "header": "#00000000",
  "scrim": "#8C000000",
  "chip": "#13FFFFFF"
}
```

تنبيه مهم جدًا:

- داخل `tokens.ui.dialog`، `border` و`focusBorder` **ألوان**.
- داخل `node.props` للشاشات، `border` و`focusBorder` **كائنان** بالشكل `{ "width": رقم, "color": لون }`.
- لا تخلط بين الخاصيتين لمجرد تشابه الاسم.

### 7.2 loader

```json
"loader": {
  "background": "#FF000000",
  "logoTint": "#FFECECF0",
  "bar": "$gradients.accent",
  "track": "#26FFFFFF",
  "text": "#FFA1A3AA",
  "subText": "#FF636366",
  "accent": "$colors.accent",
  "style": "bar",
  "showLogo": true,
  "barWidth": 160,
  "barHeight": 4,
  "logoWidth": 170,
  "label": "جارٍ التحميل"
}
```

`style` إحدى `bar`, `dots`, `pulse`. المفتاح `label` اختياري ويظهر كنص التحميل عند توفره.

### 7.3 screen

المفاتيح التي يقرأها Android:

`background`, `backgroundColor`, `surface`, `surface2`, `text`, `text2`, `accent`, `onAccent`, `danger`, `line`, `radius`, `buttonRadius`, `fieldBackground`, `fieldText`, `fieldHint`, `fieldBorder`, `buttonBackground`, `buttonText`, `secondaryButtonBackground`, `secondaryButtonText`, `statusBar`.

- `background` يمكن أن يكون لونًا أو تدرجًا.
- `backgroundColor` لون ثابت بديل/مساند.
- الحقول والأزرار تستخدم الألوان والحواف المذكورة فقط؛ لا تغير منطق شاشات Native أو ترتيب التركيز.

### 7.4 nav

المفاتيح:

`background`, `backgroundColor`, `item`, `selected`, `selectedBackground`, `border`, `radius`, `floating`, `showLabels`, `height`.

`background` يقبل لونًا أو تدرجًا. `backgroundColor` لون ثابت. لا تخلط هذه الخصائص مع `node.props.border`.

### 7.5 movies وsettings وplayer

```json
"movies": {
  "hiddenTabs": ["anime"],
  "tabOrder": ["home", "movies", "series", "anime", "favorites", "settings"]
},
"settings": {
  "hidden": [],
  "order": ["favorites", "downloads", "history", "notifications", "account", "reload", "logout"]
},
"player": {
  "autoHideMs": 4000,
  "buffering": "auto",
  "bufferingColor": "$colors.accent"
}
```

- `movies.hiddenTabs` و`tabOrder` يستخدمان معرفات التبويبات المعروفة: `home`, `movies`, `series`, `anime`, `favorites`, `settings`.
- `settings.hidden` و`order` يستخدمان صفوف الإعدادات المعروفة فقط. لا تخترع معرف صف.
- `player.autoHideMs` يضبط اختفاء لوحة المشغل، ويقيده Runtime فعليًا بين 1500 و15000ms.
- `player.bufferingColor` (Runtime 1.3): لون دائرة التحميل الأصلية في المشغل أثناء تفعيل الثيم. إن لم تضعه تأخذ لون `accent` للثيم بدل الأحمر.
- `player.buffering` (Runtime 1.3): من `auto` أو `native` أو `hidden` فقط.
  - `auto` (الافتراضي): تظهر دائرة التطبيق الأصلية بلون الثيم. إذا كانت شاشة `player.native` في ثيمك تستخدم `player.isBuffering` لرسم مؤشر تحميل خاص بها، تختفي الدائرة الأصلية ما دامت لوحة الثيم ظاهرة حتى لا يظهر مؤشران معًا.
  - `native`: تظهر الدائرة الأصلية دائمًا بلون الثيم.
  - `hidden`: لا تظهر الدائرة الأصلية أبدًا. استخدمه فقط إذا رسم ثيمك مؤشر تحميل يظهر حتى عندما تكون لوحة التحكم مخفية؛ وإلا لن يرى المستخدم أي إشارة تحميل.

### 7.6 phone وtablet وtv

```json
"ui": {
  "dialog": {},
  "loader": {},
  "screen": {},
  "nav": {},
  "movies": {},
  "settings": {},
  "player": {},
  "phone": {},
  "tablet": {},
  "tv": {}
}
```

`ui.phone`, `ui.tablet`, `ui.tv` تتعمق في دمجها فوق القيم العامة؛ ضع داخلها المفاتيح المعروفة فقط التي تريد تجاوزها للجهاز المحدد.

مفاتيح `tokens.ui` يقرأها `ApixSkin.kt`؛ لا تعتبر أن أي مفتاح عشوائي سيغيّر المظهر. المفتاح غير المعروف قد يتم تجاهله بدل أن يمنحك سلوكًا جديدًا.

---

## 8) المكونات وخصائصها — مطابق لكتالوج Runtime

استخدم أسماء المكونات التالية فقط:

`box`, `row`, `column`, `stack`, `grid`, `list`, `carousel`, `tabs`, `split`, `switch`, `spacer`, `text`, `image`, `icon`, `badge`, `divider`, `progress`, `button`, `iconButton`, `chip`, `card`, `listItem`, `toggle`, `slider`, `searchField`, `overlay`, `sheet`, `videoSlot`, `timeline`.

### 8.1 الخصائص المشتركة

كل المكونات تسمح بالخصائص المشتركة التالية وفق النوع والمدى:

| الخاصية | النوع/المدى الصحيح |
|---|---|
| `width`, `height` | رقم dp من 0 إلى 4000، أو `fill`, `wrap`, أو نسبة مثل `50%` (حتى 3 أرقام قبل %) |
| `minWidth`, `maxWidth`, `minHeight`, `maxHeight` | رقم 0–4000 |
| `weight` | رقم 0.01–100 |
| `aspectRatio` | رقم 0.05–20 |
| `padding` | رقم 0–1000، أو مصفوفة من قيمتين `[horizontal, vertical]`، أو أربع قيم `[start, top, end, bottom]`؛ كل قيمة 0–1000 |
| `offsetX`, `offsetY` | رقم من -2000 إلى 2000 |
| `background` | لون أو تدرج صالح أو Token يحل إلى أحدهما |
| `border` | كائن `{ "width": 1, "color": "#RRGGBB" }`؛ مفاتيح `width`,`color` فقط؛ width بين 0 و20 |
| `radius` | رقم 0–1000 |
| `shape` | `rect`, `rounded`, `circle`, `pill`, `cut` فقط |
| `shadow` | رقم 0–48 |
| `shadowColor` | لون صالح |
| `alpha` | رقم 0–1 |
| `blur` | رقم 0–40؛ يطمس العنصر ومحتواه، لذلك استخدمه فقط عندما يكون ذلك مقصودًا وعلى طبقات الخلفية |
| `align` | `start`, `center`, `end`, `top`, `bottom`, `topStart`, `topCenter`, `topEnd`, `centerStart`, `centerEnd`, `bottomStart`, `bottomCenter`, `bottomEnd` — موضع العنصر داخل أبيه؛ معناه يختلف حسب الأب (القسم 8.6) |
| `zIndex` | رقم -100 إلى 100 |
| `clip` | Boolean |
| `focusBorder` | كائن `{ "width": 2, "color": "#RRGGBB" }`؛ ليس لونًا نصيًا |
| `focusBackground` | لون أو تدرج صالح أو Token |
| `focusScale` | رقم 1.0–1.3 |
| `pressedAlpha` | رقم 0–1 |
| `enter` | `none`, `fade`, `slideUp`, `slideDown`, `slideStart`, `slideEnd`, `scale` |
| `requestFocus` | Boolean |
| `layoutDirection` | `auto`, `ltr`, `rtl` |

**قاعدة لا استثناء لها:** `focusBorder` و`border` كائنان في خصائص العقد. مثال صحيح:

```json
"focusBorder": {
  "width": 2,
  "color": "$colors.accent"
}
```

مثال خاطئ يؤدي إلى `PROPERTY_VALUE`:

```json
"focusBorder": "$colors.accent"
```

وكذلك `selectedBorder` في `button` كائن Border وليس لونًا.

### 8.2 الخصائص الخاصة بكل مكوّن وأحداثه

| النوع | الخصائص الخاصة | الأحداث | يقبل children |
|---|---|---|---|
| `box` | `contentAlign` | `click`, `longClick` | نعم |
| `row` | `spacing`, `arrange`, `crossAlign`, `scroll` | `click`, `longClick` | نعم |
| `column` | `spacing`, `arrange`, `crossAlign`, `scroll` | `click`, `longClick` | نعم |
| `stack` | `contentAlign` | لا يوجد | نعم |
| `grid` | `columns` 1–12، `minCellWidth` 40–1000، `spacing` 0–200 | لا يوجد | نعم |
| `list` | `orientation` vertical/horizontal، `spacing` 0–200، `contentPadding`، `snap` | لا يوجد | نعم |
| `carousel` | `spacing` 0–200، `contentPadding` | لا يوجد | نعم |
| `tabs` | `indicatorColor`, `labelColor`, `selectedLabelColor`, `labelSize` 8–60 | لا يوجد | نعم |
| `split` | `ratio` 0.05–0.95، `orientation` horizontal/vertical، `spacing` 0–200 | لا يوجد | نعم |
| `switch` | لا خصائص خاصة | لا يوجد | نعم |
| `spacer` | لا خصائص خاصة | لا يوجد | لا |
| `text` | خصائص النص الموضحة أدناه | لا يوجد | لا |
| `image` | `src`, `fit`, `placeholder`, `tint`, `description` | لا يوجد | لا |
| `icon` | `icon`, `iconSize`, `iconColor`, `size`, `color` | لا يوجد | لا |
| `badge` | خصائص النص الموضحة أدناه | لا يوجد | لا |
| `divider` | `color`, `thickness` 0–20، `vertical` | لا يوجد | لا |
| `progress` | `value` 0–1، `buffered` 0–1، `color` لون/تدرج، `trackColor`, `bufferColor`, `thickness` 1–40، `indeterminate`, `circular` | لا يوجد | لا |
| `button` | خصائص النص + الأيقونة + `label`, `spacing` 0–60، `iconPosition`, `selected`, `selectedBackground`, `selectedBorder`, `selectedColor`, `enabled` | `click`, `longClick` | نعم |
| `iconButton` | `icon`, `iconSize`, `iconColor`, `size` 16–240، `label`, `selected`, `selectedBackground`, `enabled`, `caption`, `captionSize` 6–40، `captionColor` | `click`, `longClick` | لا |
| `chip` | خصائص النص + الأيقونة + `label`, `selected`, `selectedBackground`, `selectedColor` | `click` | لا |
| `card` | `contentAlign`, `label` | `click`, `longClick` | نعم |
| `listItem` | `icon`, `iconSize`, `iconColor`, `title`, `subtitle`, `trailing`, `titleColor`, `subtitleColor`, `titleSize` 8–60، `selected`, `selectedBackground`, `selectedColor` | `click`, `longClick` | لا |
| `toggle` | `checked`, `label`, `color`, `trackColor`, `labelColor` | `change` | لا |
| `slider` | `value`, `min`, `max`, `color`, `trackColor` | `change` | لا |
| `searchField` | خصائص النص + الأيقونة + `placeholder`, `value`, `placeholderColor` | `change`, `submit` | لا |
| `overlay` | `open`, `scrim`, `contentAlign` | `dismiss` | نعم |
| `sheet` | `open`, `scrim`, `edge` bottom/top/start/end، `scroll` | `dismiss` | نعم |
| `videoSlot` | لا خصائص خاصة | لا يوجد | لا |
| `timeline` | `position`, `duration`, `buffered`, `color`, `trackColor`, `bufferColor`, `thumbColor`, `thumbSize` 0–40، `thickness` 1–20، `glow` | `seek` | لا |

- `row`/`column` يقبلان أيضًا `scroll` (Boolean): تمرير أفقي للصف وعمودي للعمود.
- `searchField`: الحدث `submit` يُرسل عند ضغط زر «بحث» في كيبورد الهاتف (Runtime 1.4) وعند Enter في الريموت/الكيبورد الخارجي؛ `change` مع كل حرف.
- `progress` مع `circular: true`: لون الدائرة من `color` (لون أو تدرج يُؤخذ أول لونه).

### 8.3 خصائص النص

تدعم `text`, `badge`، كما تدعمها مكونات `button`, `chip`, `searchField` حيث ينطبق:

- `text`: نص ثابت أو Binding مسموح.
- `size`: 6–160.
- `color`: لون.
- `fontWeight`: `thin`, `light`, `regular`, `medium`, `semibold`, `bold`, `black`.
- `maxLines`: 1–100.
- `textAlign`: `start`, `center`, `end`.
- `lineHeight`: 6–200.
- `letterSpacing`: -5 إلى 30.
- `font`: اسم خط موجود في `tokens.fonts`.
- `italic`: Boolean.
- `direction`: `auto`, `rtl`, `ltr`.
- `shadowText`: Boolean.

### 8.4 خصائص الأيقونات — تصحيح مهم

`ICONISH` يتضمن `icon`, `iconSize`, `iconColor`. لذلك:

- `button` يقبل `icon`, `iconSize`, `iconColor` بالإضافة إلى خصائص النص.
- `chip` يقبل `icon`, `iconSize`, `iconColor` بالإضافة إلى خصائص النص.
- `searchField` يقبل `icon`, `iconSize`, `iconColor` بالإضافة إلى خصائص النص.
- `icon` يقبل `icon`, `iconSize`, `iconColor`, `size`, `color`.
- `iconButton` يقبل `icon`, `iconSize`, `iconColor` وخصائصه الخاصة.

لا تحصر `iconSize` و`iconColor` في `iconButton` فقط.

### 8.5 قيم الأنواع المركبة

- `COLOR`: `#RRGGBB`, `#AARRGGBB` أو `transparent`.
- `DIM`: رقم dp من 0–4000، أو `fill`, `wrap`, أو `NN%`.
- `NUMBER`: التزم بالمدى المحدد لكل خاصية في الجدول/كتالوج المحرك.
- `BOOL`: true أو false.
- `ENUM`: قيمة من القائمة المحددة حرفيًا مع مراعاة حالة الأحرف.
- `EDGES`: رقم أو قائمة من قيمتين أو أربع قيم.
- `BORDER`: كائن بمفتاحين فقط `width` و`color`. العرض 0–20.
- `GRADIENT`: لون مباشر أو كائن تدرج. مفاتيحه المعروفة `type`, `colors`, `stops`, `angle`. `type` إحدى `vertical`, `horizontal`, `radial`, `linear`. `colors` من 2 إلى 8 ألوان. عند وجود `stops` يجب أن يساوي عددها عدد الألوان وأن تكون كل قيمة بين 0 و1. `angle` يمر من الفحص لكن Renderer على Android **يتجاهله**: `linear` يُرسم دائمًا قطريًا من أعلى البداية إلى أسفل النهاية. استخدم `vertical` أو `horizontal` لاتجاه مضمون ولا تكتب `angle`.
- `ICON`: اسم أيقونة مسجل أو مسار `asset://` معلن.
- `SRC`: مسار `asset://` معلن أو Binding بيانات صالح؛ لا URL خارجي.
- لا تضع كائنًا أو مصفوفة في خاصية تتوقع لونًا أو رقمًا أو Boolean.

### 8.6 القيم المسموحة لكل خاصية ENUM — مطابقة لكتالوج المحرك حرفيًا

أي قيمة خارج هذه القوائم (بما فيها اختلاف حالة الأحرف) ترفض الشاشة بـ `PROPERTY_VALUE`. القيم المأخوذة من Binding تُفحص عند الرسم وتعود للافتراضي إن لم تطابق.

| الخاصية | المكوّنات | القيم المقبولة | الافتراضي/ملاحظات |
|---|---|---|---|
| `fit` | `image` | `cover`, `contain`, `fill`, `fitWidth`, `fitHeight`, `none` | الافتراضي `cover` (قص لملء الإطار). **`crop` مرفوض** — استعمل `cover` بدلًا منه. `fill` يمط الصورة، `none` بحجمها الأصلي |
| `arrange` | `row`, `column` | `start`, `center`, `end`, `spaceBetween`, `spaceAround`, `spaceEvenly` | التوزيع على المحور الرئيسي (أفقي للصف، عمودي للعمود). مع `spacing` > 0 وقيمة `start/center/end` تبقى المسافة الثابتة |
| `crossAlign` | `row`, `column` | `start`, `center`, `end` | المحور العرضي: عمودي للصف (`start`=أعلى)، أفقي للعمود (`start`=البداية وفق RTL/LTR) |
| `align` | كل المكوّنات (مشتركة) | `start`, `center`, `end`, `top`, `bottom`, `topStart`, `topCenter`, `topEnd`, `centerStart`, `centerEnd`, `bottomStart`, `bottomCenter`, `bottomEnd` | داخل `box`/`stack`/`card`/`overlay`: موضع ثنائي الأبعاد (`start` = `centerStart`، `end` = `centerEnd`، `top` = `topCenter`، `bottom` = `bottomCenter`). داخل `row`: المحور العمودي فقط (`top`, `topStart`, `topCenter`, `topEnd`, `start` → أعلى؛ `bottom`, `bottomStart`, `bottomCenter`, `bottomEnd`, `end` → أسفل؛ الباقي وسط). داخل `column`: المحور الأفقي فقط (`start`, `topStart`, `centerStart`, `bottomStart` → البداية؛ `end`, `topEnd`, `centerEnd`, `bottomEnd` → النهاية؛ الباقي وسط) |
| `contentAlign` | `box`, `stack`, `card`, `overlay` | نفس قيم `align` الثلاث عشرة | موضع الأبناء داخل الحاوية؛ الافتراضي `center` عند غياب الخاصية أو قيمة غير معروفة. ضع `topStart` صراحة إذا أردت البدء من الأعلى |
| `shape` | كل المكوّنات | `rect`, `rounded`, `circle`, `pill`, `cut` | `rounded`/`cut` يستخدمان `radius` |
| `enter` | كل المكوّنات | `none`, `fade`, `slideUp`, `slideDown`, `slideStart`, `slideEnd`, `scale` | يُتجاهل عند `env.reducedMotion` |
| `layoutDirection` | كل المكوّنات | `auto`, `ltr`, `rtl` | `ltr` لصف الوقت وأزرار الترجيع/التقديم |
| `fontWeight` | النصوص | `thin`, `light`, `regular`, `medium`, `semibold`, `bold`, `black` | — |
| `textAlign` | النصوص | `start`, `center`, `end` | — |
| `direction` | النصوص | `auto`, `rtl`, `ltr` | اتجاه النص نفسه |
| `iconPosition` | `button` | `start`, `end`, `top` | لا توجد `bottom` |
| `orientation` | `list` | `vertical`, `horizontal` | — |
| `orientation` | `split` | `horizontal`, `vertical` | — |
| `edge` | `sheet` | `bottom`, `top`, `start`, `end` | — |
| `type` (داخل GRADIENT) | خصائص التدرج | `vertical`, `horizontal`, `radial`, `linear` | `angle` يُتجاهل |
| `mode` (Arg لـ `player.setResizeMode`) | Action | `fit`, `fill`, `zoom` | — |
| `id` (Arg لـ `downloads.setTab`) | Action | `movies`, `series` | — |

خصائص Boolean الشائعة: `clip`, `requestFocus`, `scroll`, `snap`, `vertical` (divider), `indeterminate`, `circular`, `selected`, `enabled`, `checked`, `open`, `glow`, `italic`, `shadowText`.

---

## 9) الأيقونات المسموحة

استخدم الأسماء التالية فقط ما لم تكن خاصية `icon` تشير إلى Asset أيقونة معلن عبر `asset://`. لا توجد خاصية اسمها `iconName` في أي مكوّن؛ كتابتها ترفض الشاشة بـ `UNKNOWN_PROPERTY`.

### Material

`back, close, play, pause, replay10, forward10, skipNext, skipPrevious, subtitles, audio, quality, hd, aspectRatio, more, moreVert, settings, server, cast, tv, live, movie, series, episodes, pip, lock, unlock, speed, info, error, retry, hdr, search, home, favorite, favoriteBorder, history, download, notifications, person, star, check, chevronStart, chevronEnd, chevronUp, chevronDown, list, grid, filter, sort, delete, add, refresh, language, volume, fullscreen, palette, upload, timer, category`.

### Outline

`backOutline, closeOutline, playOutline, pauseOutline, replay10Outline, forward10Outline, subtitlesOutline, audioOutline, qualityOutline, hdOutline, aspectRatioOutline, moreOutline, settingsOutline, serverOutline, tvOutline, liveOutline, movieOutline, seriesOutline, episodesOutline, pipOutline, lockOutline, speedOutline, infoOutline, hdrOutline, searchOutline, homeOutline, favoriteOutline, historyOutline, downloadOutline, notificationsOutline, personOutline, starOutline, gridOutline, fullscreenOutline, fullscreenExit, volumeOutline, volumeOff, volumeDown, brightness, brightnessLow, skipNextOutline, playCircle, share, calendar, sports, anime, theaters, trending, explore, menu, apps, radio, news, kids, music, globe`.

### iOS الرفيعة Runtime 1.2

`iosBack, iosChevron, iosChevronDown, iosChevronUp, iosClose, iosCheck, iosPlay, iosPause, iosReplay10, iosForward10, iosSubtitles, iosAudio, iosSpeed, iosFullscreen, iosExitFullscreen, iosEpisodes, iosStack, iosMore, iosQuality, iosServer, iosAspect, iosLock, iosPip, iosSettings, iosHome, iosMovie, iosTv, iosLive, iosHeart, iosSearch, iosPerson, iosBell, iosDownload, iosHistory, iosRefresh, iosInfo, iosLogout, iosGrid`.

قد يستخدم Binding أيقونة مسجلة كما في `{{player.playIconIos}}` أو `{{t.icon}}` إذا كان مسار البيانات معروفًا ويعيد قيمة من قائمة الأيقونات.

---

## 10) Actions المسموحة حسب الشاشة

هذه قائمة العقد الرسمية. لا تستخدم أي Action خارجها، ولا تضع Action في شاشة غير مسموح بها.

### عامة

- `ui.set` — Args: `key` مطلوب كنص، و`value` قيمة بسيطة مسموحة.
- `ui.toggle` — Args: `key` مطلوب كنص.
- `navigation.back` — لا Args.

### app.home فقط

`app.openLive`, `app.openMovies`, `app.openSettings`, `app.openNotifications`, `app.openProfile`, `app.openThemes`.

`app.openThemes` (Runtime 1.4) متاح فقط عندما يكون مفتاح الأدمن «إظهار الثيمات» مشغّلًا؛ وإلا يخفي Runtime أي عنصر له. ضع على زره دائمًا `"when": { "action": "app.openThemes" }` أو `"when": { "path": "home.showThemes" }`.

### player.native فقط

- `player.back`
- `player.playPause`
- `player.seekBy { "ms": رقم }`
- `player.seekTo { "ms": رقم }`
- `player.openSubtitles`
- `player.openTrackSelection`
- `player.openAudioSource`
- `player.openPrimaryServers`
- `player.openFallbackServers`
- `player.openEpisodes`
- `player.playNextEpisode`
- `player.openChannels`
- `player.cycleResizeMode`
- `player.setResizeMode { "mode": "fit" | "fill" | "zoom" }`
- `player.setSpeed { "speed": رقم }`
- `player.toggleHdr`
- `player.enterPictureInPicture`
- `player.toggleLock` — مسجّل في العقد لكنه **غير متاح على Android**؛ أي عنصر له يُخفى.
- `player.showErrorDetails`
- `player.retry` — مسجّل في العقد لكنه **غير متاح على Android**؛ أي عنصر له يُخفى.

لا تجعل وظيفة أساسية تعتمد على `player.toggleLock` أو `player.retry`، وإن وضعتهما فضع عليهما `when: { "action": ... }`.

### شاشات الأفلام

مجموعة الشاشات المسموحة لهذه المجموعة في العقد: `movies.home`, `movies.section`, `media.detail`, `media.search`, `favorites`, `history`, `settings`, `movies.account`.

Actions:

- `nav.openTab { "tab": نص }`
- `media.open { "id": نص }`
- `media.play { "id": نص }`
- `media.playEpisode { "id": نص, "season": رقم, "episode": رقم }`
- `media.toggleFavorite { "id": نص }`
- `media.openSection { "id": نص }`
- `media.openSearch`
- `media.openHistory`
- `media.resumeHistory { "id": نص }`
- `media.removeHistory { "id": نص }`
- `media.loadMore`
- `media.setTab { "index": رقم }`
- `media.setSort { "id": نص }`
- `media.setFilter { "value": نص }`
- `media.selectSeason { "number": رقم }`
- `media.reverseEpisodes`
- `media.refreshEpisodes`
- `media.download`
- `media.toggleNotifications`
- `media.retry`
- `media.search { "query": نص }`
- `media.searchMore`

### live.main وlive.subchannels فقط

`live.selectCategory { "id": نص }`, `live.openChannel { "id": نص }`, `live.openSearch`, `live.openSettings`.

### الإعدادات والحساب والسجل

- `settings.open { "id": نص }` في `settings` و`app.settings` فقط.
  معرفات الوجهات المعروفة في وصف العقد: `favorites`, `downloads`, `notifications`, `account`, `history`, `live`, `home`. لا تستخدم أي قيمة أخرى.
- `settings.reload` في `settings` فقط.
- `account.refresh` في `app.settings`, `movies.account`, `settings`.
- `account.openDeviceInfo` في `app.settings`, `movies.account`.
- `account.openNotifications` في `app.settings` فقط.
- `account.logout` في `app.settings`, `movies.account`.
- `media.clearHistory` في `history` فقط.
- `loading.retry` في `app.loading` فقط (الشاشة لا تُرسم من الثيم على Android حاليًا).

### Runtime 1.3 — السجل والإشعارات والتحميلات ونافذة المتابعة

- `media.historyOptions { "id": نص }` في `history` فقط — يفتح قائمة خيارات العنصر الأصلية (استئناف/تفاصيل/حذف).
- في `history` تعمل أيضًا: `media.open`, `media.play`, `media.resumeHistory`, `media.removeHistory`, `media.clearHistory`, `navigation.back`.
- `notifications.open { "id": نص }` و`notifications.unfollow { "id": نص }` في `notifications` فقط.
- `downloads.setTab { "id": "movies" | "series" }` في `downloads` فقط.
- `downloads.play { "id": نص }` في `downloads` و`download.setup`.
- `downloads.openOptions`, `downloads.retry`, `downloads.cancel`, `downloads.delete` — كلها `{ "id": نص }` في `downloads` فقط.
- `downloads.start { "id": نص }` و`downloads.openLibrary` في `download.setup` فقط.
- `resume.continue` و`resume.restart` في `player.resume` فقط، بلا Args.

### Runtime 1.4 — «المزيد» في نافذة المتابعة

كلها في `player.resume` فقط، بلا Args:

- `resume.openMore` — يفتح قائمة «المزيد» الأصلية (تفاصيل العمل / اختيار السيرفر / رجوع) بألوان `tokens.ui.dialog`. أسهل طريقة لرسم زر «المزيد».
- `resume.openDetails` — يغلق المشغل ويفتح صفحة تفاصيل العمل. متاح فقط عند معرفة العمل (`resume.hasDetails`).
- `resume.openServers` — يفتح قائمة السيرفرات الأصلية؛ السيرفر المختار يبدأ من الموضع المحفوظ. متاح فقط بعد وصول المصادر (`resume.sourcesReady`)؛ قبلها يُخفى.
- `resume.exit` — مغادرة المشغل دون تشغيل.

يمكنك رسم «المزيد» كزر واحد بـ `resume.openMore`، أو رسم القائمة بنفسك كـ `sheet` تفتحه بـ `ui.set { key: "sheet", value: "more" }` وتضع فيه الأزرار الثلاثة بـ `resume.openDetails` و`resume.openServers` و`resume.exit` مع `when: { "action": ... }` لكل منها.
- `navigation.back` متاح في كل الشاشات وهو زر الرجوع في كل الشاشات الجديدة.
- في `movies.account` المتاح فعليًا على Android: `account.refresh` و`navigation.back`. العقد يسمح بـ `account.openDeviceInfo` و`account.logout` هناك، لكن Android لا يوفرهما في هذه الشاشة، فيخفي Runtime أي عنصر مشروط بهما. لا تضع زرًا لهما دون `when: { "action": ... }`.

قواعد إلزامية:

1. لا تنقل Action من شاشة لأخرى لمجرد أن الاسم يبدو مناسبًا.
2. `args` يجب أن تطابق عقد Action: لا حقل زائد، ولا حقل مطلوب ناقص، ونوع القيمة صحيح.
3. لا تستعمل `player.openEpisodes` على شاشة غير `player.native`.
4. ضع شرطًا مثل `{ "action": "player.openEpisodes" }` لإخفاء زر الحلقات عند عدم توفر Action.
5. إذا كان الوسيط متغيرًا، استخدم Binding معروفًا مثل `{{it.id}}` أو `{{event.value}}` كاملًا.
6. لا تخترع `app.openNetflix`, `media.openTrailer` أو أي Action جديد.

---

## 10.1 خريطة وظيفة كل زر وتفاعل — لا تترك أزرارًا بلا وظيفة

هذا القسم يحدد وظيفة عناصر الواجهة بحسب بيانات التطبيق وأوامره المسجلة. يجب استخدامه مع قائمة Actions في القسم 10. لا تنشئ زرًا إذا لم تتوفر بياناته أو Action مناسب له.

### A) `app.home` — بوابة التطبيق

| العنصر المرئي | Action | Args | الوظيفة |
|---|---|---|---|
| زر الأفلام والمسلسلات | `app.openMovies` | لا شيء | يفتح منطقة الأفلام والمسلسلات |
| زر البث المباشر | `app.openLive` | لا شيء | يفتح البث المباشر |
| زر الإعدادات | `app.openSettings` | لا شيء | يفتح إعدادات التطبيق |
| الإشعارات | `app.openNotifications` | لا شيء | يفتح لوحة الإشعارات الأصلية |
| الملف الشخصي/الحساب | `app.openProfile` | لا شيء | يفتح لوحة الحساب الأصلية |
| الثيمات (Runtime 1.4) | `app.openThemes` | لا شيء | يفتح قائمة الثيمات المرفوعة على السيرفر: اسم كل ثيم ومعاينته والمفعّل حاليًا، تنزيل وتفعيل أي ثيم أو الرجوع للتصميم الأصلي. يظهر فقط عند تشغيل «إظهار الثيمات» من لوحة الأدمن؛ استخدم `when: { "action": "app.openThemes" }` |

عن قائمة الثيمات: هي نافذة أصلية (Native) تُلوَّن بـ `tokens.ui.dialog`، والثيم لا يرسمها. كل ثيم يختاره المستخدم يمر بنفس فحص الأدمن (sha256، بنية ZIP، checksums، التوقيع، Parser والتوافق)؛ إن فشل يبقى التصميم الحالي وتظهر رسالة السبب. إطفاء الأدمن للمفتاح يخفي الزر خلال دقيقة دون تحديث التطبيق، ويعود الثيم الذي حدده الأدمن عند فتح التطبيق التالي.

لا تربط هذه الأزرار بـ `nav.openTab`؛ هذه الشاشة تستخدم Actions الخاصة ببوابة التطبيق فقط. لا تعرض بيانات مكتبة الأفلام داخل `app.home`؛ بيانات هذه الشاشة المسموحة هي `home.*` فقط.

### B) `app.settings` — إعدادات الحساب والتفعيل

| العنصر المرئي | Action | Args | شرط العرض/المعنى |
|---|---|---|---|
| تحديث حالة الاشتراك/الكود | `account.refresh` | لا شيء | عند وجود زر تحديث |
| معلومات الجهاز | `account.openDeviceInfo` | لا شيء | يفتح لوحة معلومات الجهاز الأصلية |
| إشعارات الحساب | `account.openNotifications` | لا شيء | يفتح لوحة الإشعارات الذكية |
| تسجيل الخروج/تغيير الكود | `account.logout` | لا شيء | يطلب تأكيد التطبيق الأصلي؛ لا تنفذ خروجًا من الثيم |
| فتح صف إعدادات معروف | `settings.open` | `{ "id": "..." }` | استخدم فقط ID معروفًا من التطبيق، ولا تخترع معرف صف |

اعرض `account.code` و`account.status` وحالة التفعيل وعدد الأجهزة وفق الحقول المتاحة. استخدم `account.items[]` لعرض صفوف الحساب الديناميكية؛ لا تخترع عناصر ثابتة غير موجودة في هذه القائمة. إذا كان `account.confirmLogout` صحيحًا، لا تتجاوز تأكيد التطبيق ولا تصمم زرًا ينفذ خروجًا آخر.

### C) `player.native` — مشغل الفيديو

| العنصر | Action | Args | الوظيفة |
|---|---|---|---|
| رجوع | `player.back` | لا شيء | مغادرة المشغل |
| تشغيل/إيقاف | `player.playPause` | لا شيء | تبديل حالة التشغيل؛ اعرض `player.playIcon` أو `player.playIconIos` |
| ترجيع 10 ثوانٍ | `player.seekBy` | `{ "ms": -10000 }` | تحريك موضع التشغيل للخلف |
| تقديم 10 ثوانٍ | `player.seekBy` | `{ "ms": 10000 }` | تحريك موضع التشغيل للأمام |
| شريط Timeline | `player.seekTo` | `{ "ms": "{{event.value}}" }` كقيمة Binding خام | الانتقال إلى الموضع الذي اختاره المستخدم؛ اربط `seek` على `timeline` |
| الترجمات | `player.openSubtitles` | لا شيء | يفتح قائمة الترجمات الأصلية بمجموعاتها وقوائمها الفرعية |
| الجودة/مسار الصوت | `player.openTrackSelection` | لا شيء | يفتح اختيار جودة الفيديو ومسار الصوت الداخلي |
| مصدر صوت خارجي | `player.openAudioSource` | لا شيء | يفتح اختيار مصدر صوت خارجي |
| السيرفرات الرئيسية | `player.openPrimaryServers` | لا شيء | يفتح قائمة المصادر/السيرفرات الرئيسية |
| السيرفرات الاحتياطية | `player.openFallbackServers` | لا شيء | يفتح مجموعات السيرفرات الاحتياطية |
| الحلقات والمواسم | `player.openEpisodes` | لا شيء | يفتح قائمة المواسم والحلقات؛ أخفِه إذا لم يكن Action متاحًا |
| الحلقة التالية | `player.playNextEpisode` | لا شيء | تشغيل الحلقة التالية عند توفرها |
| القنوات | `player.openChannels` | لا شيء | فتح قائمة قنوات الباقة عند توفرها |
| تغيير وضع ملء الشاشة | `player.cycleResizeMode` أو `player.setResizeMode` | `mode` إحدى `fit`, `fill`, `zoom` عند استخدام set | تغيير أسلوب احتواء الفيديو |
| السرعة | `player.setSpeed` | `{ "speed": رقم }` | اختيار سرعة تشغيل يدعمها التطبيق؛ لا تخترع Action أو قائمة سرعة جديدة |
| HDR | `player.toggleHdr` | لا شيء | تبديل طبقة HDR عند توفر القدرة |
| صورة داخل صورة | `player.enterPictureInPicture` | لا شيء | تفعيل PiP عند توفر `player.pip` |
| قفل التحكم | `player.toggleLock` | لا شيء | غير متاح على Android حاليًا — يُخفى |
| معلومات الخطأ | `player.showErrorDetails` | لا شيء | عرض تفاصيل الخطأ الأصلية |
| إعادة المحاولة | `player.retry` | لا شيء | غير متاح على Android حاليًا — يُخفى. عند الخطأ استخدم `player.showErrorDetails` أو `player.openPrimaryServers` |

**حالات المشغل:** استخدم `player.isPlaying`, `player.isBuffering`, `player.isLive`, `player.hasError`, `player.hasEpisodes`, `player.hasNextEpisode`, `player.hdrOn`، وغيرها من الحقول المعروفة فقط. لا تخترع حالة مثل `player.canCast` أو `player.isLocked` إذا لم تكن مدرجة.

**Sheet المزيد:** افتحها عبر `ui.set` بمفتاح `sheet` وقيمة مثل `more`، وأغلقها عبر `on.dismiss` يعيد `ui.sheet` إلى `none`. ضع داخلها فقط Actions المسجلة. لا تضف وظائف أو عناصر تحكم لا يدعمها التطبيق.

### D) `movies.home` — واجهة مكتبة الأفلام والمسلسلات

| العنصر | Action | Args | مصدر البيانات |
|---|---|---|---|
| تشغيل عمل Hero | `media.play` | `{ "id": "{{h.id}}" }` | `movies.hero[]` |
| فتح تفاصيل Hero | `media.open` | `{ "id": "{{h.id}}" }` | `movies.hero[]` |
| بطاقة فيلم/مسلسل في Rail | `media.open` | `{ "id": "{{it.id}}" }` | `movies.rails[].items[]` |
| زر تشغيل بطاقة إن رغبت بتوفير تشغيل مباشر | `media.play` | `{ "id": "{{it.id}}" }` | `movies.rails[].items[]` |
| زر المزيد للصف | `media.openSection` | `{ "id": "{{r.moreId}}" }` | `movies.rails[]` عند `hasMore` |
| عنصر متابعة المشاهدة | `media.resumeHistory` | `{ "id": "{{h.id}}" }` | `movies.history[]` |
| استوديو/نوع/مجموعة/مبدع | `media.openSection` | `{ "id": "{{it.id}}" }` | `movies.studios`, `genres`, `collections`, `creators` |
| المزيد من المجموعات | `media.openSection` | `{ "id": "{{movies.collectionsMoreId}}" }` | عند وجود المعرف |
| المزيد من المبدعين | `media.openSection` | `{ "id": "{{movies.creatorsMoreId}}" }` | عند وجود المعرف |
| البحث | `media.openSearch` | لا شيء | زر البحث |
| سجل المشاهدة | `media.openHistory` | لا شيء | عند توفير مدخل السجل |
| تبويب التنقل | `nav.openTab` | `{ "tab": "{{t.id}}" }` | `movies.nav.items[]` |
| تحميل المزيد | `media.loadMore` | لا شيء | فقط عندما يكون المزيد متاحًا في سياق الشاشة |

استخدم `movies.hasHero` لإظهار Hero، و`movies.loading` لحالة التحميل، و`movies.hasHistory` لإظهار متابعة المشاهدة. لا تنشئ صور Poster أو Backdrop ثابتة إذا كانت بيانات التطبيق توفر الصور الديناميكية.

### E) `movies.section` — صفحة التصنيف/القائمة

| العنصر | Action | Args |
|---|---|---|
| بطاقة عمل | `media.open` | `{ "id": "{{it.id}}" }` |
| فتح المزيد/قسم فرعي | `media.openSection` | `{ "id": "{{r.moreId}}" }` أو المعرف المتاح |
| تبويب أفلام/مسلسلات | `media.setTab` | `{ "index": رقم }` |
| فلتر نوع | `media.setFilter` | `{ "value": "all" أو "movie" أو "series" أو "anime" أو "collection" }` |
| ترتيب | `media.setSort` | `{ "id": "{{s.id}}" }` |
| تحميل المزيد | `media.loadMore` | لا شيء |
| إعادة المحاولة | `media.retry` | لا شيء |
| تبويب رئيسي | `nav.openTab` | `{ "tab": "{{t.id}}" }` |

احترم `isGrid`, `isRails`, `isCollection`, `isCollections`, `isCreators`, `isFavorite`, `showSort`, `showTabs`, `canLoadMore`, `loading`, `loadingMore`, `error`, `empty`. لا تعرض Grid وRails معًا لمجرد ملء الشاشة؛ اختر التخطيط الموافق للحالة.

### F) `media.detail` — تفاصيل فيلم/مسلسل

| العنصر | Action | Args |
|---|---|---|
| زر المشاهدة | `media.play` | `{ "id": "{{movies.detail.id}}" }` |
| إضافة/إزالة المفضلة | `media.toggleFavorite` | `{ "id": "{{movies.detail.id}}" }` |
| متابعة/إيقاف إشعارات العمل | `media.toggleNotifications` | لا شيء |
| اختيار موسم | `media.selectSeason` | `{ "number": "{{s.number}}" }` باستخدام Binding كامل يحل إلى رقم خام |
| تشغيل حلقة | `media.playEpisode` | `{ "id": "{{movies.detail.id}}", "season": "{{e.season}}", "episode": "{{e.number}}" }` باستخدام Binding كامل لكل رقم |
| عكس ترتيب الحلقات | `media.reverseEpisodes` | لا شيء |
| تحديث الحلقات | `media.refreshEpisodes` | لا شيء |
| تنزيل العمل | `media.download` | لا شيء |
| عمل مشابه | `media.open` | `{ "id": "{{it.id}}" }` |
| إعادة المحاولة | `media.retry` | لا شيء |

لا تعرض اختيار المواسم/الحلقات إذا لم توجد `hasSeasons` أو بيانات حلقات. اعرض زر التنزيل والإشعارات وفق توافر الوظيفة الفعلية في واجهة التطبيق؛ لا تنشئ Action محلية بديلة.

### G) `media.search` — البحث

- زر البحث يفتح عبر `media.openSearch` من الشاشات الأخرى.
- حقل `searchField` يدعم `change` و`submit` فقط. اربط تنفيذ البحث بـ `media.search` باستخدام `{ "query": "{{event.value}}" }` عند الإرسال، ولا تضف زر بحث وهميًا بلا Action.
- الفلاتر ترتبط بـ `media.setFilter { "value": ... }` باستخدام قيمة من العقد فقط.
- بطاقة نتيجة ترتبط بـ `media.open { "id": "{{it.id}}" }`.
- تحميل نتائج إضافية يرتبط بـ `media.searchMore` عند `canLoadMore`.
- اعرض الاقتراحات والنتائج والعدد وحالات `loading`, `empty`, `hasResults` وفق البيانات المتوفرة.

### H) `favorites` — المفضلة

- بطاقة المفضلة: `media.open { "id": "{{it.id}}" }`.
- زر إزالة/تبديل حالة المفضلة: `media.toggleFavorite { "id": "{{it.id}}" }`.
- الفلاتر: `media.setFilter { "value": ... }` بقيم العقد فقط.
- التنقل الرئيسي: `nav.openTab { "tab": "{{t.id}}" }`.
- لا تعرض شبكة فارغة عندما تكون `movies.favorites.empty` صحيحة؛ استخدم Empty State واضحًا.

### I) `settings` — إعدادات منطقة الأفلام

- صف الإعدادات: `settings.open { "id": "{{it.id}}" }` باستخدام IDs الموجودة في `movies.settings.items[]` فقط.
- إعادة تحميل كتالوج الأفلام: `settings.reload`.
- صفوف إعدادات الأفلام لا تُخترع؛ استخدم بيانات `movies.settings.items[]` و`count` و`downloads`.
- شريط تنقل الأفلام: `nav.openTab`.

### J) `live.main` و`live.subchannels` — البث المباشر

| العنصر | Action | Args |
|---|---|---|
| فئة القنوات | `live.selectCategory` | `{ "id": "{{c.id}}" }` |
| قناة/باقة | `live.openChannel` | `{ "id": "{{ch.id}}" }` |
| بحث القنوات | `live.openSearch` | لا شيء |
| إعدادات البث | `live.openSettings` | لا شيء |

اعرض `live.loading`, `live.hasError`, `live.error`, `live.count`, `live.categories[]`, `live.category.name`, `live.hasChannels`, `live.channels[]`. استخدم `hasImage` و`image` عند توفرهما، وأظهر حالة القفل عندما `locked` صحيحة. لا تفتح القناة عبر `media.play` ولا تستخدم بيانات الأفلام في شاشة Live.

### L) `history` — آخر ما تم مشاهدته (Runtime 1.3)

الشاشة الكاملة لسجل المشاهدة (تختلف عن صف «متابعة المشاهدة» في `movies.home`).

| العنصر | Action | Args | الوظيفة |
|---|---|---|---|
| رجوع | `navigation.back` | لا شيء | العودة |
| بطاقة عمل / زر تشغيل | `media.resumeHistory` | `{ "id": "{{h.id}}" }` | استئناف من الموضع المحفوظ |
| تفاصيل العمل | `media.open` | `{ "id": "{{h.id}}" }` | صفحة التفاصيل |
| خيارات العنصر (⋮ أو ضغط مطوّل) | `media.historyOptions` | `{ "id": "{{h.id}}" }` | قائمة أصلية: استئناف/تفاصيل/حذف |
| حذف عنصر | `media.removeHistory` | `{ "id": "{{h.id}}" }` | حذف فوري من السجل |
| مسح السجل | `media.clearHistory` | لا شيء | يفتح تأكيد التطبيق الأصلي ثم يمسح |

- كرّر `movies.history` بـ `repeat` (مثلًا `as: "h"`, `key: "id"`). القائمة حتى 500 عنصر؛ استخدم `grid` أو `list` يدعم التمرير.
- اعرض شريط التقدم بـ `progress` مربوط بـ `{{h.progress}}` عندما `h.hasProgress`، و`{{h.episodeText}}` للحلقات (مثل `S1 · E3`).
- اعرض Empty State من `movies.historyEmpty` و`movies.historyEmptyText`، وأخفِ زر «مسح الكل» عندما يكون السجل فارغًا.
- لا يوجد شريط تبويبات `movies.nav` في هذه الشاشة؛ هي شاشة فرعية بزر رجوع.

### M) `notifications` — إشعارات المسلسلات (Runtime 1.3)

قائمة الأعمال التي فعّل المستخدم جرسها: مسلسلات تنتظر حلقات جديدة، وأفلام/أعمال تنتظر موعد نزولها.

| العنصر | Action | Args | الوظيفة |
|---|---|---|---|
| رجوع | `navigation.back` | لا شيء | العودة |
| فتح | `notifications.open` | `{ "id": "{{n.id}}" }` | يفتح صفحة العمل؛ اعرضه فقط عندما `n.canOpen` |
| إيقاف | `notifications.unfollow` | `{ "id": "{{n.id}}" }` | يطفئ الجرس ويزيل العنصر من القائمة |

- كرّر `notifications.items` (مثلًا `as: "n"`). ميّز النوعين بصريًا عبر `n.isSeries` و`n.isRelease` أو `n.kindLabel`.
- اعرض `n.detail` كسطر ثانٍ (حالة الحلقة القادمة أو تاريخ النزول).
- Empty State: `notifications.empty` و`notifications.emptyText`.
- لا يوجد زر «تفعيل إشعار» هنا؛ التفعيل يتم من صفحة العمل عبر `media.toggleNotifications`.

### N) `downloads` — مكتبة التحميلات (Runtime 1.3)

| العنصر | Action | Args | شرط العرض |
|---|---|---|---|
| رجوع | `navigation.back` | لا شيء | دائمًا |
| تبويب أفلام / مسلسلات | `downloads.setTab` | `{ "id": "{{t.id}}" }` | `downloads.tabs[]` |
| تشغيل بدون إنترنت | `downloads.play` | `{ "id": "{{d.id}}" }` | `d.isCompleted` |
| إعادة المحاولة | `downloads.retry` | `{ "id": "{{d.id}}" }` | `d.isFailed` |
| إلغاء | `downloads.cancel` | `{ "id": "{{d.id}}" }` | `d.isActive` |
| حذف | `downloads.delete` | `{ "id": "{{d.id}}" }` | `d.isCompleted` أو `d.isFailed` (يحذف فورًا مع الترجمات) |
| خيارات (⋮ أو ضغط مطوّل) | `downloads.openOptions` | `{ "id": "{{d.id}}" }` | قائمة أصلية تجمع كل ما سبق |

- كرّر `downloads.items` (مثلًا `as: "d"`)؛ تعرض عناصر التبويب الحالي فقط.
- أثناء التحميل اعرض `progress` مربوطًا بـ `{{d.progress}}` و`{{d.progressText}}` و`{{d.statusText}}` (يتضمن الحجم المحمّل).
- للمحمّل المكتمل يمكن عرض تقدم المشاهدة `{{d.watchedProgress}}` عندما `d.hasWatched`.
- الصور: `d.poster` و`d.backdrop` روابط شبكية للعمل؛ بدون إنترنت قد لا تُحمّل، فصمم بطاقة تبقى مقروءة بلا صورة (لون خلفية + العنوان).
- Empty State: `downloads.empty`, `downloads.emptyTitle`, `downloads.emptyText`.

### O) `download.setup` — صفحة تحميل عمل (Runtime 1.3)

تُفتح عند ضغط «تحميل» في صفحة العمل. التطبيق يجلب الدقات المتاحة من السيرفرات ويبحث عن الترجمات العربية بالتوازي؛ الثيم يعرض الحالة ويختار الدقة فقط.

| العنصر | Action | Args | شرط العرض |
|---|---|---|---|
| رجوع | `navigation.back` | لا شيء | دائمًا |
| فتح مكتبة التحميلات | `downloads.openLibrary` | لا شيء | دائمًا |
| تشغيل النسخة المحمّلة سابقًا | `downloads.play` | `{ "id": "{{downloads.existing.id}}" }` | `downloads.existing.has` |
| اختيار دقة وبدء التحميل | `downloads.start` | `{ "id": "{{q.id}}" }` | لكل عنصر في `downloads.qualities[]` |

- القائمة تمتلئ تدريجيًا: الدقات تظهر فور وصول أول مصدر بينما `downloads.resolving` صحيح. اعرض مؤشر انتظار مع `{{downloads.qualitiesText}}` ولا تنتظر اكتمال القائمة.
- `downloads.noSource` مع `downloads.noSourceText` عندما لا يوجد أي مصدر.
- عند `q.warn` اعرض `{{q.warnText}}` بوضوح بجانب الدقة (تحذير 4K على جهاز قد لا يشغّلها بسلاسة). التحذير للعرض فقط؛ الضغط يبدأ التحميل مباشرة دون نافذة تأكيد، فلا تخفِ التحذير.
- `q.waiting` صحيح على الدقة التي اختارها المستخدم بينما ينتظر التطبيق الترجمة العربية؛ اعرضها كحالة «جارٍ التجهيز» وليس كزر جديد. `downloads.waitingSubtitles` صحيح خلال ذلك.
- قسم الترجمات للعرض فقط: `{{downloads.subsText}}`, `downloads.subsSearching`, `downloads.arabicCount`, `downloads.englishCount`, و`downloads.noArabic` مع `downloads.noArabicText`. لا يوجد Action لاختيار ترجمة يدويًا.

### P) `player.resume` — نافذة متابعة المشاهدة (Runtime 1.3، «المزيد» Runtime 1.4)

تظهر قبل التشغيل عندما يوجد موضع محفوظ، وقد تظهر **قبل** وصول المصادر. أثناء ظهورها تملك الشاشة كاملة: لا تُرسم شاشة التحميل ولا زر رجوعها، والتركيز واللمس للنافذة فقط (هاتف وتلفاز وTV Box). تُرسم فوق خلفية سوداء؛ صمّمها كبطاقة/Sheet في الوسط أو الأسفل.

| العنصر | Action | الوظيفة |
|---|---|---|
| أكمل من حيث وصلت | `resume.continue` | التشغيل من `resume.position`؛ إن لم تجهز المصادر تعود شاشة التحميل ثم يبدأ من الموضع |
| ابدأ من البداية | `resume.restart` | التشغيل من الصفر ونسيان الموضع؛ تعود شاشة التحميل إن لم تجهز المصادر |
| المزيد (1.4) | `resume.openMore` | قائمة أصلية: تفاصيل العمل / اختيار السيرفر / رجوع |
| تفاصيل العمل (1.4) | `resume.openDetails` | يغلق المشغل ويفتح صفحة تفاصيل العمل؛ اشرطه بـ `when: { "action": "resume.openDetails" }` |
| اختيار السيرفر (1.4) | `resume.openServers` | قائمة السيرفرات؛ المختار يبدأ من الموضع المحفوظ؛ يظهر بعد جاهزية المصادر فقط |
| رجوع داخل «المزيد» (1.4) | `resume.exit` | مغادرة المشغل دون تشغيل |
| زر الرجوع في الجهاز | (تلقائي) أو `navigation.back` | يغلق «المزيد»/السيرفرات إن كانت مفتوحة، وإلا يعادل البدء من البداية مع **الإبقاء** على الموضع المحفوظ |

- النصوص: `{{resume.title}}` (متابعة الفيلم؟/الحلقة؟)، `{{resume.workTitle}}`، `{{resume.message}}`، `{{resume.positionText}}`، وتسميات الأزرار `{{resume.continueLabel}}` و`{{resume.restartLabel}}` و`{{resume.moreLabel}}` و`{{resume.detailsLabel}}` و`{{resume.serversLabel}}` و`{{resume.exitLabel}}`.
- الحالة: `resume.sourcesReady` (المصادر وصلت)، `resume.loadingSources` (ما زال الجلب جاريًا — يمكنك عرض سطر صغير «جاري جلب المصادر…» داخل البطاقة نفسها)، `resume.serverCount`، `resume.hasDetails`.
- ضع `requestFocus: true` على زر «أكمل» حتى يعمل OK على الريموت مباشرة.
- انتبه للفرق: زر «رجوع» داخل «المزيد» هو `resume.exit` ويغادر المشغل دون تشغيل؛ أما رجوع الجهاز أو `navigation.back` فيبدأ من البداية مع حفظ الموضع. لا تضع `navigation.back` كزر مرئي في هذه الشاشة؛ استخدم `resume.exit` لزر الرجوع واعرض نصه من `{{resume.exitLabel}}`.
- `player.*` غير متاح على هذه الشاشة.

### Q) `movies.account` — الحساب والجهاز (Runtime 1.3)

| العنصر | Action | الوظيفة |
|---|---|---|
| رجوع | `navigation.back` | العودة |
| تحديث الحالة | `account.refresh` | إعادة التحقق من الاشتراك والكود |

- كرّر `account.rows` (أو `account.items`) لعرض الصفوف: الاشتراك، موعد الانتهاء، كود VIP (مخفي جزئيًا)، الأجهزة المرتبطة، هذا الجهاز، معرّف الجهاز. كل صف `{id, label, value, icon}`.
- أو اعرض الحقول مباشرة: `account.status`, `account.expiryText`, `account.daysLeftText`, `account.code`, `account.devices`, `account.device`, `account.deviceId`.
- أظهر حالة التفعيل من `account.active` بعد أن يصبح `account.checked` صحيحًا؛ قبل ذلك اعرض `account.status` («جارٍ التحقق…»).

### K) قواعد تفاعل عامة

- أي عنصر يعرض على هيئة زر يجب أن يرتبط بأحد Actions المذكورة في القسم 10 أو يكون عنصر اختيار/تمرير يديره Runtime نفسه.
- `row`, `column`, `box`, `card` يمكن أن تحمل `click` أو `longClick` فقط إذا كانت هذه الأحداث مذكورة في كتالوج المكوّن.
- `chip` يدعم `click` فقط؛ `toggle` و`slider` يدعمان `change`؛ `searchField` يدعم `change` و`submit`؛ `timeline` يدعم `seek`؛ `sheet` و`overlay` يدعمان `dismiss`.
- `icon`, `text`, `image`, `progress`, `divider`, `spacer`, `videoSlot` لا تحمل Actions مباشرة حسب العقد.
- عند وجود `when: { "action": "..." }` أخفِ العنصر عندما لا يكون Action متاحًا. استخدم أيضًا بيانات الحالة المناسبة، ولا تعتمد على شرط Action وحده لإثبات وجود العنصر.
- لا تضف تفاعلًا بالضغط المطوّل إذا كان الوصول إليه ضروريًا؛ وفّر مسارًا عاديًا بالضغط أو OK في التلفاز.
- لا تستعمل `ui.set` لإجراء تغيير في بيانات التطبيق؛ هو فقط لحالة UI المحلية مثل فتح Sheet.

---

## 11) البيانات ومسارات Binding المعروفة

الجذور العامة:

- `app.*`, `env.*`, `ui.*`, `theme.*`, `event.*` متاحة عمومًا.
- `home.*` على `app.home` فقط.
- `player.*` على `player.native` فقط.
- `movies.*` على `movies.home`, `movies.section`, `media.detail`, `media.search`, `favorites`, `history`, `settings`, `movies.account` (لكن Android لا يملأ `movies.*` في `movies.account`؛ استخدم `account.*` هناك).
- `notifications.*` على `notifications` فقط (Runtime 1.3).
- `downloads.*` على `downloads` و`download.setup` فقط (Runtime 1.3)؛ الحقول تختلف بين الشاشتين.
- `resume.*` على `player.resume` فقط (Runtime 1.3).
- `live.*` على `live.main` و`live.subchannels` فقط.
- `account.*` على `app.settings`, `movies.account`, `settings`.
- `loading.*` على `app.loading` فقط.

ملاحظة تقنية: Parser يتحقق من جذر البيانات ومن توافق الشاشة. لا يعني ذلك أن كل اسم حقل جديد تحت الجذر سيُنتج قيمة. استخدم الحقول المدرجة هنا فقط، ولا تخترع leaf fields حتى لو لم يظهر لها خطأ مبكر في فحص الجذر.

### app.home

`home.time`, `home.date`, `home.hasUnread`، و`home.showThemes` (Runtime 1.4: true عند تشغيل «إظهار الثيمات» في لوحة الأدمن).

### app.settings

`account.code`, `account.hasCode`, `account.active`, `account.checked`, `account.status`, `account.deviceCount`, `account.maxDevices`, `account.devices`, `account.confirmLogout`, `account.items[] {id, label, subtitle, icon, danger}`.

### player.native

`player.title`, `player.subtitle`, `player.isPlaying`, `player.isBuffering`, `player.isLive`, `player.hasError`, `player.errorMessage`, `player.position`, `player.duration`, `player.buffered`, `player.progress`, `player.positionText`, `player.durationText`, `player.remainingText`, `player.playIcon`, `player.playIconIos`, `player.speed`, `player.resizeMode`, `player.hdrOn`, `player.hasEpisodes`, `player.hasNextEpisode`.

لا يوجد `player.qualityLabel` — كان موثقًا خطأً ولا يملؤه التطبيق؛ اعرض الجودة عبر زر `player.openTrackSelection` فقط. `player.resizeMode` إحدى `fit`, `fill`, `zoom`.

`player.playIcon` يعيد `play` أو `pause`، و`player.playIconIos` يعيد `iosPlay` أو `iosPause`.

### جميع شاشات الأفلام

`movies.nav.items[] {id, label, icon, selected}`.

### movies.home

- `movies.loading`, `movies.hasHero`.
- `movies.hero[] {id, title, backdrop, poster, meta, kindLabel, ratingText, hasRating, isUpcoming}`.
- `movies.rails[] {title, moreId, hasMore, items[] {id, title, poster, meta, kindLabel, ratingText, hasRating, isUpcoming}}`.
- `movies.hasHistory`, `movies.history[] {id, title, backdrop, episodeText, progress, hasProgress}`.
- `movies.studios[] {id, title, logo}`.
- `movies.genres[] {id, title, image}`.
- `movies.collections[] {id, title, backdrop}`, `movies.collectionsMoreId`.
- `movies.hasCreators`, `movies.creators[] {id, title, poster}`, `movies.creatorsMoreId`.

### movies.section

`movies.section.title`, `subtitle`, `overview`, `banner`, `loading`, `loadingMore`, `error`, `empty`, `canLoadMore`, `isRoot`, `isGrid`, `isRails`, `isCollection`, `isCollections`, `isCreators`, `isFavorite`, `favoriteId`, `showSort`, `sorts[] {id, label, selected}`, `showTabs`, `tabs[] {index, label, selected}`, `items[] {id, title, poster, backdrop, meta, rank, ratingText, hasRating}`, `rails[] {title, moreId, hasMore, items[]}`.

### media.detail

`movies.detail.id`, `title`, `subtitle`, `year`, `genre`, `duration`, `overview`, `poster`, `backdrop`, `meta`, `kind`, `kindLabel`, `rating`, `ratingText`, `hasRating`, `tags`, `seasonsCount`, `isUpcoming`, `releaseText`, `loading`, `ready`, `hasError`, `error`, `isFilm`, `isSeries`, `locked`, `lockedText`, `isFavorite`, `playLabel`, `canDownload` (اشرط به زر `media.download`), `notifications` (للعمل زر إشعارات/تنبيه نزول)، `notificationsOn`, `notificationsLabel`, `hasSeasons`, `seasons[] {number, title, selected, count}`, `season.number`, `season.title`, `season.count`, `season.ascending` (false بعد `media.reverseEpisodes`؛ الترتيب الافتراضي تصاعدي), `hasEpisodes`, `episodesLoading`, `episodes[] {season, number, title, label, overview, still, duration, locked, current}`, `hasSimilar`, `similar[] {...}`.

### media.search

`movies.search.query`, `hasQuery`, `loading`, `empty`, `hasResults`, `count`, `canLoadMore`, `filters[] {id, label, selected}`, `results[] {id, title, poster, meta, ratingText, hasRating}`, `suggestions[] {...}`.

### favorites

`movies.favorites.empty`, `hasItems`, `filters[] {id, label, selected}`, `items[] {id, title, poster, meta, ratingText, hasRating}`.

### settings (إعدادات الأفلام)

`movies.settings.items[] {id, label, subtitle, icon}`, `movies.settings.count`, `movies.settings.downloads`.

### live.main

`live.loading`, `live.hasError`, `live.error`, `live.source`, `live.count`, `live.categories[] {id, name, count, selected}`, `live.category.name`, `live.hasChannels`, `live.channels[] {id, name, image, hasImage, isPackage, locked}`.

### live.subchannels

`live.title`, `live.count`, `live.hasChannels`, `live.channels[]` بالحقول المتاحة للقناة.

### history (Runtime 1.3)

- `movies.title`, `movies.hasHistory`, `movies.historyEmpty`, `movies.historyEmptyText`, `movies.historyCount`, `movies.confirmClear`.
- `movies.history[] {id, title, subtitle, overview, poster, backdrop, year, rating, ratingText, hasRating, duration, genre, meta, kind, kindLabel, isFavorite, isCollection, isUpcoming, releaseText, seasonsCount, progress, hasProgress, episodeText}` — حتى 500 عنصر.

### notifications (Runtime 1.3)

- `notifications.title`, `count`, `hasItems`, `empty`, `emptyText`, `seriesCount`, `releaseCount`.
- `notifications.items[] {id, title, detail, kind, kindLabel, isSeries, isRelease, canOpen, openLabel, unfollowLabel}` — `kind` إحدى `series` أو `release`.

### downloads (Runtime 1.3)

- `downloads.title`, `tab` (`movies` أو `series`), `tabs[] {id, label, count, selected}`, `count`, `total`, `activeCount`, `hasItems`, `empty`, `emptyTitle`, `emptyText`.
- `downloads.items[] {id, title, episodeTitle, subtitle, episodeText, qualityLabel, poster, backdrop, status, statusText, isCompleted, isDownloading, isQueued, isFailed, isActive, progress, progressText, watchedProgress, hasWatched, error, subtitlesCount, sizeText}` — `status` إحدى `completed`, `downloading`, `queued`, `failed`؛ `progress` و`watchedProgress` بين 0 و1.

### download.setup (Runtime 1.3)

- `downloads.title`.
- `downloads.work {id, title, poster, backdrop, isMovie, kindText, note}`.
- `downloads.existing {has, id, qualityLabel, text}`.
- `downloads.resolving`, `qualitiesText`, `hasQualities`, `noSource`, `noSourceText`.
- `downloads.qualities[] {id, label, detail, server, height, is4k, warn, warnText, waiting}`.
- `downloads.subsSearching`, `subsText`, `arabicCount`, `englishCount`, `noArabic`, `noArabicText`, `waitingSubtitles`.

### player.resume (Runtime 1.3)

`resume.isMovie`, `resume.isEpisode`, `resume.title`, `resume.workTitle`, `resume.position` (ms), `resume.positionText`, `resume.message`, `resume.continueLabel`, `resume.restartLabel`.

Runtime 1.4: `resume.moreLabel` («المزيد»)، `resume.detailsLabel` («تفاصيل العمل»)، `resume.serversLabel` («اختيار السيرفر»)، `resume.exitLabel` («رجوع»)، `resume.hasDetails`, `resume.sourcesReady`, `resume.loadingSources`, `resume.serverCount`.

### movies.account (Runtime 1.3)

`account.title`, `status`, `checked`, `active`, `code`, `hasCode`, `expiryText`, `hasExpiry`, `daysLeft` (‎-1 عند عدم المعرفة), `daysLeftText`, `devices`, `deviceCount`, `maxDevices`, `device`, `deviceId`, `rows[] {id, label, value, icon}` و`items[]` بنفس المحتوى.

لا تستخدم بيانات `movies.*` في شاشة بث، ولا `player.*` في شاشة الحساب، ولا بيانات شاشة لم يعلنها العقد.

---

## 12) قواعد الهاتف والتابلت وAndroid TV والريموت

- Android يحدد `formFactor` بهذه الأولوية:
  1. `tv` إذا تحقق **أي** شرط: وضع واجهة التلفاز (`UI_MODE_TYPE_TELEVISION`)، أو ميزة `android.software.leanback`، أو ميزة `android.hardware.type.television`، أو **عدم وجود شاشة لمس** (`android.hardware.touchscreen` غير معلنة). الشرط الأخير يلتقط أجهزة TV Box العامة التي تعمل بنسخة Android الهاتف ولا تعلن ميزات التلفاز (Runtime 1.4؛ قبلها كانت هذه الأجهزة تُصنَّف `tablet` أو `phone`).
  2. وإلا `tablet` إذا كان أصغر بُعد للشاشة ≥600dp.
  3. وإلا `phone`.
- لذلك TV Box = `tv` في Runtime 1.4، ويأخذ Variant التلفاز و`lowPerformance = true`. TV Box يعلن شاشة لمس (نادر) يبقى `tablet`/`phone`، فاجعل Variant التابلت الأفقي قابلًا للاستخدام بالريموت أيضًا (تركيز واضح، `requestFocus`).
- الشرط في `when`: `{ "formFactor": "tv" }` يكفي للتلفاز وTV Box؛ لا تكتب شرطًا على اسم الجهاز.
- Orientation تكون `landscape` إذا كان العرض أكبر من الارتفاع، وإلا `portrait`.
- `lowPerformance` يكون true على التلفاز أو جهاز منخفض الذاكرة وفق كود التطبيق. صمم واجهة خفيفة على التلفاز ولا تعتمد على Blur وظلال ثقيلة.
- كل عنصر قابل للضغط يجب أن يكون واضح التركيز بالريموت. استخدم `focusBorder` كائنًا و/أو `focusBackground` مع `focusScale` بين 1.03 و1.08.
- استخدم `requestFocus: true` على أول عنصر منطقي في الشاشة، وليس على عدة عناصر متنافسة.
- عناصر التلفاز كبيرة وواضحة؛ استخدم حجم أيقونة `iconButton` لا يقل عادة عن 56dp ونصًا أساسيًا لا يقل عادة عن 16sp/DP وفق تصميم الشاشة.
- حافظ على هوامش آمنة تقارب 48dp في واجهة التلفاز.
- لا تعتمد على Swipe أو Long Press فقط؛ يجب أن يكون كل مسار أساسي قابلًا للوصول عبر الأسهم وOK/Back.
- رتب العناصر في صفوف وأعمدة واضحة حتى ينتقل التركيز منطقيًا.
- لا تضع عناصر قابلة للتركيز داخل طبقة مخفية بصريًا؛ أول ضغطة في المشغل يجب أن تُظهر لوحة التحكم دون نقل التركيز إلى عنصر غير ظاهر.
- `sheet` و`overlay` المفتوحان يجب أن يدعما `dismiss`، وأن يكون الرجوع قادرًا على إغلاقهما وفق سلوك Runtime.
- لا تكرر نفس تخطيط الهاتف على التلفاز مع تكبيره فقط عندما يتطلب الوصف هيكلًا مختلفًا.

---

## 13) player.native — الهيكل المطلوب

**تحذير خلفية الجذر:** على Android لا يُرسم الفيديو داخل `videoSlot`؛ الفيديو سطح أصلي تحت الثيم، و`videoSlot` مساحة فارغة شفافة. واجهة `player.native` تُرسم **فوق** الفيديو فقط أثناء ظهور أزرار التحكم. لذلك:

- لا تضع `background` صلبًا (معتمًا) على جذر `player.native` ولا على طبقة بملء الشاشة: سيغطي الفيديو كاملًا كلما ظهرت الأزرار.
- للتظليل استخدم تدرجات شفافة جزئيًا في الأعلى والأسفل فقط (مثل `#CC000000` إلى `transparent`)، أو لونًا بشفافية ≤ 40% (`#66000000`).
- القوائم/الأوراق (`sheet`) يمكن أن تكون معتمة لأنها تغطي جزءًا فقط.

استخدم جذر `stack`، ويكون ترتيب الطبقات:

1. `videoSlot` مرة واحدة في أسفل طبقات المشغل (أول عنصر في stack وفق بنية المشغل المطلوبة).
2. طبقة ظل خلفية/تدرج.
3. الشريط العلوي.
4. أزرار التحكم الوسطية.
5. الخط الزمني ومعلومات الزمن.
6. شريط إجراءات المشغل.
7. Sheet «المزيد» عند فتحه.

المحتوى:

- أعلى: زر رجوع `player.back`، ثم `{{player.title}}` و`{{player.subtitle}}`.
- الوسط: `player.seekBy` بقيمة `ms: -10000`، زر `player.playPause` بأيقونة `{{player.playIconIos}}` أو أيقونة مسجلة، ثم `player.seekBy` بقيمة `ms: 10000`.
- مؤشر التحميل عند `player.isBuffering` اختياري. إن رسمته، اضبط `tokens.ui.player.buffering` وفق القسم 7.5 حتى لا يظهر مع دائرة التطبيق الأصلية. إن لم ترسمه، تظهر الدائرة الأصلية بلون `bufferingColor` أو `accent`.
- Timeline مربوط إلى `player.position`, `player.duration`, `player.buffered`، مع حدث `seek` ينفذ `player.seekTo` باستخدام `{{event.value}}` كقيمة خام.
- أظهر الوقت الحالي والمدة/المتبقي باستخدام الحقول المسجلة.
- إجراءات: الترجمات، الجودة/الصوت، الحلقات (عند إتاحة `player.openEpisodes`)، تغيير ملء الشاشة، والمزيد.
- ورقة «المزيد» تستخدم `ui.set` لفتح `ui.sheet=more`، وتضم الإجراءات المتاحة فقط: السيرفرات الاحتياطية، القنوات، مصدر الصوت، الحلقة التالية، السرعة، PiP، HDR، ومعلومات الخطأ (القفل غير متاح على Android).
- استخدم `layoutDirection: "ltr"` على صف الوقت والتحكم الأوسط حتى يبقى الترجيع يسارًا والتقديم يمينًا.
- لا تضع Action على مكوّن لا يدعم الحدث الذي تستخدمه.

أنشئ ثلاثة تخطيطات:

1. Variant التلفاز أولًا: لوحة ريموت كبيرة وموزعة بوضوح.
2. Variant landscape للهاتف الأفقي/التابلت: توزيع عريض.
3. Root للهاتف العمودي: أزرار ملائمة للمس وارتفاع الشاشة.

لا تجعل قائمة المشغل الخاصة بالتطبيق نفسها جزءًا من JSON؛ قوائم الجودة والصوت والترجمة والسيرفرات والحلقات تبقى Native وتُلون عبر `tokens.ui.dialog`.

---

## 14) أفضل الممارسات وجودة التصميم

- كل شاشة يجب أن يكون لها هيكل واضح وخلفية ومحتوى قابل للتمرير عند الحاجة.
- في شاشات الأفلام، استخدم `repeat movies.nav.items` عند الحاجة إلى شريط التنقل، واربطه بـ `nav.openTab { "tab": "{{t.id}}" }`.
- شريط التنقل يكون سفليًا أو Dock للهاتف، وجانبيًا أو علويًا للتلفاز حسب الوصف.
- احترم `movies.hiddenTabs` و`tabOrder` و`settings.hidden` و`order` من خلال Tokens، ولا تعرض تبويبًا مخفيًا.
- تعامل مع حالات التحميل والفراغ والخطأ وفق البيانات الموجودة. لا تخترع `empty` أو `hasError` في شاشة لا توفر تلك البيانات.
- اللغة العربية RTL افتراضيًا. استخدم LTR موضعيًا للأرقام والوقت والتحكم عند الحاجة.
- لا تستخدم صورًا ثابتة محل بيانات ديناميكية.
- اجعل اتجاه الصور وfit مناسبًا: Poster عمودي، Backdrop أفقي، Channel logo حسب نسبة المصدر.
- راعِ `reducedMotion` و`lowPerformance` لتقليل الحركة والضبابية عند الحاجة.
- لا تستخدم خصائص غير موجودة في الكتالوج، حتى لو كانت معروفة في CSS أو Jetpack Compose أو Flutter.
- لا تستخدم عناصر HTML أو CSS أو JavaScript؛ هذا Runtime JSON Native.
- لا تحول أسماء properties من CamelCase إلى snake_case أو العكس.
- لا تجعل `root` أو الـ variants فارغة أو ناقصة بهدف اجتياز JSON فقط؛ يجب أن تعرض تخطيطًا فعليًا.

---

## 15) إنشاء ZIP والبصمات دون GitHub أو أداة المشروع

هذا القسم مقصود ليعمل حتى لو لم يكن لدى الذكاء الاصطناعي أي وصول إلى مستودع APiX أو إلى `build_theme.py`. لا تطلب من المستخدم تنزيل أداة المشروع. استخدم Python القياسي إن كان التنفيذ المحلي متاحًا.

### 15.1 ترتيب البناء الصحيح

1. أنشئ مجلد مصدر نظيفًا يحتوي فقط `manifest.json`, `tokens.json`, `screens/`, `assets/`, `previews/`، ومجلد `integrity/` عند الحاجة.
2. تأكد أن كل JSON نهائي وسليم.
3. احسب الحجم الفعلي لكل Asset.
4. احسب أبعاد كل صورة/أيقونة فعليًا. لا تخمّن أبعادها.
5. حدّث `manifest.assets[].bytes`, و`width`, و`height` من الملفات الفعلية.
6. أعد كتابة `manifest.json` النهائي قبل حساب checksums.
7. احسب SHA-256 لكل ملف خارج `integrity/`.
8. أنشئ `integrity/checksums.json`.
9. اضغط كل الملفات من جذر الحزمة مباشرةً، دون مجلد أب ودون إدخالات مجلدات اختيارية.
10. افتح ZIP الناتج وتحقق من قائمته، ثم أعد حساب checksums من محتوى ZIP نفسه وقارنها.
11. احسب SHA-256 خارجيًا لملف ZIP النهائي.

**أي تعديل بعد الخطوة 7 يُلزم بإعادة الخطوات 6–11 بالكامل.**

### 15.2 قواعد البصمات

- `checksums.json` يحتوي `{ "algorithm": "sha256", "files": {...} }` فقط في الحزمة غير الموقعة.
- قائمة `files` تغطي كل الملفات خارج `integrity/`، بما فيها Manifest وTokens والشاشات والصور والخطوط والمعاينات.
- لا تضع `integrity/checksums.json` ولا `integrity/signature.ed25519` ضمن `files`.
- لا تضع البصمة الخارجية للـ ZIP داخل checksums الداخلية.
- SHA-256 لا يحتاج مفتاحًا ولا كلمة مرور ولا تشفيرًا.
- التوقيع Ed25519 خيار منفصل، ولا يُنشأ دون مفتاح ناشر رسمي موثوق. لا تخترع المفتاح أو Key ID.

### 15.3 كود بناء مستقل يمكن تشغيله كما هو

إذا كانت لديك إمكانية تشغيل Python، استخدم الكود التالي أو ما يكافئه بدقة. لا تضف هذا السكربت إلى ZIP؛ هو أداة بناء خارجية فقط. يدعم PNG وJPEG وWebP لحساب الأبعاد، ويستخدم مكتبات Python القياسية فقط.

```python
from pathlib import Path
import hashlib, json, os, re, struct, stat, zipfile

SCREEN_RE = re.compile(r"^screens/[a-z0-9][a-z0-9.-]{0,60}\.json$")
ASSET_RE = re.compile(r"^assets/(images|icons|fonts)/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\.(png|jpg|jpeg|webp|ttf|otf)$")
PREVIEW_RE = re.compile(r"^previews/[a-z0-9-]{1,40}\.(png|jpg|webp)$")
ROOT_FILES = {"manifest.json", "tokens.json"}
MAX_ZIP = 32 * 1024 * 1024
MAX_ENTRIES = 400
MAX_FILE = 4 * 1024 * 1024
MAX_JSON = 512 * 1024
MAX_TOTAL = 48 * 1024 * 1024
MAX_ASSETS = 24 * 1024 * 1024


def image_size(data: bytes):
    # PNG
    if data.startswith(b"\x89PNG\r\n\x1a\n") and len(data) >= 24:
        return struct.unpack(">II", data[16:24])

    # JPEG: walk marker segments and read a valid Start Of Frame marker.
    if data.startswith(b"\xff\xd8"):
        i = 2
        while i + 4 <= len(data):
            if data[i] != 0xFF:
                i += 1
                continue
            while i < len(data) and data[i] == 0xFF:
                i += 1
            if i >= len(data):
                break
            marker = data[i]
            i += 1
            if marker in (0xD8, 0xD9, 0x01) or 0xD0 <= marker <= 0xD7:
                continue
            if i + 2 > len(data):
                break
            seg_len = int.from_bytes(data[i:i+2], "big")
            if seg_len < 2 or i + seg_len > len(data):
                break
            # Baseline/progressive/lossless SOF family used by common JPEGs.
            if marker in (0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF):
                if seg_len < 7:
                    break
                height = int.from_bytes(data[i+3:i+5], "big")
                width = int.from_bytes(data[i+5:i+7], "big")
                return width, height
            i += seg_len

    # WebP (RIFF container). Supports VP8X, VP8, and VP8L bitstreams.
    if len(data) >= 30 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        pos = 12
        while pos + 8 <= len(data):
            kind = data[pos:pos+4]
            size = int.from_bytes(data[pos+4:pos+8], "little")
            off = pos + 8
            chunk = data[off:off+size]
            if len(chunk) < size:
                break
            if kind == b"VP8X" and size >= 10:
                width = 1 + int.from_bytes(chunk[4:7], "little")
                height = 1 + int.from_bytes(chunk[7:10], "little")
                return width, height
            if kind == b"VP8 " and size >= 10 and chunk[3:6] == b"\x9d\x01\x2a":
                width = int.from_bytes(chunk[6:8], "little") & 0x3FFF
                height = int.from_bytes(chunk[8:10], "little") & 0x3FFF
                return width, height
            if kind == b"VP8L" and size >= 5 and chunk[0] == 0x2F:
                b1, b2, b3, b4 = chunk[1:5]
                width = 1 + b1 + ((b2 & 0x3F) << 8)
                height = 1 + ((b2 >> 6) & 0x03) + (b3 << 2) + ((b4 & 0x0F) << 10)
                return width, height
            pos = off + size + (size & 1)
    return None


def allowed_path(rel: str):
    if rel in ROOT_FILES:
        return True
    if SCREEN_RE.fullmatch(rel) or ASSET_RE.fullmatch(rel) or PREVIEW_RE.fullmatch(rel):
        return True
    return False


def sha256(data: bytes):
    return hashlib.sha256(data).hexdigest()


def build_theme(source_dir: str, output_zip: str):
    src = Path(source_dir).resolve()
    out = Path(output_zip).resolve()
    if not src.is_dir():
        raise SystemExit(f"source folder does not exist: {src}")
    if src == out or src in out.parents:
        # output must not be written inside the source directory, or it may be included.
        raise SystemExit("write the ZIP outside the source folder")

    manifest_path = src / "manifest.json"
    tokens_path = src / "tokens.json"
    if not manifest_path.is_file() or not tokens_path.is_file():
        raise SystemExit("manifest.json and tokens.json are required at the source root")

    # No symlinks and no unapproved files. Existing checksums are regenerated.
    collected = {}
    for p in src.rglob("*"):
        if p.is_symlink():
            raise SystemExit(f"symbolic link is forbidden: {p}")
        if not p.is_file():
            continue
        rel = p.relative_to(src).as_posix()
        if rel.startswith("integrity/"):
            if rel not in ("integrity/checksums.json",):
                raise SystemExit(f"unexpected integrity file (signature needs a trusted signing workflow): {rel}")
            continue
        if not allowed_path(rel):
            raise SystemExit(f"file/path not allowed in theme ZIP: {rel}")
        data = p.read_bytes()
        if not data:
            raise SystemExit(f"empty file is forbidden: {rel}")
        if len(data) > (MAX_JSON if rel.endswith(".json") else MAX_FILE):
            raise SystemExit(f"file too large: {rel} ({len(data)} bytes)")
        collected[rel] = data

    manifest = json.loads(collected["manifest.json"].decode("utf-8"))
    if not isinstance(manifest, dict):
        raise SystemExit("manifest.json must be a JSON object")
    # Every declared screen and preview must physically exist.
    screens = manifest.get("screens", [])
    if not isinstance(screens, list) or not screens:
        raise SystemExit("manifest.screens must be a non-empty list")
    for screen in screens:
        if not isinstance(screen, dict) or not isinstance(screen.get("file"), str):
            raise SystemExit("each manifest.screens entry must contain a file path")
        if not SCREEN_RE.fullmatch(screen["file"]) or screen["file"] not in collected:
            raise SystemExit(f"declared screen file missing or invalid: {screen.get('file')}")
    previews = manifest.get("previews", [])
    if not isinstance(previews, list):
        raise SystemExit("manifest.previews must be a list")
    for preview in previews:
        if not isinstance(preview, str) or not PREVIEW_RE.fullmatch(preview) or preview not in collected:
            raise SystemExit(f"declared preview missing or invalid: {preview}")

    assets = manifest.get("assets", [])
    if not isinstance(assets, list):
        raise SystemExit("manifest.assets must be a list")
    asset_total = 0
    seen_assets = set()
    for asset in assets:
        if not isinstance(asset, dict):
            raise SystemExit("each manifest.assets entry must be an object")
        path = asset.get("path")
        if not isinstance(path, str) or path not in collected:
            raise SystemExit(f"declared asset missing from source: {path}")
        if path in seen_assets:
            raise SystemExit(f"duplicate asset declaration: {path}")
        seen_assets.add(path)
        data = collected[path]
        size = len(data)
        asset_type = asset.get("type")
        if asset_type not in ("image", "icon", "font"):
            raise SystemExit(f"invalid asset type for {path}: {asset_type}")
        asset["bytes"] = size
        asset_total += size
        if asset_type != "font":
            dims = image_size(data)
            if not dims:
                raise SystemExit(f"could not read image dimensions: {path}")
            width, height = dims
            if not (1 <= width <= 4096 and 1 <= height <= 4096):
                raise SystemExit(f"image dimensions outside 1..4096: {path} ({width}x{height})")
            asset["width"], asset["height"] = width, height
        else:
            asset.pop("width", None)
            asset.pop("height", None)
    packaged_asset_files = {name for name in collected if name.startswith("assets/")}
    if packaged_asset_files != seen_assets:
        extra = sorted(packaged_asset_files - seen_assets)
        missing = sorted(seen_assets - packaged_asset_files)
        raise SystemExit(f"manifest.assets must exactly cover packaged assets; unlisted={extra}, missing={missing}")
    if asset_total > MAX_ASSETS:
        raise SystemExit(f"declared assets exceed 24MB: {asset_total} bytes")

    # Unsigned local package: keep checksums path, remove optional signature metadata.
    integrity = manifest.setdefault("integrity", {})
    integrity["checksums"] = "integrity/checksums.json"
    for key in ("signature", "publisherKeyId", "algorithm"):
        integrity.pop(key, None)
    collected["manifest.json"] = (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")

    sums = {
        "algorithm": "sha256",
        "files": {name: sha256(data) for name, data in sorted(collected.items())}
    }
    sums_bytes = (json.dumps(sums, ensure_ascii=False, indent=2, sort_keys=True) + "\n").encode("utf-8")
    collected["integrity/checksums.json"] = sums_bytes

    if len(collected) > MAX_ENTRIES:
        raise SystemExit(f"too many ZIP files: {len(collected)} > {MAX_ENTRIES}")
    if sum(len(v) for v in collected.values()) > MAX_TOTAL:
        raise SystemExit("expanded ZIP exceeds 48MB")

    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9, allowZip64=False) as zf:
        for rel, data in sorted(collected.items()):
            zi = zipfile.ZipInfo(rel, date_time=(2026, 1, 1, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.create_system = 3
            zi.external_attr = (stat.S_IFREG | 0o644) << 16
            zf.writestr(zi, data)

    if out.stat().st_size > MAX_ZIP:
        out.unlink(missing_ok=True)
        raise SystemExit("compressed ZIP exceeds 32MB")

    # Re-open the ZIP and independently verify entries and the checksum table.
    with zipfile.ZipFile(out, "r") as zf:
        infos = zf.infolist()
        if len(infos) > MAX_ENTRIES:
            raise SystemExit("ZIP entry count exceeds 400")
        names = [i.filename for i in infos]
        if len({n.lower() for n in names}) != len(names):
            raise SystemExit("duplicate or case-colliding ZIP paths")
        if any(not allowed_path(n) and n != "integrity/checksums.json" for n in names):
            raise SystemExit("ZIP contains an unapproved path")
        if any(i.file_size == 0 for i in infos):
            raise SystemExit("ZIP contains an empty file")
        if any(i.file_size > (MAX_JSON if i.filename.endswith(".json") else MAX_FILE) for i in infos):
            raise SystemExit("ZIP contains a file above its size limit")
        check_obj = json.loads(zf.read("integrity/checksums.json").decode("utf-8"))
        actual_names = {n for n in names if not n.startswith("integrity/")}
        if set(check_obj.get("files", {})) != actual_names:
            raise SystemExit("checksums coverage does not exactly match ZIP contents")
        for name in actual_names:
            if check_obj["files"].get(name) != sha256(zf.read(name)):
                raise SystemExit(f"checksum mismatch after ZIP creation: {name}")
        for info in infos:
            if info.file_size > 64 * 1024 and info.compress_size > 0:
                if info.file_size / info.compress_size > 120:
                    raise SystemExit(f"ZIP compression ratio exceeds 120: {info.filename}")

    zip_hash = sha256(out.read_bytes())
    print(f"ZIP: {out}")
    print(f"Files: {len(collected)}")
    print(f"Bytes: {out.stat().st_size}")
    print(f"SHA-256: {zip_hash}")


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description="Build a self-contained APiX Runtime 1.4.0 theme ZIP")
    parser.add_argument("source_dir")
    parser.add_argument("output_zip")
    args = parser.parse_args()
    build_theme(args.source_dir, args.output_zip)
```

**ملاحظات تشغيلية على السكربت:**

- شغّله من خارج مجلد المصدر، مثل: `python3 build_apix_theme.py ./my-theme ./dist/my-theme.zip`.
- لا تضع السكربت نفسه داخل مجلد الثيم أو ZIP.
- السكربت ينشئ حزمة محلية غير موقعة. لا يضيف توقيع Ed25519.
- يحسب أبعاد PNG وJPEG وWebP بدل تخمينها.
- بعد تشغيله، افتح الملف الناتج وتأكد أن كل الملفات في جذر المسارات المسموحة.
- إذا لم تكن بيئة التنفيذ تسمح بتشغيل Python أو إنشاء ملفات، فلا تدّعِ أنك أنشأت ZIP؛ وضّح القيد.

## 16) الفحص الذاتي قبل التسليم — لا تتجاوز أي مرحلة

### A. الفحص البنيوي للـ ZIP

- افتح ZIP وأظهر قائمة الملفات كاملة.
- تحقق من أن Manifest وTokens وملفات الشاشات والأصول في الجذر الصحيح.
- تحقق من عدم وجود مجلد أب أو ملف غير مسموح.
- تحقق من عدم وجود أسماء مكررة أو اختلاف حالة أحرف يسبب collision.
- تحقق من حدود الحجم وعدد الملفات وطريقة الضغط.
- تحقق من عدم وجود ZIP64 أو ملفات مشفرة أو روابط رمزية أو ملفات فارغة.
- تحقق من أن الملفات المعلنة موجودة وأن لا توجد ملفات زائدة.

### B. Manifest

- JSON صالح.
- المفاتيح لا تتجاوز القائمة المعتمدة.
- themeId وversion وminRuntime صحيحة.
- كل Screen ID مسموح وملفه مطابق.
- requiredComponents وrequiredActions لا تحتوي عناصر مخترعة.
- Capability requirements صحيحة ولا تفرض قدرة غير مضمونة كـ hard.
- كل Asset له type وbytes وأبعاد صحيحة.
- كل Preview مساره صحيح والملف موجود.
- missingScreen وintegrity وplatformOverrides صحيحة.

### C. Tokens

- JSON صالح.
- لا توجد Bindings داخل Tokens.
- العمق والنص ضمن الحدود.
- كل Token مرجوع إليه موجود.
- كل font file موجود.
- كل مفتاح UI مستخدم معروف لـ `ApixSkin`.
- لا تخلط `ui.dialog.focusBorder` (لون) مع `node.props.focusBorder` (كائن Border).

### D. كل شاشة وكل عقدة وكل Variant

- المفاتيح العليا للشاشة والعقدة صحيحة فقط.
- `screen` يطابق Manifest.
- كل Node ID صحيح وفريد داخل الشجرة.
- المكونات كلها موجودة في ThemeCatalogue.
- كل property موجودة في COMMON أو في خصائص نوع المكوّن.
- كل property من النوع الصحيح والقيمة ضمن المدى.
- `border`, `focusBorder`, `selectedBorder` كائنات صحيحة.
- `focusBackground` و`selectedBackground` لون/تدرج وليسا كائن Border.
- لا تضع `iconSize` أو `iconColor` في مكوّن لا يدعمه.
- لا تضع children في مكوّن لا يقبلها.
- كل حدث مسموح في نوع المكوّن.
- كل Action معروف ومسموح في الشاشة وArgs مطابقة تمامًا.
- كل Binding صالح وجذره متاح في الشاشة وحقوله من القسم 11.
- كل when يحتوي عاملًا واحدًا فقط وبنية صحيحة.
- كل repeat صالح والـ alias والـ limit ضمن الحدود.
- كل Token وكل Asset reference موجود.
- عدد العقد والعمق ضمن الحدود.
- كل Variants تم فحصها، وليس Root الافتراضي فقط.

### D2. تغطية الشاشات والرسم الجزئي

- اذكر قائمة الشاشات التي صممتها مقابل الـ 17 شاشة الموصى بها، وأي شاشة تُركت عمدًا للتصميم الأصلي.
- `fallbackBehavior.missingScreen` = `classic`.
- `minRuntime` = `1.4.0` إذا استُخدمت Actions/حقول 1.4، و`1.3.0` لإضافات 1.3.
- لا `background` معتم على جذر `player.native`.
- زر `app.openThemes` وأزرار `resume.openDetails`/`resume.openServers` مشروطة بـ `when: { "action": ... }`.
- لا `crop` في `fit`، ولا `iconName`، ولا `player.qualityLabel`، ولا `angle`.
- لا توجد ملفات شاشة لـ `live.search` أو `player.hybrid` أو `app.loading`.
- كل Action في الشاشات الجديدة من القائمة المسموحة لتلك الشاشة تحديدًا (مثلًا `downloads.start` في `download.setup` فقط، و`downloads.retry` في `downloads` فقط).
- لا تعتمد على الرسم الجزئي لتمرير شاشة معطوبة: إن ظهر `SCREEN_SKIPPED` في تقرير الاستيراد فأصلح الشاشة.

### E. توافق التلفاز

- جميع عناصر الضغط الأساسية قابلة للتركيز.
- كل عنصر مهم له focusBorder كائن و/أو focusBackground.
- لا توجد أهداف لمس صغيرة جدًا.
- مسار الأسهم منطقي.
- Variant التلفاز يسبق landscape.
- لا يوجد عنصر قابل للتركيز داخل طبقة مخفية.
- الشاشة قابلة للاستخدام بالريموت دون لمس.

### F. فحص بصري حقيقي

- أنشئ معاينات `previews/home.jpg` و`previews/player.jpg` إن أمكن.
- يجب أن تعكس المعاينة JSON الناتج وتخطيطاته الفعلية، لا أن تكون صورة تسويقية غير مرتبطة.
- إن لم يوجد Renderer حقيقي، سمّها بوضوح Mockup ولا تدّعِ أنها Screenshot من التطبيق.
- افحص كل الشاشات، وليس الرئيسية فقط.
- افحص الهاتف العمودي والأفقي والتابلت والتلفاز.
- تأكد أن العناصر لا تتداخل ولا تختفي بسبب RTL أو اختلاف نسبة الشاشة.

### G. فحص قبول Runtime

في التطبيق، عملية الاستيراد تمر عمليًا بمراحل منفصلة:

1. `ThemeZip.extract`: ZIP، أسماء الملفات، الأمان، فك الضغط وفحص نوع المحتوى.
2. `ThemeIntegrity.verify`: اكتمال checksums ومطابقتها، والتوقيع عند وجوده.
3. `ThemePackageParser.parse`: Manifest وTokens والشاشات والخصائص والـ Actions والـ Bindings والـ Conditions.
4. بعد نجاح الاستيراد، يجب فحص التفعيل والرسم لأول Frame؛ فقد ينجح الاستيراد ثم يفشل Render أو يحدث rollback.

فحص واجهة رفع الملفات في الموقع أو قراءة Manifest بسرعة ليس بديلًا عن فحص Android Runtime. لا تدّعِ أن الحزمة قُبلت لمجرد أن أداة الرفع قرأتها أو أن JSON صالح.

إذا توفر التطبيق أو Validator مطابق:

- استورد الملف.
- احتفظ بتقرير النجاح/الفشل كاملًا.
- أصلح كل خطأ في موضعه.
- بعد أي تعديل، أعد تشغيل البناء وحساب checksums.
- أعد الاستيراد بعد كل إصلاح.
- اختبر تفعيل الثيم والتنقل والرسم الفعلي.

إذا لم يتوفر التطبيق أو Validator المطابق، صرّح بوضوح: «تم الفحص الساكن فقط، ولم يتم تأكيد الاستيراد داخل Runtime الفعلي».

---

## 17) تحليل أخطاء Validator السابقة ومنع تكرارها

يجب على الذكاء الاصطناعي أن يتعامل مع تقرير Validator كما يلي:

- `PROPERTY_VALUE`: افحص نوع القيمة المطلوبة لهذه الخاصية في `ThemeCatalogue.kt`؛ لا تعالج المشكلة بتغيير اللون فقط.
- `UNKNOWN_PROPERTY`: الخاصية غير موجودة في COMMON ولا في خصائص ذلك المكوّن؛ احذفها أو استبدلها بخاصية مسجلة، ولا تضفها إلى المحرك من داخل الثيم.
- `UNKNOWN_COMPONENT`: نوع المكوّن غير مدعوم؛ استبدله بمكوّن مسجل.
- `UNKNOWN_EVENT`: الحدث غير مدعوم في نوع المكوّن.
- `UNKNOWN_ACTION` أو `ACTION_SCREEN`: Action غير مسجل أو غير مسموح على هذه الشاشة.
- `ACTION_ARGS`: Args غير صحيحة أو ناقصة أو زائدة أو بنوع غير متوافق.
- `UNKNOWN_DATA` أو `DATA_SCREEN`: جذر البيانات غير معروف أو غير متاح على هذه الشاشة.
- `BINDING`: صيغة Binding أو المسار أو الفلتر غير صحيح.
- `TOKEN_MISSING`: مرجع Token غير موجود.
- `ASSET_MISSING`, `ASSET_SIZE`, `ASSET_DIMENSIONS`: أصل غير موجود أو أبعاده/حجمه المعلن غير مطابق.
- `INTEGRITY_COVERAGE`, `CHECKSUM`, `INTEGRITY_ALGO`: أعد توليد checksums بالطريقة الرسمية بعد تثبيت جميع الملفات.
- `SCREEN_SKIPPED` (تحذير، Runtime 1.3): شاشة تجاهلها المحرك لعطب فيها وتبقى أصلية؛ اقرأ الأخطاء المرفقة بها وأصلحها.
- `NO_USABLE_SCREENS`: كل الشاشات معطوبة؛ أصلح الأخطاء المذكورة معه.
- `ZIP_FILE_NOT_ALLOWED`, `ZIP_PATH`, `ZIP_DUPLICATE`, `ZIP64`, `ZIP_BOMB`: أصلح بنية ZIP ولا تكتفِ بإعادة ضغط الملف كما هو.

لا تكتفِ بإصلاح أول رسالة. يجب فحص جميع الرسائل في التقرير، ثم إعادة فحص الحزمة كلها بحثًا عن نفس النمط في كل الشاشات والـ variants.

---

## 18) طريقة التسليم النهائية

1. جهّز مجلد مصدر نظيفًا يحتوي فقط على الملفات المسموحة.
2. اكتب `manifest.json` و`tokens.json` وجميع ملفات الشاشات.
3. أضف الأصول المحلية اللازمة فقط.
4. تحقق من جميع أنواع القيم والأيقونات والـ Actions وBindings والـ Variants.
5. استخدم كود البناء المستقل في القسم 15 أو مكافئًا يطبق القواعد نفسها؛ لا تعتمد على وجود GitHub أو أداة المشروع.
6. افتح ZIP النهائي وتحقق من قائمته ومحتواه.
7. تحقق من كل SHA-256 داخليًا.
8. احسب SHA-256 خارجيًا للـ ZIP النهائي.
9. سلّم ملف ZIP واحدًا باسم `<theme-name>.zip`.
10. اذكر الشاشات التي صممت، الألوان، الاختلافات بين الهاتف والتابلت والتلفاز، عدد الملفات وحجم ZIP، نتيجة الفحص، وهل تم اختباره داخل التطبيق فعلًا.

يجب ألا تسلّم ملفات بناء وسيطة أو أكثر من ZIP نهائي إلا إذا طلبت ذلك.

---

## 19) وضع التشغيل المستقل — تعليمات لا يجوز تجاوزها

هذه التعليمات موجهة إلى أي ذكاء اصطناعي لا يملك أي ملف آخر ولا صلاحية GitHub:

1. لا تطلب مستودع APiX أو ملفات Kotlin أو APK أو `cineglass-premium.zip`.
2. لا تقل إنك لا تستطيع فهم المحرك دون الملفات؛ عقد Runtime 1.4.0 موضّح بالكامل في الأقسام السابقة.
3. لا تختصر هذا المستند عند التنفيذ؛ ارجع إلى جداول المكونات والخصائص والأحداث وActions والبيانات في كل شاشة.
4. لا تعتمد على أمثلة JSON وحدها؛ الأمثلة توضيحية، والقواعد والقيود المكتوبة هي العقد.
5. لا تستخدم أي ميزة خارج القوائم حتى لو كانت شائعة في Android أو Netflix أو iOS أو CSS.
6. إذا لم يذكر المستند وظيفة زر أو مسار بيانات أو Action، لا تخترعها. أزل الزر أو اجعله عنصرًا غير تفاعلي إذا كان وجوده بصريًا فقط مناسبًا.
7. يجب أن تنتج تصميمًا كاملًا من الصفر لكل الشاشات السبع عشرة الموصى بها في القسم 4، لا مجرد Home وPlayer.
8. يجب أن تصمم Root وVariants وتراعي كل formFactor، مع اختلاف بنيوي حقيقي عندما يحتاج الجهاز لذلك.
9. يجب أن تربط كل عنصر تفاعلي بوظيفته المسجلة الصحيحة. اترك العناصر غير المدعومة خارج الواجهة.
10. يجب أن تسلّم ZIP واحدًا نهائيًا فقط، وبجواره في الرد نصًا مختصرًا يتضمن بصمة ZIP الخارجية ونتيجة الفحص وحدود الاختبار. لا تضف ملفات عمل داخل ZIP.
11. عند عدم توفر Validator أو التطبيق، قل بوضوح: «تم الفحص الساكن وفق مواصفة Runtime 1.4.0، ولم يتم تأكيد الاستيراد داخل التطبيق الفعلي».

### ما يجب أن يكون مكتملًا في كل شاشة

- الخلفية والهيكل الكامل.
- Header أو Toolbar عند الحاجة.
- المحتوى الرئيسي وحالاته.
- عناصر البيانات المتكررة مع Repeat صحيح.
- Actions لكل زر.
- شروط إظهار العناصر وفق البيانات والقدرات.
- التنقل والرجوع.
- معالجة Empty / Loading / Error حيث تتوفر حقولها.
- دعم RTL/LTR.
- Variants للهاتف والتابلت والتلفاز.
- Focus والريموت على التلفاز.
- ألوان Tokens للشاشات الأصلية Native التي لا يدعمها JSON.
- مراجعة كل عقدة وخاصية وBinding وAction قبل الضغط.

---

## 20) وصف التصميم المطلوب — يكتبه المستخدم في كل مرة

**الآن صمّم لي ثيمًا بهذا الوصف:**

[اكتب هنا وصف الشكل المطلوب بالتفصيل. هذا الجزء وحده يحدد الهوية البصرية للثيم. لا تفترض أي أسلوب لم أذكره.]
