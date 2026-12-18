package com.cartesignal.app.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.app.NotificationCompat
import com.cartesignal.app.R
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.ui.MainActivity
import java.io.File

/**
 * Reçoit le résultat de l'installation : si l'installation est réussie ET que la
 * version installée est >= la version attendue, on supprime l'ancien APK téléchargé.
 */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateManager.ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val expected = intent.getLongExtra(UpdateManager.EXTRA_EXPECTED_VERSION, -1L)
        val apkPath = intent.getStringExtra(UpdateManager.EXTRA_APK_PATH)
        val prefs = context.getSharedPreferences(SignalMapApp.PREFS_NAME, Context.MODE_PRIVATE)
        val nm = context.getSystemService(NotificationManager::class.java)
        // avertit l'UI (écran Réglages) du résultat réel de l'installation
        runCatching {
            SignalMapApp.instance.installEvents.tryEmit(
                com.cartesignal.app.update.InstallEvent(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), expected, apkPath)
            )
        }

        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                val installed = UpdateManager.installedVersionCode(context)
                if (expected > 0 && installed >= expected) {
                    // installation vérifiée → on supprime l'ancienne version téléchargée
                    if (apkPath != null) runCatching { File(apkPath).delete() }
                    prefs.edit().putLong(KEY_LAST_INSTALLED, installed).apply()
                    notify(
                        context, nm,
                        context.getString(R.string.update_installed_title),
                        context.getString(R.string.update_installed_body, installed)
                    )
                } else {
                    notify(
                        context, nm,
                        context.getString(R.string.update_verify_failed_title),
                        context.getString(R.string.update_verify_failed_body, installed, expected)
                    )
                }
            }
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // l'OS demande une confirmation : on rouvre l'app via la notification
                val pm = context.packageManager
                val launch = pm.getLaunchIntentForPackage(context.packageName)?.let { li ->
                    PendingIntent.getActivity(
                        context, 0, li,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }
                notify(context, nm, "CarteSignal", "Confirme l'installation de la mise à jour.", launch)
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "?"
                prefs.edit().putString(KEY_LAST_UPDATE_ERROR, msg).apply()
                notify(
                    context, nm,
                    context.getString(R.string.update_failed_title),
                    msg
                )
            }
        }
    }

    private fun notify(
        context: Context,
        nm: NotificationManager?,
        title: String,
        body: String,
        launch: PendingIntent? = null
    ) {
        val b = NotificationCompat.Builder(context, SignalMapApp.CHANNEL_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
        if (launch != null) b.setContentIntent(launch)
        nm?.notify(NOTIF_UPDATE_ID, b.build())
    }

    companion object {
        const val KEY_LAST_INSTALLED = "last_installed_version"
        const val KEY_LAST_UPDATE_ERROR = "last_update_error"
        const val NOTIF_UPDATE_ID = 4102
    }
}
