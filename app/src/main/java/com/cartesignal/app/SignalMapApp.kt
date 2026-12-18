package com.cartesignal.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.getSystemService
import com.cartesignal.app.data.Repo
import com.cartesignal.app.data.db.AppDatabase
import com.cartesignal.app.maps.OfflineMapDownloader
import kotlinx.coroutines.flow.MutableStateFlow
import org.osmdroid.config.Configuration
import java.io.File

/** Mode de thème choisi par l'utilisateur. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

class SignalMapApp : Application() {

    val prefs: SharedPreferences by lazy {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    val database: AppDatabase by lazy { AppDatabase.get(this) }
    val repo: Repo by lazy { Repo(this, database, prefs) }
    val downloader: OfflineMapDownloader by lazy { OfflineMapDownloader(this, database.offlineMapDao()) }

    /** Thème : SYSTEM (suit l'OS), LIGHT ou DARK (choix manuel). */
    val themeMode = MutableStateFlow(loadThemeMode())

    /** Vrai si une (ré)installation fraîche n'a trouvé aucune sauvegarde auto → invite à restaurer. */
    val showRestorePrompt = MutableStateFlow(false)

    /** Résultats d'installation des mises à jour (PackageInstaller) — écoutés par l'UI. */
    val installEvents = kotlinx.coroutines.flow.MutableSharedFlow<com.cartesignal.app.update.InstallEvent>(extraBufferCapacity = 16)

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        themeMode.value = mode
    }

    private fun loadThemeMode(): ThemeMode = runCatching {
        ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)!!)
    }.getOrDefault(ThemeMode.SYSTEM)

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Réinstallation de l'app : si une sauvegarde .zip existe dans
        // Téléchargements/CarteSignal/, on la restaure AVANT d'ouvrir Room.
        if (!prefs.contains(com.cartesignal.app.backup.BackupRestore.KEY_DB_INITIALIZED)) {
            val restored = runCatching {
                com.cartesignal.app.backup.BackupRestore.autoRestoreOnFreshInstall(
                    this, prefs, com.cartesignal.app.data.db.AppDatabase.SCHEMA_VERSION
                )
            }.getOrDefault(false)
            // rien trouvé en auto → on proposera à l'utilisateur de choisir le .zip
            showRestorePrompt.value = !restored
            prefs.edit().putBoolean(com.cartesignal.app.backup.BackupRestore.KEY_DB_INITIALIZED, true).apply()
        }
        Configuration.getInstance().apply {
            load(this@SignalMapApp, prefs)
            userAgentValue = "CarteSignal/1.0 (Android, offline-first)"
            osmdroidBasePath = File(filesDir, "osmdroid").apply { mkdirs() }
        }
        val nm = getSystemService<NotificationManager>()!!
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SESSION,
                getString(R.string.channel_session),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.channel_session_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BG,
                getString(R.string.channel_bg),
                NotificationManager.IMPORTANCE_MIN
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_UPDATE,
                getString(R.string.channel_update),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }

    companion object {
        const val PREFS_NAME = "cartesignal_prefs"
        const val CHANNEL_SESSION = "session_tracking"
        const val CHANNEL_BG = "background"
        const val CHANNEL_UPDATE = "updates"
        const val KEY_THEME_MODE = "theme_mode"

        @Volatile
        lateinit var instance: SignalMapApp
            private set
    }
}
