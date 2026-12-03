# Expenses Android App (Play Store Ready)

Android Kotlin + WebView project for the Expenses tracker, hardened for Google Play Store submission (Target SDK 35, Scoped Storage / SAF, minimal compliant permissions) with automated GitHub Actions builds for both `.apk` and `.aab`.

## Key Features & Fixes

- **Play Store–Compliant Permissions:** Uses Android's Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) and `MediaStore.Downloads` instead of restricted broad storage permissions, requests `POST_NOTIFICATIONS` on Android 13+ only when backup notifications are enabled, and scopes `WRITE_EXTERNAL_STORAGE` strictly to Android 7–9 (`maxSdkVersion="28"`).
- **Automatic Backups with Retention Limit:** Configure frequency (`Off`, `Daily`, `Every 3 Days`, `Weekly`, `Monthly`), pick a backup folder, and choose how many recent backups to keep (`Last 3` to `Last 30`)—older automatic backups are pruned automatically.
- **Clean UI & Settings Screen:** Circular `+` button on the bottom-right; **Settings (⚙)** houses Light/Dark/System theme, Automatic Backup, Export/Import Data, and Export Full PDF; inline Edit/Delete buttons removed from transaction rows (tap any entry to edit or delete); all dates displayed as `DD-MM-YYYY`.
- **Security & Stability Hardening:** Strict Content-Security-Policy, disabled WebView `allowFileAccess`/`allowContentAccess`, safe URL scheme allowlist, proper WebView teardown in `onDestroy()` to prevent memory leaks, `android:allowBackup="false"` with explicit extraction rules, sanitized JSON import (10 MB cap + prototype-pollution guard), canvas buffer cleanup after PDF export, and null/division-by-zero guards.

## Building Automatically with GitHub Actions

1. Create a GitHub repository and push all extracted files (including `.github/workflows/build-apk.yml`) to `main`.
2. Open the **Actions** tab and wait ~2 minutes for **Build Android APK & Play Store AAB** to finish.
3. Download **Expenses-APK** to install `Expenses.apk` directly on your phone, or **Expenses-PlayStore-AAB** (sign with your Play Console upload keystore before publishing).
