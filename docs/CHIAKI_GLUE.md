# طبقة Chiaki (الاتصال بـ PS5)

## المصدر
كل ما في هذه الطبقة مأخوذ من تطبيق PlayTranslation 1.1.5 المرسل:
- **المكتبات الأصلية** `libchiaki-jni.so` و`libc++_shared.so` و`liboboe.so` من الـ split للمعمارية `armeabi-v7a`. تم التحقق من أنها ARM 32-bit، ومن أن اعتمادياتها أنظمة Android القياسية إضافة إلى الملفات الثلاثة نفسها.
- **توقيعات Java** (أسماء الحزمة والصنوف والدوال والحقول) مستخرجة من `classes.dex` بواسطة `tools/dexdump.py`. الناتج الكامل في `docs/evidence/chiaki_api_from_app.txt`.

## ما هو مؤكد
- الحزمة `com.metallic.chiaki.lib` والصنف `ChiakiNative` ودوال JNI الـ17 بأسمائها وتوقيعاتها.
- الحقول التي تقرأها المكتبة الأصلية: `nativePtr` في `Session` و`Regist`، و`buttons` و`leftX`... في `ControllerState`.
- الدوال التي تستدعيها المكتبة من Java: `eventConnected`، `eventLoginPinRequest(Z)`، `eventQuit(ILjava/lang/String;)`، `eventRumble(II)`، `event(Event)`.

## تم التحقق منه لاحقاً من ثوابت التطبيق نفسه
- بتات الأزرار الستة عشر، رموز `Codec`، قيم `Target` (مثل `PS5_1 = 1000100`)، قيم مستويات السجل.
- ترتيب معاملات `ConnectVideoProfile` و`ConnectInfo` (`registKey` قبل `morning`).
- حقول `RegistInfo` و`RegistHost` و`DiscoveryHost` و`DiscoveryServiceOptions`.

## ما بقي مفترضاً ويحتاج تحققاً على الجهاز
1. **ترتيب معاملات `ConnectVideoProfile`**: (width, height, maxFPS, bitrate, codec)، حسب ترتيب بنية C. خطأ الترتيب يعطي دقة أو معدلاً خاطئاً.
2. **قيم `Codec`**: H264=0، H265=1. خطأ القيمة يعطي شاشة سوداء أو مشوهة.
3. **بتات أزرار `ControllerState`**: مأخوذة من `controller.h` في chiaki. اختبار كل زر على الجهاز يكشف أي خطأ.
4. **قيمة الإرجاع 0 = نجاح** في `sessionCreate` و`sessionStart`.

## ما لم يُكتب بعد
- **التسجيل (Regist)** مع رقم PIN من PS5: الصنوف `Regist` و`RegistInfo` و`RegistHost` و`RegistEvent*` موجودة في التطبيق، وتحتاج إضافة في الخطوة التالية.
- **اكتشاف PS5 على الشبكة**: `DiscoveryService` و`DiscoveryHost` و`hostsUpdated`.
- **قيم `Target` و`VideoFPSPreset` و`VideoResolutionPreset`**: قيمها الرقمية موجودة في تهيئة الصنوف (`<clinit>`)، ولم نستخرجها بعد. لا نحتاجها للاتصال الأساسي لأننا نبني `ConnectVideoProfile` مباشرة.
- **التقاط الإطارات**: يحتاج `ImageReader` يُمرَّر سطحه إلى `setSurface`.

## ملاحظة الترخيص
هذه الطبقة مشتقة من Chiaki (AGPL-3.0). المشروع يجب أن يبقى AGPL-3.0 مع إتاحة المصدر.
