# Ghader Browser — Android

متصفح Android باسم **Ghader Browser**، بواجهة عربية/إنجليزية ومحرك GeckoView.

## الحالة الحالية

- محرك GeckoView مدمج، وبناء ARM64 تجريبي ناجح في GitHub Actions.
- اتصال SOCKS5 التجريبي يعمل عبر Android VpnService/Hev tunnel.
- توجد اختبارات JVM وسياسات تنقّل وملفات قبول أمنية.
- يوجد عمل غير مكتمل قبل الإصدار العام: التحقق على جهاز فعلي من تسريب DNS/IPv4/IPv6/WebRTC، تعافي الخدمة عند انهيار العملية أو النفق، وعزل بيانات GeckoView بين الملفات الشخصية.
- لا تعتبر نسخة Debug أو نجاح CI دليلاً على اجتياز هذه الاختبارات. لا يوجد ضمان إخفاء هوية أو منع كشف كامل.

## البناء المحلي

المتطلبات: Android Studio حديث، JDK 17، Android SDK كما هو محدد في `app/build.gradle.kts`، وبيئة ARM64 للتثبيت المستهدف.

لإنشاء نسخة Debug:

```bash
gradle --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## إصدار Release موقّع

يوجد workflow يدوي باسم **Ghader signed Android release candidate**. لا يعمل إلا بعد تأكيد اجتياز اختبارات القبول على جهاز فعلي.

أضف القيم التالية في GitHub Actions Secrets، ولا ترفع ملف keystore أو كلمات المرور إلى المستودع:

- `GHADER_KEYSTORE_BASE64`: ملف keystore مشفّر بصيغة Base64.
- `GHADER_KEYSTORE_PASSWORD`: كلمة مرور keystore.
- `GHADER_KEY_ALIAS`: اسم المفتاح.
- `GHADER_KEY_PASSWORD`: كلمة مرور المفتاح.

يتحقق Gradle من وجود بيانات التوقيع ويرفض بناء Release بدونها؛ لا يوجد رجوع تلقائي إلى مفتاح Debug. ينتج workflow ملف APK موقّعاً مع SHA-256، ويحتفظ به كـ artifact مرشح إصدار، وليس نشراً تلقائياً على المتجر.

## متطلبات ما قبل النشر

1. اجتياز جميع اختبارات `GHADER_PROXY_ACCEPTANCE_TESTS.md` ذات الصلة مع أدلة فعلية.
2. التحقق من عزل ملفات GeckoView ومسح البيانات على الجهاز.
3. مراجعة Manifest والصلاحيات والاعتماديات وإعدادات النسخة Release.
4. مراجعة سياسة الخصوصية وحقوق GeckoView وHev ومصادر التبعيات.
5. توقيع الإصدار بمفتاح محفوظ خارج GitHub repository، مع نسخة احتياطية آمنة لدى مالك التطبيق.

## المحرك

GeckoView هو المحرك المعتمد لمسار الاستقرار الحالي. Cromite ليس جزءاً من إصدار هذا المسار حتى تتوفر نسخة محدثة متوافقة وتنجح مراجعة المصدر والبناء والاختبارات الأمنية.
