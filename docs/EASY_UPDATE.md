# التحديث السهل

## مرة واحدة فقط (تجهيز)

1. حمّل ملف المشروع الجديد من المحادثة إلى هاتفك.
2. في Termux نفّذ هذه الأوامر واحداً واحداً:

```
unzip -o ~/storage/downloads/TarjimPlay_vX.zip (اسم الملف الذي حمّلته) -d ~
```
```
cp ~/TarjimPlay/tools/update.sh ~/tp.sh
```
```
echo "alias tp='bash ~/tp.sh'" >> ~/.bashrc
```
```
source ~/.bashrc
```
```
tp
```

عند أول تشغيل لـ `tp` يطلب منك لصق الـ Token (مرة واحدة)، ويحفظه داخل Termux على هاتفك فقط.

## كل تحديث بعد ذلك

1. حمّل ملف zip الجديد من المحادثة.
2. افتح Termux واكتب:

```
tp
```

انتهى. السكربت يأخذ أحدث ملف `TarjimPlay*.zip` من التنزيلات، ويرفعه إلى GitHub، فيبدأ البناء تلقائياً.

## تحميل الـ APK

الرابط ثابت دائماً ويعطيك أحدث نسخة:

```
https://github.com/albzazmostafa-ux/TarjimPlay/releases/latest/download/TarjimPlay-debug.apk
```

اكتبه مرة واحدة في Downloader على التلفاز، وفي كل تحديث أعد فتحه نفسه.

## إن فشل البناء

افتح GitHub ← Actions ← اضغط على آخر عملية. ستجد في أعلى الصفحة صندوقاً اسمه **Build errors**. صوّره وأرسله.
