# TarjimPlay

مترجم ألعاب PS4/PS5 إلى العربية على Android TV / Google TV. يحتفظ المشروع بمسار Remote Play الأصلي عبر Chiaki، ويضيف مساراً مستقلاً لعرض مدخل HDMI الحقيقي من التلفاز.

## حالة هذه النسخة

هذه نسخة عمل على أساس TarjimPlay 1.9.0-dev. لم يتغير رقم الإصدار، ولم تُمس مفاتيح التسجيل أو معرّف حساب PSN أو عنوان PS5 المحفوظ.

## المسارات المتاحة

- **Remote Play:** مسار Chiaki الحالي كما هو.
- **HDMI:** مسار مستقل يستخدم `TvInputManager` لاكتشاف مداخل HDMI و`TvView` لعرض المدخل المختار، بالاعتماد على آلية تطبيق GameTranslator Android TV المرفق.
- **OCR:** في وضع HDMI تُجرى محاولة أخذ إطار من نافذة التلفاز بواسطة `PixelCopy` ثم يُمرر إلى Pipeline الحالي.
- **الترجمة:** تستخدم محرك ML Kit المحلي الموجود في المشروع.
- **النطق:** يستخدم Sherpa-ONNX وصوت Piper العربي الموجودين في المشروع، ويظل خيار النطق معطلاً افتراضياً ويمكن تشغيله أو إيقافه من الإعدادات.

## نقطة مهمة حول HDMI

مصدر GameTranslator الأصلي يعرض مدخل HDMI بواسطة `TvView`، لكنه لا يحتوي في هذا المسار على OCR مباشر لإطارات HDMI؛ واجهته الأصلية تستقبل النصوص من خادم خارجي. لذلك أُضيفت طبقة التقاط منفصلة باستخدام `PixelCopy` حتى يمكن تمرير الإطارات إلى OCR في TarjimPlay.

نجاح عرض HDMI لا يثبت وحده نجاح التقاط الإطارات. قد تمنع بعض أجهزة التلفاز أو مسارات الفيديو المحمية نسخ الإطار، وقد تظهر صورة سوداء في OCR رغم أن صورة HDMI ظاهرة للمستخدم. هذا الجزء يحتاج اختباراً فعلياً على TCL 55P755. إذا رفض النظام النسخ، يسجل التطبيق سبب الفشل ولا يدّعي أن OCR يعمل.

## ملفات مهمة

- `app/src/main/java/tarjimplay/app/ui/HdmiActivity.kt` — شاشة HDMI المستقلة.
- `app/src/main/java/tarjimplay/app/remoteplay/HdmiFrameTapper.kt` — أخذ عينات من نافذة التلفاز.
- `app/src/main/java/tarjimplay/app/settings/AppSettings.kt` — تفضيل تشغيل HDMI ورقم آخر مدخل مختار.
- `docs/HDMI_INTEGRATION_REPORT.md` — تقرير الدمج والاختبارات والقيود.

## البناء والاختبار

بيئة إعداد هذه الحزمة لا تحتوي Android SDK أو Gradle أو ADB؛ لذلك لم يُنفذ بناء APK هنا، ولم يُجر اختبار على التلفاز. المشروع يحتوي سير عمل GitHub Actions في `.github/workflows/build-apk.yml` لإجراء البناء عند رفع المصدر إلى المستودع.

من مجلد المشروع:

```bash
gradle :core:coreTests --no-daemon
gradle :app:assembleDebug --no-daemon
```

أو استخدم طريقة `tp` المعتادة في Termux لرفع ZIP إلى المستودع وتشغيل بناء GitHub Actions. لا تعتبر نجاح البناء وحده دليلاً على نجاح التقاط HDMI؛ يجب اختبار ذلك على التلفاز.

## التوافق والترخيص

- إعداد ABI الحالي `armeabi-v7a` محفوظ كما هو.
- مكتبة Sherpa-ONNX المرفقة تطابق ملف AAR الذي زودتني به.
- مصدر HDMI المرفق يعلن `AGPL-3.0-only`؛ راجع `docs/HDMI_INTEGRATION_REPORT.md` و`docs/LICENSING.md` قبل إعادة التوزيع.
