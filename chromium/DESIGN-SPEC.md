# Velira Chromium UI spec — match prototype v7 exactly
Reference: velira-prototype v7 (exact Shade screenshots + Chromium
additions/removals). Do not redesign.
- Language chooser, profiles home, new-profile + URnetwork dialogs
- Opened profile: top bar, Google search, circular shortcuts + edit pencils
- Side menu incl. الإضافات/كلمات السر/ترجمة الصفحة, NO عارض PDF
- Extensions screen: store install, core Stands/Pie/Popup أساسية مدمجة
- Profile settings without built-in adblock degree/filters/exceptions;
  keep منع النقل التلقائي/الحماية/تخطي YouTube/fingerprint/URnetwork
- Customization with all 12 designs, general settings
- Forced-update blocking panel «تحديث إجباري» (تحديث الآن only)
- Activation installer: code entry, device-matched split download
- Small icons, content below status bar, Arabic RTL, purple shield

## Locked spec (Ramy, 2026-12-09)
> التصميم حسب النموذج الاولي velira 7 مع ازالة قارئ pdf من القائمة الجانبية ولوحة تحديث إجباري عند تحديث الملفات على github

- Design exactly as prototype Velira v7 — no redesign.
- Remove the PDF reader (عارض PDF / قارئ pdf) from the side menu.
- Forced-update panel «تحديث إجباري»: when the release files are updated on GitHub and the activation-server manifest raises `minVersion` above the installed version, show the blocking panel (تحديث الآن only, no dismiss/later). The panel is triggered via the activation server manifest `minVersion`, not a public GitHub manifest.
