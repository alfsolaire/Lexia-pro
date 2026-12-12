package com.lexia.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.lexia.player.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Mises à jour automatiques de la version installée directement (Downloader) :
 * la CI publie version.json à côté de l'APK dans la release « latest ».
 * La version Amazon n'en a pas : c'est l'Appstore qui la met à jour.
 */
object Updater {
    private const val BASE = "https://github.com/alfsolaire/Lexia-pro/releases/latest/download/"
    private const val VERSION_URL = BASE + "version.json"
    private const val APK_URL = BASE + "LexiaPlayer.apk"

    data class Release(val versionCode: Int, val versionName: String)

    val enabled: Boolean get() = BuildConfig.FLAVOR == "direct"

    /** Version plus récente disponible, ou null. Silencieux en cas d'échec (pas de réseau…). */
    suspend fun check(): Release? {
        if (!enabled) return null
        return runCatching {
            val json = JSONObject(Http.get(VERSION_URL))
            Release(json.getInt("versionCode"), json.optString("versionName"))
        }.getOrNull()?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    /** Télécharge l'APK dans le cache, en signalant l'avancement (0..100). */
    suspend fun download(context: Context, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "LexiaPlayer.apk")
        val request = Request.Builder().url(APK_URL).header("User-Agent", Http.USER_AGENT).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("empty")
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != last) {
                                last = pct
                                withContext(Dispatchers.Main) { onProgress(pct) }
                            }
                        }
                    }
                }
            }
        }
        file
    }

    /** true si l'appli a le droit d'installer des applications (réglage « sources inconnues »). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Ouvre le réglage qui autorise Alf TV Pro à installer ses mises à jour. */
    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    /** Lance l'écran d'installation d'Android (l'utilisateur confirme). */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
