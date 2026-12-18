package com.cartesignal.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.cartesignal.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Événement de résultat d'installation émis vers l'UI. */
data class InstallEvent(
    val status: Int,
    val message: String?,
    val expectedVersionCode: Long,
    val apkPath: String?
)

/** Métadonnées d'une mise à jour publiées dans le fichier JSON distant. */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String?,
    val notes: String?,
    val sizeBytes: Long
) {
    fun isNewerThanCurrent(): Boolean = versionCode > BuildConfig.VERSION_CODE
}

/**
 * Système de mise à jour intégré :
 * 1. lit un JSON publié (ex. raw GitHub) : { versionCode, versionName, apkUrl, sha256, notes, sizeBytes }
 * 2. télécharge l'APK en local avec progression
 * 3. vérifie l'empreinte SHA-256 si fournie
 * 4. installe via le PackageInstaller système
 * 5. après installation vérifiée, supprime l'ancien APK téléchargé
 */
object UpdateManager {

    /** URL raw du version.json sur le dépôt GitHub (modifiable aussi dans Réglages). */
    const val DEFAULT_UPDATE_URL =
        "https://raw.githubusercontent.com/happybug01/CarteSignal/main/update/version.json"

    const val ACTION_INSTALL_STATUS = "com.cartesignal.app.action.INSTALL_STATUS"
    const val EXTRA_EXPECTED_VERSION = "expected_version"
    const val EXTRA_APK_PATH = "apk_path"

    /** Plafonds anti-remplissage-disque / anti-MoM. */
    const val MAX_JSON_BYTES = 1L * 1024 * 1024      // 1 Mo pour le version.json
    const val MAX_APK_BYTES = 300L * 1024 * 1024     // 300 Mo pour un APK

    fun currentVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()
    fun currentVersionName(): String = BuildConfig.VERSION_NAME

    /** Refuse toute URL non HTTPS (le clairtext est de toute façon bloqué par l'OS). */
    private fun requireHttps(url: String) {
        val scheme = runCatching { java.net.URI(url).scheme }.getOrNull()
        if (!scheme.equals("https", ignoreCase = true)) {
            error("URL non sécurisée refusée (https obligatoire) : $url")
        }
    }

    /** Retourne la mise à jour disponible (null si l'app est à jour). */
    suspend fun checkForUpdate(url: String): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            requireHttps(url)
            val json = fetchText(url, 15_000) ?: return@runCatching null
            val o = JSONObject(json)
            val info = UpdateInfo(
                versionCode = o.getLong("versionCode"),
                versionName = o.getString("versionName"),
                apkUrl = o.getString("apkUrl"),
                sha256 = o.optString("sha256").ifBlank { null },
                notes = o.optString("notes").ifBlank { null },
                sizeBytes = o.optLong("sizeBytes", 0L)
            )
            info.takeIf { it.isNewerThanCurrent() }
        }
    }

    /** Télécharge l'APK et vérifie son empreinte. Retourne le fichier local. */
    suspend fun downloadUpdate(
        info: UpdateInfo,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            requireHttps(info.apkUrl)
            dest.parentFile?.mkdirs()
            val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "CarteSignal/${BuildConfig.VERSION_NAME}")
            conn.connect()
            val total = conn.contentLengthLong
            if (total > MAX_APK_BYTES) {
                dest.delete()
                error("APK trop volumineux (${total} o > plafond ${MAX_APK_BYTES} o)")
            }
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (done > MAX_APK_BYTES) {
                            output.close()
                            dest.delete()
                            error("Téléchargement interrompu : plafond de ${MAX_APK_BYTES} o dépassé")
                        }
                        onProgress(done, total)
                    }
                }
            }
            if (!info.sha256.isNullOrBlank()) {
                val digest = sha256File(dest)
                if (!digest.equals(info.sha256, ignoreCase = true)) {
                    dest.delete()
                    error("Empreinte SHA-256 invalide (attendu ${info.sha256}, obtenu $digest)")
                }
            }
            dest
        }
    }

    private fun sha256File(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetchText(url: String, timeoutMs: Int): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("User-Agent", "CarteSignal/${BuildConfig.VERSION_NAME}")
        if (conn.responseCode != 200) return null
        // plafond de lecture : un JSON de mise à jour ne dépasse jamais 1 Mo
        return conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_JSON_BYTES) return@use null
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8)
        }
    }

    /** Lance l'installation de l'APK via le PackageInstaller système. */
    fun installApk(context: Context, apk: File, expectedVersionCode: Long) {
        val pm = context.packageManager
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("update.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { input -> input.copyTo(out) }
            }
            val intent = Intent(ACTION_INSTALL_STATUS)
                .setPackage(context.packageName)
                .putExtra(EXTRA_EXPECTED_VERSION, expectedVersionCode)
                .putExtra(EXTRA_APK_PATH, apk.absolutePath)
            val pi = PendingIntent.getBroadcast(
                context,
                sessionId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pi.intentSender)
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun installedVersionCode(context: Context): Long = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0).longVersionCode
        }
    } catch (_: Exception) {
        -1L
    }
}
