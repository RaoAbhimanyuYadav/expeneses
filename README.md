# Expenses Android App

Ready-to-build Android Kotlin + WebView project wrapping the updated Expenses web app, complete with native APK bridges and an automated GitHub Actions build workflow.

## What Was Fixed & Added

1. **Native APK Bridges (`MainActivity.kt`):**
   - **PDF & Backup Export:** Saves PDFs and JSON backups directly to your Android device's **Downloads** folder via `MediaStore.Downloads` (Android 10+) with a fallback for older Android versions.
   - **Native File Picker:** Enables `<input type="file">` inside Android WebView so **Import Data** opens the Android file picker.
   - **Hardware Back Button:** Wired directly to `window.appBack()` with double-back to exit from the Home screen.
   - **Persistent Storage:** `domStorageEnabled` and `WebViewAssetLoader` (`https://appassets.androidplatform.net/assets/index.html`) keep `localStorage` persistent across restarts.
2. **Export & Import Data (Device-to-Device Transfer):**
   - Tap **Export Data** on the Home screen to save a complete JSON backup (`Expenses-Backup-YYYY-MM-DD.json`) containing all names, transactions, categories, and price list items.
   - Tap **Import Data** on another device to **Merge** or **Replace All** data from that backup file.
3. **UI & Behavior Updates:**
   - Home page names are sorted by **last modified** (newest activity at the top).
   - Removed all `+` / `-` signs on balances and removed `Net:` + `+/-` on the person transactions header.
   - Reordered the **Add / Edit Entry** modal: **Save** button on the right of the header, followed by **Spent / Received**, **Amount**, **Category**, **Short Info**, and **Date / Time**, with all "(Optional)" text removed.

## How to Build the APK Automatically with GitHub Actions

1. Create a new repository on GitHub (public or private).
2. Extract this ZIP and upload/push all files (including the hidden `.github/workflows/build-apk.yml` file) to the `main` branch.
3. Open the **Actions** tab in your GitHub repository.
4. Click **Build Android APK** (it starts automatically on push, or click **Run workflow**).
5. Once the workflow finishes (~2 minutes), download the **Expenses-APK** artifact from the bottom of the workflow run, unzip it, and install `Expenses.apk` on your Android device.

## Building Locally in Android Studio

Open the extracted `expenses-android` folder in Android Studio, wait for Gradle sync, and click **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
