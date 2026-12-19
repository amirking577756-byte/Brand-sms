# Brand SMS Support

A polished native Android client for the Brand SMS Support backend at `https://brandsmssupport.novahost.xyz`.

## Build the APK

Push this repository to GitHub on `main` or `master`, or open **Actions → Build APK → Run workflow**. GitHub Actions builds `app-debug.apk` and publishes it as the `Brand-SMS-Support-apk` artifact. Download the artifact ZIP from the completed workflow run and install the APK on Android.

The `backend/` folder is the supplied PHP + SQLite support backend and is kept alongside the mobile client for deployment reference. No backend secrets are included in the Android build.
