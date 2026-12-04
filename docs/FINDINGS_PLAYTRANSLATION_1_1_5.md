# نتائج فحص PlayTranslation 1.1.5

المصدر: `PlayTranslation_1_1_5.apk-` (حزمة splits)، و`base.apk` المطابق لملف سابق.

## محتوى الحزمة
| الملف | المحتوى |
|---|---|
| `base.apk` | الكود (classes.dex)، المانيفست، موارد ML Kit |
| `split_config.armeabi_v7a.apk` | المكتبات الأصلية (ARM 32-bit فقط) |
| `split_config.ar.apk` | الموارد العربية |
| `split_config.xhdpi.apk` | موارد الكثافة |

## المكتبات الأصلية
- `libchiaki-jni.so` (3.4 MB): Remote Play.
- `libmlkit_google_ocr_pipeline.so` (6.8 MB): OCR.
- `libtranslate_jni.so` (11.6 MB): ترجمة ML Kit على الجهاز.
- `libc++_shared.so`، `liboboe.so` (صوت منخفض التأخير)، وملحقات صغيرة.

**تحذير:** لا توجد مكتبات `arm64-v8a`. إن كان التلفاز 64-bit فلن تعمل هذه الحزمة عليه.

## واجهة Chiaki الأصلية (JNI)
`sessionCreate`, `sessionStart`, `sessionJoin`, `sessionStop`, `sessionSetSurface`, `sessionSetControllerState`, `sessionSetLoginPin`, `registStart`, `registStop`, `discoveryServiceCreate`, `discoveryServiceWakeup`.

## مسار الفيديو
- `sessionSetSurface` و`AMediaCodec_setOutputSurface`: الفيديو يُفكّ إلى `Surface`.
- في Java: `HardwareFrameTapperThread` يستخدم `PixelCopy` و`YUV_420_888` و`processYuvFrame`. أي أن التطبيق يلتقط الإطارات داخلياً.

## الترجمة
- ML Kit على الجهاز: نماذج من `dl.google.com/translate/offline`.
- LLM سحابي: Anthropic، OpenAI، Groq، DeepSeek، Gemini (مفاتيح API).
- Firebase Remote Config لإعدادات التطبيق.

## نقاط الخصوصية والمخاطر
- المستخدم قد يُرسل نصوص اللعبة إلى مزودي LLM عند تفعيل خيار السحابة.
- تطبيق Sony يطلب تسجيل الدخول عبر متصفح خارجي. هذا مقبول، لكن يتطلب عناية.
