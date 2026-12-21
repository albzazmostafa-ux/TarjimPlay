# TarjimPlay

مترجم ألعاب PS4/PS5 إلى العربية على تلفاز Android TV / Google TV، بدون هاتف أو كمبيوتر أثناء اللعب، وبدون قطعة HDMI Capture.

**الحالة الحالية: نموذج أولي (pre-alpha). لم يُبنَ APK بعد، ولم يُختبر على تلفاز TCL.**

## ما تم التحقق منه

| المكوّن | الحالة | الدليل |
|---|---|---|
| منطق الترجمة الذاكرية والتكرار والتوقيت (`core/`) | مُختبر | 23 فحصاً ناجحاً، بتشغيل `CoreTests` على JDK 21 |
| الشعار والأيقونة وشاشة البداية | مُنجزة من الصورة المرفوعة | `res/drawable-nodpi/splash_logo.jpg`، `mipmap-*`، `tv_banner.png` |
| تحليل APK الأصلي (`PlayTranslation 1.1.5`) | مُنجز | انظر `docs/FINDINGS_PLAYTRANSLATION_1_1_5.md` |
| هيكل Android (Gradle، المانيفست، الواجهات، التوصيل) | **غير مُجمَّع** | لا يوجد Android SDK في بيئة العمل |
| مسار التقاط الإطارات من Remote Play | **غير مُختبر على الجهاز** | يحتاج تلفاز TCL و PS5 |
| OCR والترجمة على الجهاز | **غير مُدمجان بعد** | الواجهات موجودة فقط |

## البنية

```
PS5 ── Remote Play (Chiaki) ── فك ترميز الفيديو ── إطارات ── OCR (ML Kit)
                                                                  │
   العرض فوق الشاشة ◄── جدولة الترجمة ◄── ذاكرة الترجمة ◄── مترجم محلي (ML Kit)
```

التفاصيل في `docs/ARCHITECTURE.md`.

## مسارات الالتقاط الثلاثة — 1.9.7

1. HDMI / TvView + PixelCopy: يفتح مدخل HDMI 1 ويحاول أخذ إطارات متتابعة من نافذة التطبيق وإرسال الإطارات غير السوداء إلى OCR.
2. MediaProjection: اختبار مستقل بإذن Android ويحفظ إطاراً واحداً.
3. Shizuku / ADB: اختبار مستقل يطلب إذن Shizuku ويشغّل `screencap -p` مرة واحدة.

تظهر لكل مسار حالة مستقلة في شاشة التشخيص. لا يعني نجاح TvView أن PixelCopy يرى فيديو HDMI، ولا يعني إنشاء PNG أن محتواه صورة PS5. راجع `docs/DIAGNOSTICS_GUIDE_AR.md`.

## اختبار Shizuku

أضيف اختبار تشخيص مستقل يطلب إذن Shizuku من داخل TarjimPlay، ثم يشغّل UserService بصلاحية shell
لالتقاط إطار واحد باستخدام `screencap -p`. الاختبار منفصل عن MediaProjection ولا يستبدله.
راجع `docs/SHIZUKU_HDMI_TEST.md`. نجاح إنشاء PNG لا يعني بالضرورة أن طبقة فيديو HDMI ظاهرة فيه.

## الاتصال بـ PS5

المكتبات والواجهات مأخوذة من التطبيق المرسل. التفاصيل والافتراضات في `docs/CHIAKI_GLUE.md`.

## البناء

- **من الهاتف فقط (بدون حاسوب):** انظر `docs/EASY_UPDATE.md`.
- **من الحاسوب:** افتح المجلد في Android Studio.

```
./gradlew :core:coreTests       # يختبر المنطق المستقل عن Android (23 فحصاً)
./gradlew :app:assembleDebug    # ينتج TarjimPlay-debug.apk (يحتاج Android SDK، لم يُجرَّب بعد)
```

اختبار المنطق الأساسي بدون Gradle:

```
cd core
java -m jdk.compiler/com.sun.tools.javac.Main -d build -encoding UTF-8 src/main/java/tarjimplay/core/*.java src/test/java/tarjimplay/core/CoreTests.java
java -ea -cp build tarjimplay.core.CoreTests
```

## قبل أي إصدار عام

- **الترخيص:** المشروع يتضمن مكتبة Chiaki، وهي AGPL-3.0. انظر `docs/LICENSING.md`. يجب إضافة نص AGPL-3.0 الرسمي إلى ملف `LICENSE` قبل النشر.
- **المعمارية:** التلفاز 32-bit (`armeabi-v7a`)، والمشروع مضبوط على هذه المعمارية فقط.
- **الترجمة السحابية:** مدعومة في التطبيق الأصلي عبر مفاتيح API من المستخدم. في هذا المشروع تكون اختيارية ومعطلة افتراضياً.


## Permanent diagnostic export requirement
Every build includes the Diagnostics screen action **Download error log**, which saves a UTF-8 TXT report through the Android document picker. See `LOG_EXPORT_STANDARD.md`; retain this in all future variants.


## Honest Shizuku result reporting (1.9.4)
The HDMI test distinguishes successful Android screenshot creation from actual PS5-over-HDMI visibility. It validates the screencap exit code, PNG signature, dimensions, and bitmap decoding; brightness is only a heuristic. The app explicitly marks HDMI/PS5 source as unverified until the saved image is visually checked.


## 1.9.7 — Three-path diagnostic hardening
- Added a dedicated PixelCopy diagnostic state, reporting first non-black frame or first capture failure.
- Kept MediaProjection and Shizuku/ADB as separate one-frame diagnostics.
- Preserved the user visual confirmation step for PS5 content and the permanent TXT log export.
