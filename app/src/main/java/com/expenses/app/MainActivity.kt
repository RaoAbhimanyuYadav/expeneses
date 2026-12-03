package com.expenses.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.documentfile.provider.DocumentFile
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "expenses_native_prefs"
        private const val KEY_BACKUP_TREE_URI = "backup_tree_uri"
        private const val BACKUP_CHANNEL_ID = "expenses_auto_backup"
        private const val BACKUP_PREFIX = "Expenses-AutoBackup-"
        private const val MAX_FILE_BYTES = 15 * 1024 * 1024
    }

    private var rootContainer: FrameLayout? = null
    private var webView: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var isExternalPickerOpen = false

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            isExternalPickerOpen = false
            val callback = filePathCallback
            filePathCallback = null
            if (callback == null) return@registerForActivityResult

            val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
            if (uri != null) {
                callback.onReceiveValue(arrayOf(uri))
            } else {
                callback.onReceiveValue(null)
            }
        }

    private val folderPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            isExternalPickerOpen = false
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(uri, flags)
                } catch (_: SecurityException) {
                }
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_BACKUP_TREE_URI, uri.toString())
                    .apply()
                val label = DocumentFile.fromTreeUri(this, uri)?.name ?: "Selected folder"
                val safeJsLabel = JSONObject.quote(label)
                webView?.evaluateJavascript(
                    "window.onBackupFolderSelected && window.onBackupFolderSelected($safeJsLabel)",
                    null
                )
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            isExternalPickerOpen = false
        }

    private val legacyStoragePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            isExternalPickerOpen = false
        }

    private fun updateSystemBarAppearance(mode: String? = null) {
        val isDark = when (mode) {
            "dark" -> true
            "light" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val barColor = if (isDark) Color.parseColor("#151d18") else Color.parseColor("#16654a")
        rootContainer?.setBackgroundColor(barColor)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = !isDark
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        createBackupNotificationChannel()

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootContainer = root

        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        webView = wv
        root.addView(wv)
        setContentView(root)
        updateSystemBarAppearance()

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }

        wv.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                if (uri.scheme == "https" && uri.host == "appassets.androidplatform.net") {
                    return false
                }
                if (uri.scheme == "http" || uri.scheme == "https") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: Exception) {
                    }
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf("application/json", "text/plain", "*/*")
                    )
                }
                return try {
                    isExternalPickerOpen = true
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    isExternalPickerOpen = false
                    this@MainActivity.filePathCallback = null
                    Toast.makeText(
                        this@MainActivity,
                        "Unable to open file picker",
                        Toast.LENGTH_SHORT
                    ).show()
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView?.evaluateJavascript("window.appBack && window.appBack()", null)
            }
        })

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            isExternalPickerOpen = true
            legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        wv.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onStop() {
        super.onStop()
        if (!isExternalPickerOpen && !isChangingConfigurations) {
            webView?.evaluateJavascript("window.onAppBackgrounded && window.onAppBackgrounded()", null)
        }
    }

    override fun onResume() {
        super.onResume()
        webView?.evaluateJavascript("window.onAppResumed && window.onAppResumed()", null)
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.removeJavascriptInterface("AndroidBridge")
            wv.webChromeClient = null
            wv.webViewClient = WebViewClient()
            wv.destroy()
        }
        webView = null
        rootContainer = null
        super.onDestroy()
    }

    private fun createBackupNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                BACKUP_CHANNEL_ID,
                "Automatic Backups",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Confirms when scheduled Expenses backups are saved"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun showBackupNotification(fileName: String, keepCount: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notif = NotificationCompat.Builder(this, BACKUP_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Expenses backup saved")
            .setContentText("Saved $fileName (keeping last $keepCount)")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(1001, notif)
        } catch (_: SecurityException) {
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('.')
        val limited = if (cleaned.length > 80) cleaned.take(80) else cleaned
        return if (limited.isEmpty()) "expenses_file" else limited
    }

    private fun writeBytesToDownloads(bytes: ByteArray, safeName: String, mimeType: String): Boolean {
        if (bytes.size > MAX_FILE_BYTES) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            val hasPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val dir = if (hasPerm) {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            } else {
                getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            }
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, safeName)
            FileOutputStream(outFile).use { it.write(bytes) }
            true
        }
    }

    private fun pruneDownloadsAutoBackups(keepCount: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.DATE_ADDED
            )
            val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("${BACKUP_PREFIX}%.json")
            val sortOrder = "${MediaStore.Downloads.DATE_ADDED} DESC"
            val ids = mutableListOf<Long>()
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                while (cursor.moveToNext()) {
                    ids.add(cursor.getLong(idCol))
                }
            }
            if (ids.size > keepCount) {
                ids.drop(keepCount).forEach { id ->
                    val uri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                    try {
                        contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
            }
        } else {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val files = dir.listFiles { f ->
                f.isFile && f.name.startsWith(BACKUP_PREFIX) && f.name.endsWith(".json")
            }?.sortedByDescending { it.lastModified() } ?: return
            if (files.size > keepCount) {
                files.drop(keepCount).forEach { it.delete() }
            }
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun isBiometricAvailable(): Boolean {
            val mgr = BiometricManager.from(this@MainActivity)
            val res = mgr.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            return res == BiometricManager.BIOMETRIC_SUCCESS
        }

        @JavascriptInterface
        fun promptBiometric() {
            runOnUiThread {
                val executor = ContextCompat.getMainExecutor(this@MainActivity)
                val prompt = BiometricPrompt(
                    this@MainActivity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            webView?.evaluateJavascript(
                                "window.onBiometricResult && window.onBiometricResult(true)",
                                null
                            )
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            webView?.evaluateJavascript(
                                "window.onBiometricResult && window.onBiometricResult(false)",
                                null
                            )
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock Expenses")
                    .setSubtitle("Use your fingerprint to continue")
                    .setNegativeButtonText("Use PIN")
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                    .build()
                try {
                    prompt.authenticate(info)
                } catch (_: Exception) {
                    webView?.evaluateJavascript(
                        "window.onBiometricResult && window.onBiometricResult(false)",
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun saveFile(base64Data: String, fileName: String, mimeType: String): Boolean {
            val safeName = sanitizeFileName(fileName)
            return try {
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                writeBytesToDownloads(bytes, safeName, mimeType)
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "Failed to save file",
                        Toast.LENGTH_LONG
                    ).show()
                }
                false
            }
        }

        @JavascriptInterface
        fun pickBackupFolder() {
            runOnUiThread {
                try {
                    isExternalPickerOpen = true
                    folderPickerLauncher.launch(null)
                } catch (_: Exception) {
                    isExternalPickerOpen = false
                    Toast.makeText(
                        this@MainActivity,
                        "Unable to open folder picker",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun getBackupFolderName(): String {
            val saved = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BACKUP_TREE_URI, null) ?: return ""
            return try {
                val tree = DocumentFile.fromTreeUri(this@MainActivity, Uri.parse(saved))
                if (tree != null && tree.canWrite()) tree.name ?: "Selected folder" else ""
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun saveAutoBackup(jsonData: String, fileName: String, keepCount: Int, notify: Boolean): Boolean {
            val safeName = sanitizeFileName(fileName)
            val limit = keepCount.coerceIn(1, 50)
            val bytes = jsonData.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_FILE_BYTES) return false

            return try {
                val savedUriStr = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_BACKUP_TREE_URI, null)
                val tree = savedUriStr?.let {
                    DocumentFile.fromTreeUri(this@MainActivity, Uri.parse(it))
                }
                val saved = if (tree != null && tree.canWrite()) {
                    val doc = tree.createFile("application/json", safeName) ?: return false
                    contentResolver.openOutputStream(doc.uri)?.use { it.write(bytes) } ?: return false
                    val backups = tree.listFiles()
                        .filter {
                            it.isFile &&
                                (it.name?.startsWith(BACKUP_PREFIX) == true) &&
                                (it.name?.endsWith(".json") == true)
                        }
                        .sortedByDescending { it.lastModified() }
                    if (backups.size > limit) {
                        backups.drop(limit).forEach { it.delete() }
                    }
                    true
                } else {
                    val ok = writeBytesToDownloads(bytes, safeName, "application/json")
                    if (ok) pruneDownloadsAutoBackups(limit)
                    ok
                }
                if (saved && notify) {
                    showBackupNotification(safeName, limit)
                }
                saved
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun requestNotificationPermission() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                runOnUiThread {
                    isExternalPickerOpen = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        @JavascriptInterface
        fun setTheme(mode: String) {
            runOnUiThread {
                val nightMode = when (mode) {
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
                AppCompatDelegate.setDefaultNightMode(nightMode)
                updateSystemBarAppearance(mode)
            }
        }

        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finish() }
        }
    }
}
