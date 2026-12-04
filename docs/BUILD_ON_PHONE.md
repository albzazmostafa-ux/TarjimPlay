# بناء الـ APK من الهاتف فقط

الفكرة: نرفع المشروع إلى GitHub، فيبنيه GitHub في السحابة، ثم تحمّل الـ APK إلى الهاتف أو التلفاز. لا تحتاج حاسوباً.

## ما تحتاجه
- هاتف Android، وتطبيق **Termux** من F-Droid (ليس من Play Store، لأن النسخة هناك قديمة).
- حساب GitHub مجاني.
- ملف المشروع: `TarjimPlay_v0.4.zip`، وقد تم تنزيله على الهاتف.

## الخطوة 1: إنشاء مستودع في GitHub
1. افتح github.com من المتصفح، وسجّل الدخول.
2. اضغط **New** لإنشاء مستودع جديد، واسمه `TarjimPlay`.
3. اتركه فارغاً (لا تضف README أو .gitignore من الموقع).

## الخطوة 2: إنشاء رمز الوصول (Token)
1. من الإعدادات: Settings → Developer settings → Personal access tokens → Fine-grained tokens.
2. اختر **Generate new token**، واختر المستودع `TarjimPlay`.
3. في Repository permissions اختر **Contents: Read and write**.
4. انسخ الرمز واحفظه. **لا تنشره في أي محادثة.**

## الخطوة 3: رفع المشروع من Termux
افتح Termux، ثم نفّذ الأوامر بالترتيب:

```
pkg update -y
pkg install -y git unzip curl
termux-setup-storage
```
اسمح للتطبيق بالوصول إلى التخزين عند الظهور.

```
cd ~
unzip ~/storage/downloads/TarjimPlay_v0.4.zip
cd TarjimPlay
curl -fsSL -o LICENSE https://www.gnu.org/licenses/agpl-3.0.txt
git init -b main
git config user.name "your name"
git config user.email "you@example.com"
git add .
git commit -m "Initial project"
git remote add origin https://github.com/اسم_حسابك/TarjimPlay.git
git push -u origin main
```
عند طلب كلمة المرور، ألصق الـ Token (لن يظهر أثناء اللصق، وهذا طبيعي). اسم المستخدم هو اسم حسابك في GitHub.

## الخطوة 4: انتظار البناء
1. افتح المستودع في GitHub، ثم تبويب **Actions**.
2. ستجد عملية اسمها **Build APK** تعمل. الأولى تستغرق 5 إلى 15 دقيقة.
3. إذا نجحت (علامة خضراء)، ادخل إلى **Releases** وستجد آخر بناء بملف `TarjimPlay-debug.apk`.
4. إذا فشلت (علامة حمراء)، افتح الخطوة الحمراء وصوّر الشاشة أو انسخ آخر 20 سطراً من الخطأ، وأرسلها لي.

## الخطوة 5: تثبيت الـ APK على التلفاز
1. على التلفاز: Settings → Apps → Security & restrictions (أو ما يشابهها)، وفعّل **Unknown sources** لتطبيق Downloader بعد تثبيته.
2. ثبّت تطبيق **Downloader** من متجر Google Play على التلفاز.
3. افتح Downloader، واكتب رابط ملف الـ APK من صفحة Releases، ثم حمّله وثبّته.
4. قد يحذرك النظام من التطبيق لأنه بناء تجريبي. هذا متوقع، اختر المتابعة.

## ملاحظة عن الجزء الثاني من CI
مهمة **chiaki-api** تجمع ملفات مصدر Chiaki وتنتج ملفاً اسمه `chiaki-android-api`. نحتاج هذا الملف لكتابة جسر الاتصال مع PS5. حمّله من تبويب Actions (في نهاية تشغيل البناء)، وأرسله لي كما هو.
