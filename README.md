# BubbleAnything Enabler (LSPosed / Vector)

وحدة LSPosed / Vector خفيفة لتجاوز قيد علم النظام `com.android.wm.shell.disable_bubble_anything_desktop_windowing` في أندرويد 17 (LineageOS 24) على الأجهزة اللوحية، وتفعيل ميزة تحويل أي تطبيق لفقاعة (App Bubbles) دون تعطيل النوافذ العائمة.

## طريقة البناء (GitHub Actions)
1. أنشئ مستودعاً جديداً على GitHub وارفع محتويات هذا الملف المضغوط إليه (بحيث يكون مجلد `.github` في جذر المستودع).
2. افتح تبويب **Actions** وشغّل **Build BubbleAnything LSPosed APK** (يستغرق ~25 ثانية).
3. حمّل الـ Artifact باسم `BubbleAnythingEnabler-v1.0` وفك ضغطه مرة واحدة للحصول على ملف `BubbleAnythingEnabler-v1.0.apk`.

## طريقة التفعيل في Vector / LSPosed
1. ثبّت `BubbleAnythingEnabler-v1.0.apk`.
2. افتح **Vector ← الوحدات ← BubbleAnything Enabler** وفعّلها.
3. تأكد من تحديد النطاق الموصى به (`SystemUI` و`Pixel Launcher` و`System Framework`).
4. أعد تشغيل الجهاز.
