package com.cartesignal.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cartesignal.app.BuildConfig
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.ThemeMode
import com.cartesignal.app.export.GeoJsonExport
import com.cartesignal.app.service.BackgroundScheduler
import com.cartesignal.app.stats.Stats
import com.cartesignal.app.ui.components.PermissionGateCard
import com.cartesignal.app.ui.components.SectionTitle
import com.cartesignal.app.ui.components.TechChip
import com.cartesignal.app.ui.components.hasBackgroundLocation
import com.cartesignal.app.ui.components.hasRequiredPermissions
import com.cartesignal.app.ui.components.requiredPermissions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: SignalMapApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bgEnabled by remember { mutableStateOf(BackgroundScheduler.isEnabled(context)) }
    var bgPermissionRequested by remember { mutableStateOf(false) }
    var permsGranted by remember { mutableStateOf(hasRequiredPermissions(context)) }
    val bgLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        bgPermissionRequested = true
        if (granted && bgEnabled) {
            BackgroundScheduler.enable(context)
        } else if (!granted) {
            // refus de la position en arrière-plan : on remet tout à zéro
            bgEnabled = false
            app.repo.bgEnabled = false
        }
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        permsGranted = requiredPermissions().all { res[it] == true }
        if (permsGranted && bgEnabled && !hasBackgroundLocation(context)) {
            bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    var mockGps by remember { mutableStateOf(app.repo.mockGpsEnabled) }
    var antiJump by remember { mutableStateOf(app.repo.antiJumpEnabled) }
    var sampleSec by remember { mutableStateOf(app.repo.sessionSampleSeconds.toFloat()) }
    var wipeConfirm by remember { mutableStateOf(false) }
    var backupMsg by remember { mutableStateOf<String?>(null) }
    var restoreConfirm by remember { mutableStateOf<android.net.Uri?>(null) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreConfirm = uri
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                val res = com.cartesignal.app.backup.BackupRestore.writeBackupToUri(context, app.repo, uri)
                backupMsg = res.fold(
                    onSuccess = { "Sauvegarde enregistrée (${com.cartesignal.app.backup.BackupRestore.BACKUP_DIR_REL} conseillé). À la réinstallation, l'app la restaurera automatiquement." },
                    onFailure = { "Échec de la sauvegarde : ${it.message}" }
                )
            }
        }
    }

    val lastSample by app.repo.lastSample.collectAsStateWithLifecycle(null)
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Réglages", fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PermissionGateCard(onChanged = { permsGranted = it })

            // ---- Apparence ----
            SectionTitle("Apparence")
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val mode by app.themeMode.collectAsStateWithLifecycle()
                    Text(
                        "Thème : ${when (mode) {
                            ThemeMode.SYSTEM -> "automatique (système)"
                            ThemeMode.LIGHT -> "clair"
                            ThemeMode.DARK -> "sombre"
                        }}",
                        fontWeight = FontWeight.SemiBold
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { i, m ->
                            SegmentedButton(
                                selected = mode == m,
                                onClick = { app.setThemeMode(m) },
                                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)
                            ) {
                                Text(
                                    when (m) {
                                        ThemeMode.SYSTEM -> "Système"
                                        ThemeMode.LIGHT -> "Clair"
                                        ThemeMode.DARK -> "Sombre"
                                    }
                                )
                            }
                        }
                    }
                    Text(
                        "En « Système », l'app suit automatiquement le thème clair/sombre de ton appareil.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---- Mises à jour ----
            SectionTitle("Mises à jour")
            UpdateSection(app)

            // ---- Collecte en continu ----
            SectionTitle("Collecte en continu (arrière-plan)")
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mode continu", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Un point GPS + signal toutes les 5 à 60 min, même écran éteint.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = bgEnabled,
                            onCheckedChange = { on ->
                                if (on) {
                                    if (!permsGranted) {
                                        // on demande d'abord les permissions de base
                                        permLauncher.launch(requiredPermissions())
                                        return@Switch
                                    }
                                    bgEnabled = true
                                    app.repo.bgEnabled = true
                                    if (hasBackgroundLocation(context)) {
                                        BackgroundScheduler.enable(context)
                                    } else {
                                        bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    }
                                } else {
                                    bgEnabled = false
                                    app.repo.bgEnabled = false
                                    BackgroundScheduler.disable(context)
                                }
                            }
                        )
                    }
                    if (bgEnabled) {
                        val interval = BackgroundScheduler.currentIntervalMin(context)
                        val lastAt = BackgroundScheduler.lastSampleAt(context)
                        val nextAt = BackgroundScheduler.nextAt(context)
                        Text(
                            "Intervalle actuel : $interval min" +
                                (if (lastAt > 0) " • dernier point il y a ${Stats.formatDuration(now - lastAt)}" else "") +
                                (if (nextAt > now) " • prochain dans ${Stats.formatDuration(nextAt - now)}" else ""),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Adaptatif : si tu ne bouges pas, l'app espace les mesures (jusqu'à 60 min) pour économiser la batterie ; dès que tu bouges, elle repasse à 5 min.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!hasBackgroundLocation(context) && !bgPermissionRequested) {
                            OutlinedButton(onClick = { bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) {
                                Text("Autoriser la position en arrière-plan")
                            }
                        }
                    }
                }
            }

            // ---- Mode session ----
            SectionTitle("Mode session")
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Échantillonnage de la session : ${sampleSec.toInt()} s", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = sampleSec,
                        onValueChange = {
                            sampleSec = it
                            app.repo.sessionSampleSeconds = it.toInt()
                        },
                        valueRange = 1f..10f,
                        steps = 8
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Filtre anti-saut GPS", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Ignore les sauts de position impossibles (> ~360 km/h, ex. fausse position à l'étranger) pour ne pas gonfler les kilomètres.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = antiJump,
                            onCheckedChange = {
                                antiJump = it
                                app.repo.antiJumpEnabled = it
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Se faire passer pour un GPS (position fictive)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Pousse ta position dans le fournisseur GPS de l'OS : les autres applis te voient comme un GPS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = mockGps,
                            onCheckedChange = {
                                mockGps = it
                                app.repo.mockGpsEnabled = it
                            }
                        )
                    }
                    if (mockGps) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                androidx.compose.material3.Icon(Icons.Default.Info, null)
                                Column {
                                    Text(
                                        "Pour activer : Options développeur → « Application de position fictive » → choisis CarteSignal.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        TextButton(onClick = {
                                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                        }) { Text("Ouvrir les options développeur") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- Données ----
            SectionTitle("Données (100% locales)")
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                val sessions = app.repo.sessions.first()
                                val samples = app.repo.sessionSamples.first() + app.repo.backgroundSamples.first()
                                val uri = GeoJsonExport.writeToCache(
                                    context,
                                    "cartesignal_export.geojson",
                                    GeoJsonExport.allGeoJson(sessions, samples)
                                )
                                context.startActivity(
                                    Intent.createChooser(
                                        GeoJsonExport.shareIntent(context, uri),
                                        "Exporter toutes les données"
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        androidx.compose.material3.Icon(Icons.Default.Share, null)
                        Text("  Exporter tout (GeoJSON)")
                    }
                    Button(
                        onClick = {
                            backupPicker.launch("carte-signal-backup-${System.currentTimeMillis()}.zip")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        androidx.compose.material3.Icon(Icons.Default.Share, null)
                        Text("  Sauvegarder (.zip)")
                    }
                    Text(
                        "Le .zip contient toute ta carte (points, sessions, scans) + les cartes offline. Choisis le dossier Téléchargements/CarteSignal : à la réinstallation de l'app, la sauvegarde y est restaurée automatiquement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Restaurer une sauvegarde…")
                    }
                    OutlinedButton(
                        onClick = { wipeConfirm = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        androidx.compose.material3.Icon(Icons.Default.DeleteForever, null)
                        Text("  Tout effacer")
                    }
                }
            }

            // ---- À propos ----
            SectionTitle("À propos")
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(com.cartesignal.app.R.drawable.ic_logo),
                            contentDescription = "Logo CarteSignal",
                            modifier = Modifier.size(56.dp)
                        )
                        Column {
                            Text("CarteSignal ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text("Ta carte de couverture réseau, 100 % locale.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        "Toutes les données (positions, signaux, scans, cartes téléchargées) restent sur cet appareil et fonctionnent hors connexion. Tuiles : © OpenStreetMap contributors.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (backupMsg != null) {
        AlertDialog(
            onDismissRequest = { backupMsg = null },
            title = { Text("Sauvegarde") },
            text = { Text(backupMsg!!) },
            confirmButton = { TextButton(onClick = { backupMsg = null }) { Text("OK") } }
        )
    }

    restoreConfirm?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreConfirm = null },
            title = { Text("Restaurer cette sauvegarde ?") },
            text = { Text("Les données actuelles de l'app seront remplacées par celles du fichier .zip, puis l'app redémarrera.") },
            confirmButton = {
                TextButton(onClick = {
                    restoreConfirm = null
                    scope.launch {
                        val res = com.cartesignal.app.backup.BackupRestore.restoreFromUri(
                            context, uri, com.cartesignal.app.data.db.AppDatabase.SCHEMA_VERSION
                        )
                        if (res.isSuccess) {
                            // notifie puis tue le process : au prochain lancement Room ouvre la base restaurée
                            val nm = context.getSystemService(NotificationManager::class.java)
                            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { li ->
                                PendingIntent.getActivity(context, 0, li, PendingIntent.FLAG_IMMUTABLE)
                            }
                            nm?.notify(4103, NotificationCompat.Builder(context, com.cartesignal.app.SignalMapApp.CHANNEL_UPDATE)
                                .setSmallIcon(com.cartesignal.app.R.drawable.ic_stat_signal)
                                .setContentTitle("Sauvegarde restaurée")
                                .setContentText("Rouvre CarteSignal : ta carte est de retour.")
                                .setAutoCancel(true)
                                .setContentIntent(launch)
                                .build())
                            android.os.Process.killProcess(android.os.Process.myPid())
                        } else {
                            backupMsg = "Restauration impossible : ${res.exceptionOrNull()?.message}"
                        }
                    }
                }) { Text("Restaurer") }
            },
            dismissButton = { TextButton(onClick = { restoreConfirm = null }) { Text("Annuler") } }
        )
    }

    if (wipeConfirm) {
        AlertDialog(
            onDismissRequest = { wipeConfirm = false },
            title = { Text("Tout effacer ?") },
            text = { Text("Sessions, points, scans Wi-Fi/Bluetooth et cartes téléchargées seront supprimés définitivement.") },
            confirmButton = {
                TextButton(onClick = {
                    wipeConfirm = false
                    scope.launch { app.repo.wipeAll() }
                }) { Text("Tout effacer") }
            },
            dismissButton = { TextButton(onClick = { wipeConfirm = false }) { Text("Annuler") } }
        )
    }
}
