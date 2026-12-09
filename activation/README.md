# Velira — التفعيل الخاص (مقفول المصدر)

الكود والملفات خاصة. مفيش روابط تحميل عامة: المثبّت بيطلب كود تفعيل،
السيرفر يربط الكود بأول موبايل يستخدمه، ويرجع روابط تحميل مؤقتة
(10 دقائق، موقعة) للملفات المناسبة للموبايل بس.

## اللي اتنشر فعلاً

- Worker: `https://velira-activation.adhash894.workers.dev`
  (`/health` شغال، الكود الغلط بيترفض، صفحة الإدارة `/admin`)
- KV namespace `velira-codes` مربوطة باسم `CODES` (الأكواد متخزنة
  بصمات SHA-256 بس، مش نص صريح)
- أسرار `ADMIN_SECRET` و`SIGNING_SECRET` متظبطة على الـ Worker
  ونسختها الخاصة محفوظة محلياً في `signing-private/` (مش في أي repo)

## اللي ناقص من رامي (مرة واحدة)

1. اعمل مستودع **Private** اسمه `velira` على GitHub وارفع الكود
   واعمل Release خاص وارفع فيه `Velira_Browser_1.0.apk`.
2. اعمل GitHub token بصلاحية قراءة محتويات المستودع الخاص ده بس
   (fine-grained, Contents: Read-only) وحطه سر على الـ Worker:
   `wrangler secret put GITHUB_TOKEN` — ما تبعتوش في الشات.
3. هات رقم الـ asset من الـ Release وحطّه في
   `release-manifest.example.json` مكان `assetId: 0`، وبعدين ابعت
   الملف للسيرفر:
   `curl -X POST https://velira-activation.adhash894.workers.dev/admin/release -H "Authorization: Bearer <ADMIN_SECRET>" -H "content-type: application/json" -d @release-manifest.example.json`
4. ولّد أكواد من صفحة الإدارة `/admin` بسر الإدارة، ووزّعها.
   الكود بيظهر مرة واحدة بس؛ تقدر توقف أي كود من نفس الصفحة.

## إعادة النشر من الصفر

```bash
wrangler kv namespace create CODES   # حط الـ id في wrangler.toml
wrangler deploy
wrangler secret put ADMIN_SECRET
wrangler secret put SIGNING_SECRET
wrangler secret put GITHUB_TOKEN
```

## حدود الخطة المجانية

Workers مجاناً 100 ألف طلب/يوم وKV قراءة 100 ألف/يوم وكتابة
1000/يوم — كفاية جداً لبداية البيع. مفيش كارت بنك مطلوب.
R2 ما اتستخدمش عشان تفعيله بيطلب كارت؛ الملفات على GitHub الخاص
والـ Worker بيمررها بعد التحقق من التوقيع.

## التحديث الإجباري

بيانات الإصدار (`minVersionCode`) موجودة على سيرفر التفعيل بس
(`/api/update-check` للجهاز المفعّل)، مفيش manifest عام.
رفع `minVersionCode` في خطوة 3 فوق بيجبر النسخ القديمة تحدّث.
