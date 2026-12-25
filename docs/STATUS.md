# الحالة

| البند | الحالة | الملاحظات |
|---|---|---|
| منطق الترجمة الذاكرية | مُختبر (23 فحصاً) | `core/` |
| المانيفست والبناء | غير مُجمَّع | يحتاج Android SDK |
| طبقة Chiaki (JNI + Session) | **مكتوبة من تطبيق PlayTranslation، غير مُجمَّعة** | انظر `docs/CHIAKI_GLUE.md` |
| التسجيل (Regist) واكتشاف PS5 | **مكتوبان، غير مُجمَّعين** | شاشة تسجيل + اكتشاف أصلي |
| التقاط الإطارات (PixelCopy) وOCR وشاشة الترجمة | **مكتوبة، غير مُختبرة** | تحتاج TCL + PS5 |
| حقل الرمز في شاشة التسجيل | **مُعاد تصميمه** | رقمي عادي + لوحة أرقام داخلية، بحاجة اختبار على التلفاز |
| OCR | غير مُدمج | واجهة فقط |
| الترجمة المحلية | غير مُدمجة | واجهة فقط |
| العرض فوق الشاشة | غير مُنفَّذ | |
| اكتشاف PS5 والتسجيل | غير مُنفَّذ | الواجهة الأصلية موثقة في FINDINGS |
| معمارية التلفاز | **armeabi-v7a (32-bit)** | أكده المستخدم. المشروع مضبوط على هذه المعمارية فقط |
| الترخيص | مُحدَّد | AGPL-3.0، نص LICENSE لم يُضف بعد |

## الخطوة التالية
1. تشغيل `adb shell getprop ro.product.cpu.abilist` على TCL لتحديد المعمارية.
2. الحصول على مصدر chiaki-ng (مجلد android) لبناء `libchiaki-jni.so` من مصدر مرخص AGPL-3.0، بدل نسخ المكتبة من التطبيق الأصلي. المصدر يعطي توقيعات JNI الصحيحة.
3. اختبار التقاط الإطارات عبر `ImageReader` على الجهاز.


## Shizuku HDMI diagnostic prototype (1.9.1-shizuku-test)

| Item | State | Notes |
|---|---|---|
| Shizuku API/provider integration | Added to source | API 13.1.5; app asks for its own Shizuku permission |
| Shizuku UserService | Added to source | Runs one `screencap -p` command under the Shizuku shell identity |
| HDMI UI action | Added to source | Separate from the existing MediaProjection button |
| Actual capture on TCL HDMI 1 | Not tested | Requires building/installing the prototype and testing with PS5 |
| Android APK build | Not performed in this environment | No Android SDK / Gradle installation available here |

The existing MediaProjection diagnostic remains unchanged and available for comparison.
