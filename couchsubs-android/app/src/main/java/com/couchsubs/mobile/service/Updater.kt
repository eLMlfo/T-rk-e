package com.couchsubs.mobile.service

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.couchsubs.mobile.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uygulama içi güncelleme: GitHub'daki "sesli" sürümüne bakar, daha yeniyse indirip kurulum ekranını açar.
 * İndir-sil-kur döngüsü (ve yarım inen dosyadan "Paket geçersiz") olmaz.
 */
object Updater {
    private const val API = "https://api.github.com/repos/eLMlfo/T-rk-e/releases/tags/sesli"
    const val APK = "https://github.com/eLMlfo/T-rk-e/releases/download/sesli/CouchSubs-sesli.apk"

    fun build(name: String): Int? = Regex("sesli-(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull()

    val current: Int? get() = build(BuildConfig.VERSION_NAME)

    /** Yayındaki sürüm numarası (ağ isteği; ana iş parçacığında çağırma). */
    fun latest(): Int? = runCatching {
        val c = URL(API).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        val json = JSONObject(c.inputStream.bufferedReader().readText())
        build(json.optString("body")) ?: build(json.optString("name"))
    }.getOrNull()

    fun canInstall(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun askInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** İndirir; bitince kurulum ekranını açar. */
    fun downloadAndInstall(context: Context, version: Int, onDone: (String) -> Unit) {
        val app = context.applicationContext
        val dm = app.getSystemService(DownloadManager::class.java)
        val request = DownloadManager.Request(Uri.parse(APK))
            .setTitle("CouchSubs sesli-$version")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(app, null, "CouchSubs-sesli-$version.apk")
        app.getExternalFilesDir(null)?.listFiles()?.filter { it.name.endsWith(".apk") }?.forEach { it.delete() }
        val id = dm.enqueue(request)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                runCatching { app.unregisterReceiver(this) }
                val uri = dm.getUriForDownloadedFile(id)
                if (uri == null) { onDone("İndirme başarısız oldu, tekrar dene."); return }
                val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { app.startActivity(install); onDone("İndi. Açılan ekranda 'Güncelle'ye bas.") }
                    .onFailure { onDone("Kurulum ekranı açılamadı: ${it.message}") }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(receiver, filter)
    }
}
