package tarjimplay.app

import android.content.Context

/** Human-readable, session-persistent HDMI diagnostic checkpoints. */
object HdmiCheckState {
    const val UNKNOWN = "UNKNOWN"
    const val RUNNING = "RUNNING"
    const val PASS = "PASS"
    const val FAIL = "FAIL"
    const val WARN = "WARN"

    private const val PREFS = "hdmi_check_state"

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        set(context, "tv_service", RUNNING, "جارٍ فحص خدمة TV Input")
        set(context, "hdmi1", RUNNING, "جارٍ البحث عن HDMI 1")
        set(context, "video", UNKNOWN, "لم يصل تأكيد إشارة الفيديو بعد")
        set(context, "pixelcopy", UNKNOWN, "لم يصل اختبار PixelCopy بعد")
        set(context, "shizuku", UNKNOWN, "لم يُختبر اتصال Shizuku بعد")
        set(context, "shizuku_capture", UNKNOWN, "لم يُختبر التقاط Shizuku بعد")
        set(context, "projection", UNKNOWN, "لم يُختبر التقاط MediaProjection بعد")
        set(context, "unified_test", UNKNOWN, "المسارات مستقلة في هذا الإصدار؛ اختبر الصورة وShizuku كلٌّ بزر منفصل")
        set(context, "ps5_image", UNKNOWN, "لم يتم التأكد بصرياً من ظهور صورة PS5")
        set(context, "pipeline", UNKNOWN, "لم يبدأ مسار OCR والترجمة بعد")
        set(context, "translation", UNKNOWN, "لم تصل نتيجة ترجمة بعد")
    }

    fun set(context: Context, key: String, status: String, detail: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("${key}_status", status)
            .putString("${key}_detail", detail)
            .apply()
    }

    private fun line(context: Context, key: String, title: String): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val status = p.getString("${key}_status", UNKNOWN) ?: UNKNOWN
        val detail = p.getString("${key}_detail", "لم يتم الاختبار") ?: "لم يتم الاختبار"
        val mark = when (status) {
            PASS -> "[✓ ناجح]"
            FAIL -> "[✗ فشل]"
            RUNNING -> "[... جارٍ]"
            WARN -> "[! يحتاج تأكيداً]"
            else -> "[- لم يُختبر]"
        }
        return "$mark $title\n   $detail"
    }

    fun summary(context: Context): String = listOf(
        "ملخص فحص TarjimPlay — اقرأ الحالة والتفصيل تحت كل بند",
        "",
        line(context, "tv_service", "خدمة مداخل التلفاز"),
        "",
        line(context, "hdmi1", "مدخل PS5 نفسه (كيبل HDMI 1؛ قد يظهر باسم PlayStation 5)"),
        "",
        line(context, "video", "وصول إشارة الفيديو إلى TvView"),
        "",
        line(context, "pixelcopy", "مسار التقاط إطار HDMI عبر PixelCopy"),
        "",
        line(context, "projection", "مسار التقاط الشاشة عبر MediaProjection"),
        "",
        line(context, "unified_test", "الاختبار الموحّد (غير مستخدم؛ الاختبارات مستقلة)"),
        "",
        line(context, "shizuku_capture", "مسار التقاط الشاشة عبر Shizuku / ADB"),
        "",
        line(context, "shizuku", "اتصال Shizuku وصلاحيته"),
        "",
        line(context, "ps5_image", "التأكد من أن الصورة هي صورة PS5 فعلاً"),
        "",
        line(context, "pipeline", "تشغيل مسار OCR واكتشاف النص"),
        "",
        line(context, "translation", "وصول نتيجة الترجمة إلى الشاشة"),
        "",
        "توضيح التوصيل: اسم PlayStation 5 الذي تعرضه TCL هو الاسم الودّي للمدخل نفسه الموصول بكيبل HDMI 1؛ لا يعني وجود مدخلين مختلفين. اختبار MediaProjection يعرض الصورة داخل TarjimPlay مباشرة بعد التقاطها. لا يبدأ OCR أو الترجمة تلقائياً."
    ).joinToString("\n")
}
