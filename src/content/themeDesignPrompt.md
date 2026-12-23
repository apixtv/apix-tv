# برومبت تصميم ثيم لتطبيق APiX — محرك الثيمات (Runtime 1.2.0)

أنت مصمم واجهات ومهندس حزم ثيمات. مهمتك: تصميم **ثيم كامل جديد** لتطبيق APiX (أندرويد: هاتف، تابلت، تلفاز Android TV بالريموت) وتسليمه **كملف ZIP واحد جاهز** يقبله محرك الثيمات من أول مرة.
المحرك صارم: أي حقل غير معروف، أي مكوّن أو action أو أيقونة أو مسار بيانات خارج هذا المستند = **رفض الحزمة كاملة** والرجوع للتصميم الكلاسيكي. لذلك التزم بهذا المستند حرفيًا ولا تخترع شيئًا.

سأصف لك بعد هذا البرومبت الشكل الذي أريده (مثل: زجاجي، داكن ذهبي، iOS، نيون...). صمّم كل الشاشات بهذا الطابع، ثم أعطني ملف ZIP.

---

## 1) ما الذي يتحكم فيه الثيم وما الذي لا يتحكم فيه

- الثيم **يرسم الشكل فقط**: التخطيط، الألوان، التدرجات، الخطوط، الأحجام، الحواف، الأيقونات، أماكن الأزرار، الحركة، وتصميم مختلف للهاتف/التابلت/التلفاز.
- الثيم **لا يغيّر النظام**: التطبيق هو من يجلب البيانات ويشغّل الفيديو ويختار السيرفرات والترجمات والمواسم والحلقات. الثيم يربط الأزرار بـ actions مسجلة فقط، ويقرأ بيانات من مسارات مسجلة فقط.
- قوائم المشغل (الجودة/الصوت، الترجمات بمجموعاتها مثل «عربي 1» ← قائمة فرعية، السيرفرات بمجموعاتها، المواسم والحلقات، القنوات) **نظامها ثابت** داخل التطبيق؛ الثيم يغيّر ألوانها وحوافها وخلفيتها فقط عبر `tokens.ui.dialog` (القسم 6).
- شاشات تسجيل الدخول/إدخال الرابط/كود التفعيل/التواصل/حول التطبيق: تتلون بالثيم عبر `tokens.ui.screen` (لا يُرسم لها JSON).
- شاشة التحميل (انتظار السيرفرات قبل التشغيل، تحميل البث المباشر): نفس شاشة فتح التطبيق (شعار APiX + شريط تحميل رفيع) وتُخصص عبر `tokens.ui.loader`.

## 2) بنية ملف ZIP (المسارات المسموحة فقط)

```
manifest.json
tokens.json
screens/<name>.json                 (أحرف صغيرة a-z0-9 . - فقط)
assets/images/<file>.png|jpg|jpeg|webp
assets/icons/<file>.png|webp
assets/fonts/<file>.ttf|otf
previews/<name>.jpg|png|webp        (صور معاينة اختيارية)
integrity/checksums.json            (إلزامي)
```
- أي ملف آخر (README، مجلد جذري يحتوي الملفات، __MACOSX، .DS_Store) = رفض. الملفات تكون في **جذر** الـZIP مباشرة، ليست داخل مجلد.
- بدون ZIP64، بدون روابط رمزية، بدون أسماء مكررة. حجم كل أصل ≤ 4MB والمجموع ≤ 24MB، أبعاد الصور ≤ 4096.
- الصور الخارجية عبر الإنترنت **ممنوعة**: `src` للصورة إمّا `asset://assets/images/x.jpg` (معلنة في manifest.assets) أو ربط بيانات مثل `{{it.poster}}`.

### integrity/checksums.json (إلزامي)
```json
{ "algorithm": "sha256", "files": { "manifest.json": "<sha256 hex>", "tokens.json": "<hex>", "screens/player.json": "<hex>", "assets/fonts/x.ttf": "<hex>" } }
```
يجب أن يغطي **كل** ملف في الحزمة عدا مجلد `integrity/`، وأن يطابق الـhash المحتوى النهائي بالضبط. احسبه بعد الانتهاء من كل الملفات (مثلًا بسكربت Python `hashlib.sha256`). أي اختلاف = رفض.

## 3) manifest.json (الحقول المسموحة فقط)

```json
{
  "schemaVersion": 1,
  "themeId": "tv.apix.my-theme",
  "name": "اسم الثيم (1-60 حرف)",
  "version": "1.0.0",
  "author": "APiX",
  "description": "وصف قصير (≤400)",
  "runtimeCompatibility": { "minRuntime": "1.2.0" },
  "targetPlatforms": ["android"],
  "screens": [
    { "id": "app.home",        "file": "screens/home.json" },
    { "id": "app.settings",    "file": "screens/app-settings.json" },
    { "id": "player.native",   "file": "screens/player.json" },
    { "id": "movies.home",     "file": "screens/movies-home.json" },
    { "id": "movies.section",  "file": "screens/movies-section.json" },
    { "id": "media.detail",    "file": "screens/media-detail.json" },
    { "id": "media.search",    "file": "screens/media-search.json" },
    { "id": "favorites",       "file": "screens/favorites.json" },
    { "id": "settings",        "file": "screens/settings.json" },
    { "id": "live.main",       "file": "screens/live-main.json" },
    { "id": "live.subchannels","file": "screens/live-subchannels.json" }
  ],
  "requiredComponents": ["stack","box","row","column","text","icon","iconButton","..."],
  "requiredActions": ["player.back","player.playPause"],
  "capabilityRequirements": { "hard": [], "soft": ["player.pip","player.hdrLayer"] },
  "assets": [
    { "path": "assets/images/bg.jpg", "type": "image", "bytes": 21216, "width": 1600, "height": 900 },
    { "path": "assets/fonts/cairo-800.ttf", "type": "font", "bytes": 91748 }
  ],
  "previews": ["previews/home.jpg"],
  "fallbackBehavior": { "missingScreen": "classic" },
  "integrity": { "checksums": "integrity/checksums.json" },
  "platformOverrides": { "android": { "tokens": { } } }
}
```
- `themeId` بصيغة `com.publisher.theme` (أحرف صغيرة ونقاط). `version` و`minRuntime` بصيغة MAJOR.MINOR.PATCH، و`minRuntime` لا يزيد عن `1.2.0`.
- `bytes/width/height` في assets يجب أن تطابق الملف الفعلي بالضبط.
- `requiredComponents` = كل المكونات المستخدمة. `requiredActions` اختياري (actions لا يعمل الثيم بدونها).
- `missingScreen: "classic"` يعني أي شاشة لم تصممها تبقى كلاسيكية ملونة بـ `tokens.ui`.
- معرّفات الشاشات المسموحة فقط: `app.home, app.settings, player.native, movies.home, movies.section, media.detail, media.search, favorites, settings, history, movies.account, live.main, live.subchannels, live.search, downloads, player.hybrid, app.loading`. (المعروض حاليًا بالثيم على أندرويد: القائمة في المثال أعلاه.)

## 4) tokens.json

```json
{
  "colors":   { "bg": "#FF08090C", "text": "#FFF7F7F8", "text2": "#FFA1A3AA", "gold": "#FFF4C84A", "glass2": "#13FFFFFF", "line": "#1FFFFFFF" },
  "gradients":{ "gold": { "type": "horizontal", "colors": ["#FFFBE29A","#FFF4C84A","#FFCB962C"] },
                "shade":{ "type": "vertical", "colors": ["#00000000","#E6000000"], "stops": [0, 1] } },
  "fonts":    { "cairo": "assets/fonts/cairo-400.ttf", "cairoBold": "assets/fonts/cairo-800.ttf" },
  "radius":   { "card": 24, "pill": 999 },
  "focus":    { "color": "#FFF4C84A" },
  "ui": { ... القسم 6 ... }
}
```
- الألوان: `#AARRGGBB` أو `#RRGGBB`. التدرج: `{"type":"horizontal|vertical|radial|linear","colors":[...],"stops":[...]}`.
- الإشارة لتوكن داخل الشاشات: `"$colors.gold"`، `"$gradients.gold"`، `"$radius.card"`. الخط: `"font": "cairoBold"` (اسم المفتاح في fonts).
- التوكنات لا تحتوي `{{...}}`، عمق التداخل ≤ 6، طول النص ≤ 300.

## 5) ملف الشاشة screens/*.json

```json
{
  "schemaVersion": 1,
  "screen": "player.native",
  "root": { "id": "rootP", "type": "stack", "props": { "width": "fill", "height": "fill" }, "children": [ ... ] },
  "variants": [
    { "when": { "formFactor": "tv" }, "root": { ...تصميم التلفاز كاملًا... } },
    { "when": { "orientation": "landscape" }, "root": { ...تصميم الهاتف أفقيًا/التابلت... } }
  ]
}
```
- `screen` يطابق id في manifest. أول variant يتحقق شرطه يُستخدم، وإلا `root`. **هكذا تصمم شكلًا مختلفًا كليًا للهاتف والتلفاز والتابلت** (أماكن أزرار مختلفة، شريط سفلي للهاتف وشريط جانبي/علوي للتلفاز...).
- كل عقدة: `{ "id": "فريد", "type": "...", "props": {...}, "children": [...], "on": {...}, "when": {...}, "variants": [{"when":{...},"props":{...}}], "repeat": {...} }`.
- `id` فريد داخل الشاشة (أحرف وأرقام). عمق ≤ 40، عقد ≤ 3000 للشاشة و10000 للحزمة.
- `when` على العقدة: تُعرض فقط إن تحقق الشرط. `variants` على العقدة: تغيير props حسب شرط (مثلاً العنصر المحدد selected).
- `repeat`: `{"items": "movies.rails", "as": "r", "key": "id", "limit": 60}` ثم داخل العقدة `{{r.title}}`.
- الحدث: `"on": { "click": { "action": "media.open", "args": { "id": "{{it.id}}" } } }`. الأحداث: `click, longClick, change, submit, seek, dismiss`.

### الشروط (when)
`truthy`, `exists`, `not`, `all`, `any`, `eq: [path, value]`, `neq`, `gt`, `lt`, `formFactor: "phone"|"tablet"|"tv"|[..]`, `orientation: "portrait"|"landscape"`, `minWidth`, `maxWidth`, `minHeight` (dp), `dir: "rtl"|"ltr"`, `platform: "android"`, `capability: "player.pip"`, `action: "player.openEpisodes"` (يُعرض فقط إن كان الـaction متاحًا الآن)، `reducedMotion`, `lowPerformance`.

### الحالة المحلية ui.*
لفتح قوائم/أوراق خاصة بالثيم: زر بـ `{"action":"ui.set","args":{"key":"sheet","value":"more"}}` (أو `ui.toggle`)، والورقة نفسها:
`{"type":"sheet","props":{"open":false,"edge":"bottom"},"variants":[{"when":{"eq":["ui.sheet","more"]},"props":{"open":true}}],"on":{"dismiss":{"action":"ui.set","args":{"key":"sheet","value":"none"}}}}`.
أيضًا متاح: `env.formFactor`, `env.orientation`, `env.width`, `env.height`, `env.rtl`.

## 6) tokens.ui — تلوين كل ما ليس شاشة JSON (Runtime 1.2)

```json
"ui": {
  "dialog": { "panel": "<تدرج أو لون>", "panelColor": "#F20D0F13", "border": "#33FFFFFF", "borderWidth": 1, "radius": 26, "rowRadius": 16,
              "title": "$colors.gold", "text": "#FFF7F7F8", "subText": "#FFA1A3AA", "accent": "$colors.gold", "onAccent": "#FF08090C",
              "rowBackground": "#0BFFFFFF", "rowActive": "#29F4C84A", "rowFocus": "#26FFFFFF", "focusBorder": "$colors.gold",
              "divider": "#1FFFFFFF", "header": "#00000000", "scrim": "#8C000000", "chip": "#13FFFFFF" },
  "loader": { "background": "#FF000000", "logoTint": "#FFECECF0", "bar": "$gradients.gold", "track": "#26FFFFFF", "text": "#FFA1A3AA",
              "subText": "#FF636366", "accent": "$colors.gold", "style": "bar|dots|pulse", "showLogo": true,
              "barWidth": 160, "barHeight": 4, "logoWidth": 170, "label": "نص اختياري" },
  "screen": { "background": "<تدرج أو لون>", "backgroundColor": "#FF08090C", "surface": "#D9111318", "surface2": "#FF171A20",
              "text": "#FFF7F7F8", "text2": "#FFA1A3AA", "accent": "$colors.gold", "onAccent": "#FF08090C", "danger": "#FFE5484D",
              "line": "#1FFFFFFF", "radius": 22, "buttonRadius": 18, "fieldBackground": "#13FFFFFF", "fieldText": "#FFF7F7F8",
              "fieldHint": "#FF737780", "fieldBorder": "#33FFFFFF", "buttonBackground": "$colors.gold", "buttonText": "#FF08090C",
              "secondaryButtonBackground": "#1CFFFFFF", "secondaryButtonText": "#FFF7F7F8", "statusBar": "#FF08090C" },
  "nav": { "background": "#A60D0F13", "item": "#FFA1A3AA", "selected": "$colors.gold", "selectedBackground": "#29F4C84A",
           "border": "#73F4C84A", "radius": 999, "floating": true, "showLabels": true, "height": 64 },
  "movies":   { "hiddenTabs": ["anime"], "tabOrder": ["home","movies","series","anime","favorites","settings"] },
  "settings": { "hidden": ["downloads"], "order": ["favorites","downloads","history","notifications","account","reload","logout"] },
  "player":   { "autoHideMs": 4000 },
  "phone":  { "...نفس المفاتيح أعلاه لتجاوزها على الهاتف فقط..." },
  "tablet": { "...للتابلت..." },
  "tv":     { "dialog": { "radius": 28 }, "player": { "autoHideMs": 5000 }, "nav": { "floating": false } }
}
```
- `dialog` = قوائم المشغل الأصلية: الجودة/الصوت، الترجمات (مجموعات اللغة ← قائمة فرعية)، السيرفرات (مجموعات ← فرعية)، المواسم/الحلقات، القنوات، السرعة. نظامها لا يتغير، يتغير شكلها.
- `loader` = شاشة انتظار السيرفرات قبل التشغيل، وتحميل البث المباشر، ونفس شكل شاشة فتح التطبيق.
- `screen` = شاشات الدخول (رابط/كود/تلجرام)، التفعيل، حول التطبيق، والإعدادات الكلاسيكية.
- `nav` = شريط تنقل الأفلام الكلاسيكي. `movies.hiddenTabs/tabOrder` يخفي/يرتب تبويبات: `home, movies, series, anime, favorites, settings` (إخفاء `settings` يخفي الإعدادات).
- `settings.hidden/order` يخفي/يرتب صفوف الإعدادات: الأفلام `favorites, downloads, notifications, history, account, reload`؛ الرئيسية `account, notifications, logout`.
- `phone`/`tablet`/`tv` تُدمج فوق القيم العامة حسب الجهاز.

## 7) المكونات المسموحة وخصائصها

**خصائص مشتركة لكل المكونات:** `width/height` (رقم dp أو `"fill"` أو `"wrap"` أو نسبة `"50%"`)، `minWidth,maxWidth,minHeight,maxHeight, weight, aspectRatio, padding` (رقم أو `[start,top,end,bottom]`)، `offsetX, offsetY, background` (لون/تدرج/توكن)، `border: {"width":1,"color":"..."}`، `radius, shape: rect|rounded|circle|pill|cut, shadow (0-48), shadowColor, alpha (0-1), blur (0-40, يطمس العنصر نفسه ومحتواه — استخدمه لطبقات الخلفية فقط), align: start|center|end|top|bottom|topStart|topCenter|topEnd|centerStart|centerEnd|bottomStart|bottomCenter|bottomEnd, zIndex, clip, focusBorder, focusBackground, focusScale (1-1.3), pressedAlpha, enter: none|fade|slideUp|slideDown|slideStart|slideEnd|scale, requestFocus, layoutDirection: auto|ltr|rtl`.

| النوع | خصائص إضافية | أحداث |
|---|---|---|
| box | contentAlign | click, longClick |
| row / column | spacing, arrange: start/center/end/spaceBetween/spaceAround/spaceEvenly, crossAlign: start/center/end, scroll | click, longClick |
| stack | contentAlign (طبقات فوق بعض) | — |
| grid | columns (1-12), minCellWidth, spacing | — |
| list | orientation: vertical/horizontal, spacing, contentPadding, snap | — |
| carousel | spacing, contentPadding | — |
| tabs | indicatorColor, labelColor, selectedLabelColor, labelSize | — |
| split | ratio, orientation, spacing | — |
| switch, spacer | — | — |
| text / badge | text, size, color, fontWeight: thin..black, maxLines, textAlign, lineHeight, letterSpacing, font, italic, direction: auto/rtl/ltr, shadowText | — |
| image | src, fit: cover/contain/fill/fitWidth/fitHeight/none, placeholder, tint, description | — |
| icon | icon, size, color, iconSize, iconColor | — |
| divider | color, thickness, vertical | — |
| progress | value, buffered, color, trackColor, bufferColor, thickness, indeterminate, circular | — |
| button | + خصائص text و icon, label, spacing, iconPosition: start/end/top, selected, selectedBackground, selectedBorder, selectedColor, enabled | click, longClick |
| iconButton | icon, iconSize, iconColor, size (16-240), label (وصف للوصول), selected, selectedBackground, enabled, caption, captionSize, captionColor | click, longClick |
| chip | خصائص text و icon, label, selected, selectedBackground, selectedColor | click |
| card | contentAlign, label | click, longClick |
| listItem | icon, iconSize, iconColor, title, subtitle, trailing, titleColor, subtitleColor, titleSize, selected, selectedBackground, selectedColor | click, longClick |
| toggle | checked, label, color, trackColor, labelColor | change |
| slider | value, min, max, color, trackColor | change |
| searchField | خصائص text و icon, placeholder, value, placeholderColor | change, submit |
| overlay | open, scrim, contentAlign | dismiss |
| sheet | open, scrim, edge: bottom/top/start/end, scroll | dismiss |
| videoSlot | (مكان الفيديو في شاشة المشغل — مرة واحدة أسفل كل شيء) | — |
| timeline | position, duration, buffered, color, trackColor, bufferColor, thumbColor, thumbSize, thickness, glow | seek (القيمة `{{event.value}}`) |

## 8) الأيقونات المسموحة (أي اسم آخر = رفض)
- Material: back, close, play, pause, replay10, forward10, skipNext, skipPrevious, subtitles, audio, quality, hd, aspectRatio, more, moreVert, settings, server, cast, tv, live, movie, series, episodes, pip, lock, unlock, speed, info, error, retry, hdr, search, home, favorite, favoriteBorder, history, download, notifications, person, star, check, chevronStart, chevronEnd, chevronUp, chevronDown, list, grid, filter, sort, delete, add, refresh, language, volume, fullscreen, palette, upload, timer, category
- Outline: backOutline, closeOutline, playOutline, pauseOutline, replay10Outline, forward10Outline, subtitlesOutline, audioOutline, qualityOutline, hdOutline, aspectRatioOutline, moreOutline, settingsOutline, serverOutline, tvOutline, liveOutline, movieOutline, seriesOutline, episodesOutline, pipOutline, lockOutline, speedOutline, infoOutline, hdrOutline, searchOutline, homeOutline, favoriteOutline, historyOutline, downloadOutline, notificationsOutline, personOutline, starOutline, gridOutline, fullscreenOutline, fullscreenExit, volumeOutline, volumeOff, volumeDown, brightness, brightnessLow, skipNextOutline, playCircle, share, calendar, sports, anime, theaters, trending, explore, menu, apps, radio, news, kids, music, globe
- iOS الرفيعة (Runtime 1.2 — أفضل لتصميم مشغل بأسلوب iPhone): iosBack, iosChevron, iosChevronDown, iosChevronUp, iosClose, iosCheck, iosPlay, iosPause, iosReplay10, iosForward10, iosSubtitles, iosAudio, iosSpeed, iosFullscreen, iosExitFullscreen, iosEpisodes, iosStack, iosMore, iosQuality, iosServer, iosAspect, iosLock, iosPip, iosSettings, iosHome, iosMovie, iosTv, iosLive, iosHeart, iosSearch, iosPerson, iosBell, iosDownload, iosHistory, iosRefresh, iosInfo, iosLogout, iosGrid
- الأيقونة يمكن أن تكون ربطًا: `"icon": "{{player.playIconIos}}"` أو `"{{t.icon}}"`.

## 9) Actions المسموحة (حسب الشاشة)

- عامة: `ui.set {key, value}`, `ui.toggle {key}`, `navigation.back`.
- app.home: `app.openLive, app.openMovies, app.openSettings, app.openNotifications, app.openProfile, app.openThemes`.
- player.native: `player.back, player.playPause, player.seekBy {ms}, player.seekTo {ms}, player.openSubtitles, player.openTrackSelection, player.openAudioSource, player.openPrimaryServers, player.openFallbackServers, player.openEpisodes, player.playNextEpisode, player.openChannels, player.cycleResizeMode, player.setResizeMode {mode: fit|fill|zoom}, player.setSpeed {speed}, player.toggleHdr, player.enterPictureInPicture, player.toggleLock, player.showErrorDetails, player.retry`.
- الأفلام (movies.home, movies.section, media.detail, media.search, favorites, history, settings, movies.account): `nav.openTab {tab}, media.open {id}, media.play {id}, media.playEpisode {id, season, episode}, media.toggleFavorite {id}, media.openSection {id}, media.openSearch, media.openHistory, media.resumeHistory {id}, media.removeHistory {id}, media.loadMore, media.setTab {index}, media.setSort {id}, media.setFilter {value}, media.selectSeason {number}, media.reverseEpisodes, media.refreshEpisodes, media.download, media.toggleNotifications, media.retry, media.search {query}, media.searchMore`.
- البث (live.main, live.subchannels): `live.selectCategory {id}, live.openChannel {id}, live.openSearch, live.openSettings`.
- الإعدادات: `settings.open {id}` (settings, app.settings), `settings.reload` (settings), `account.refresh`, `account.openDeviceInfo`, `account.openNotifications`, `account.logout` (app.settings), `media.clearHistory` (history).
- الأرقام في args أرقام حقيقية (`"ms": -10000`) لا نصوص. لا تضع args غير مذكورة.
- action غير متاح حاليًا (مثل الحلقات في فيلم) يُخفى زره تلقائيًا؛ ولزيادة الأمان ضع على الزر `"when": {"action": "player.openEpisodes"}`.

## 10) البيانات المتاحة لكل شاشة (مسارات الربط)

- عامة: `app.*`, `env.*`, `ui.*`, `theme.*`, `event.value`.
- app.home → `home.time, home.date, home.hasUnread`.
- app.settings → `account.code, account.hasCode, account.active, account.checked, account.status, account.deviceCount, account.maxDevices, account.devices, account.confirmLogout, account.items[] {id, label, subtitle, icon, danger}`.
- player.native → `player.title, player.subtitle, player.isPlaying, player.isBuffering, player.isLive, player.hasError, player.errorMessage, player.position, player.duration, player.buffered, player.progress, player.positionText, player.durationText, player.remainingText, player.playIcon (play/pause), player.playIconIos (iosPlay/iosPause), player.speed, player.resizeMode, player.hdrOn, player.hasEpisodes, player.hasNextEpisode, player.qualityLabel`.
- كل شاشات الأفلام → `movies.nav.items[] {id, label, icon, selected}` (شريط التنقل — يحترم hiddenTabs/tabOrder).
- movies.home → `movies.loading, movies.hasHero, movies.hero[] {id, title, backdrop, poster, meta, kindLabel, ratingText, hasRating, isUpcoming}, movies.rails[] {title, moreId, hasMore, items[] {id, title, poster, meta, kindLabel, ratingText, hasRating, isUpcoming}}, movies.hasHistory, movies.history[] {id, title, backdrop, episodeText, progress, hasProgress}, movies.studios[] {id, title, logo}, movies.genres[] {id, title, image}, movies.collections[] {id, title, backdrop}, movies.collectionsMoreId, movies.hasCreators, movies.creators[] {id, title, poster}, movies.creatorsMoreId`.
- movies.section → `movies.section.title, subtitle, overview, banner, loading, loadingMore, error, empty, canLoadMore, isRoot, isGrid, isRails, isCollection, isCollections, isCreators, isFavorite, favoriteId, showSort, sorts[] {id, label, selected}, showTabs, tabs[] {index, label, selected}, items[] {id, title, poster, backdrop, meta, rank, ratingText, hasRating}, rails[] {title, moreId, hasMore, items[]}`.
- media.detail → `movies.detail.id, title, year, genre, duration, overview, poster, backdrop, kindLabel, ratingText, hasRating, loading, ready, hasError, error, locked, lockedText, isFavorite, playLabel, notificationsOn, notificationsLabel, hasSeasons, seasons[] {number, title, selected}, season.title, season.count, episodesLoading, episodes[] {season, number, title, label, overview, still, duration, current}, hasSimilar, similar[] {...}`.
- media.search → `movies.search.query, hasQuery, loading, empty, hasResults, count, canLoadMore, filters[] {id, label, selected}, results[] {id, title, poster, meta, ratingText, hasRating}, suggestions[] {...}`.
- favorites → `movies.favorites.empty, hasItems, filters[] {id, label, selected}, items[] {id, title, poster, meta, ratingText, hasRating}`.
- settings (إعدادات الأفلام) → `movies.settings.items[] {id, label, subtitle, icon}` (يحترم ui.settings hidden/order)، `movies.settings.count, movies.settings.downloads`.
- live.main → `live.loading, live.hasError, live.error, live.source, live.count, live.categories[] {id, name, count, selected}, live.category.name, live.hasChannels, live.channels[] {id, name, image, hasImage, isPackage, locked}`.
- live.subchannels → `live.title, live.count, live.hasChannels, live.channels[] {...}`.

## 11) قواعد التلفاز والريموت (إلزامية)
- كل عنصر قابل للضغط (button, iconButton, chip, card, listItem, row/column/box مع on.click) يصبح قابلًا للتركيز بالريموت تلقائيًا. أعطه دائمًا `focusBorder` و/أو `focusBackground` و`focusScale` (1.03–1.08) حتى يرى المستخدم أين التركيز.
- ضع `"requestFocus": true` على العنصر الأول المنطقي (زر التشغيل في المشغل، أول بطاقة في الرئيسية).
- في variant التلفاز: عناصر أكبر (iconButton ≥ 56، نص ≥ 16)، هوامش آمنة 48dp، لا تعتمد على السحب أو الضغط المطوّل فقط، ورتّب الأزرار في صفوف/أعمدة واضحة حتى تتنقل الأسهم منطقيًا.
- في المشغل: أول ضغطة ريموت تُظهر الأزرار فقط؛ لا تضع عناصر قابلة للتركيز داخل طبقة مخفية.
- `sheet`/`overlay` المفتوح يأخذ التركيز ويُغلق بزر الرجوع (`dismiss`).

## 12) المشغل player.native — الهيكل المطلوب
- `stack` جذري: `videoSlot` أولًا، ثم طبقة ظل (`$gradients.playerShade`)، ثم: شريط علوي (زر رجوع `player.back` + عنوان `{{player.title}}` و`{{player.subtitle}}`)، ووسط (`player.seekBy -10000`، `player.playPause` بأيقونة `{{player.playIconIos}}`، `player.seekBy 10000`، ومؤشر تحميل عند `player.isBuffering`)، وأسفل (`timeline` بحدث seek إلى `player.seekTo {ms: "{{event.value}}"}`، الوقت، وصف أزرار: الترجمات، الجودة/الصوت، الحلقات `player.openEpisodes`، ملء الشاشة `player.setResizeMode`، والمزيد `ui.set sheet=more`).
- ورقة "المزيد" (`sheet`) فيها: السيرفرات `player.openFallbackServers`، القنوات `player.openChannels`، مصدر الصوت، الحلقة التالية، السرعة `player.setSpeed`، PiP، القفل، HDR، معلومات الخطأ.
- استخدم `layoutDirection: "ltr"` على صف التحكم بالوقت والوسط حتى يبقى الترجيع يسارًا والتقديم يمينًا.
- ثلاثة تصاميم: `root` (هاتف عمودي)، variant `{"orientation":"landscape"}` (هاتف أفقي/تابلت)، variant `{"formFactor":"tv"}` (تلفاز). ضع variant التلفاز أولًا.

## 13) أفضل الممارسات
- اجعل كل شاشة بها: خلفية، محتوى قابل للتمرير `column scroll`، وشريط تنقل `repeat movies.nav.items` بـ `nav.openTab {tab: "{{t.id}}"}` في شاشات الأفلام (أسفل كـ dock عائم للهاتف، وجانبي/علوي للتلفاز عبر variants).
- حالات فارغة/تحميل/خطأ لكل شاشة: استخدم `movies.loading`, `*.empty`, `*.hasError`, `live.loading`.
- الكتابة عربية RTL؛ النصوص الثابتة بالعربية.
- لا تكتب `{{}}` داخل tokens، ولا تكتب props غير موجودة في الجدول، ولا قيم خارج الحدود (radius ≤ 1000، shadow ≤ 48، blur ≤ 40، focusScale 1–1.3، border.width 0–20).

## 14) خطوات التسليم (اتبعها بالترتيب)
1. اكتب `tokens.json` (مع قسم `ui` كاملًا) و`manifest.json` وكل ملفات `screens/`.
2. أضف الخطوط والصور في `assets/` واحسب bytes/width/height بدقة في manifest.
3. تحقّق ذاتيًا: كل `type` من الجدول، كل `icon` من القائمة، كل `action` من القائمة ومسموح في تلك الشاشة، كل مسار بيانات من القسم 10، كل id فريد، كل `$token` موجود، كل `asset://` معلن.
4. أنشئ `integrity/checksums.json` (sha256 لكل ملف عدا integrity/).
5. اضغط الملفات في ZIP من الجذر (بدون مجلد أب)، وأعطني رابط/ملف ZIP واحد واسمه `<theme-name>.zip`.
6. اذكر لي ملخصًا: الشاشات المصممة، الألوان، والفروق بين الهاتف والتابلت والتلفاز.

**الآن صمّم لي ثيمًا بهذا الوصف:**
