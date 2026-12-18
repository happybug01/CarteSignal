package com.cartesignal.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.update.UpdateInfo
import com.cartesignal.app.update.UpdateManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val versionName: String, val versionCode: Long) : UpdateState
    data class Available(val info: UpdateInfo, val current: String) : UpdateState
    data class Downloading(val progress: Float, val info: UpdateInfo) : UpdateState
    data class Ready(val apk: File, val info: UpdateInfo) : UpdateState
    data object Installing : UpdateState
    data class Installed(val versionName: String, val versionCode: Long) : UpdateState
    data class Error(val msg: String) : UpdateState
}

class UpdateViewModel(private val app: SignalMapApp) : ViewModel() {

    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    init {
        // Suit les résultats réels de l'installation (PackageInstaller) :
        // l'état « Installation en cours » ne reste jamais bloqué.
        viewModelScope.launch {
            app.installEvents.collect { ev ->
                when (ev.status) {
                    android.content.pm.PackageInstaller.STATUS_SUCCESS -> {
                        val installed = UpdateManager.installedVersionCode(app)
                        if (ev.expectedVersionCode > 0 && installed >= ev.expectedVersionCode) {
                            state.value = UpdateState.Installed(
                                ev.expectedVersionCode.toString().let { "v$it" },
                                ev.expectedVersionCode
                            )
                        } else {
                            state.value = UpdateState.Error("Installation réussie mais version non vérifiée (installée: $installed, attendue: ${ev.expectedVersionCode}).")
                        }
                    }
                    android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        // l'OS affiche sa propre boîte de confirmation : on reste en « Installing »
                        if (state.value !is UpdateState.Installed) state.value = UpdateState.Installing
                    }
                    else -> {
                        state.value = UpdateState.Error(ev.message ?: "Installation échouée (code ${ev.status}).")
                    }
                }
            }
        }
    }

    var updateUrl: String
        get() = app.prefs.getString(KEY_UPDATE_URL, UpdateManager.DEFAULT_UPDATE_URL)!!
        set(v) = app.prefs.edit().putString(KEY_UPDATE_URL, v).apply()

    private fun currentLabel(): String =
        "${UpdateManager.currentVersionName()} (build ${UpdateManager.currentVersionCode()})"

    fun check() {
        viewModelScope.launch {
            state.value = UpdateState.Checking
            val res = UpdateManager.checkForUpdate(updateUrl)
            state.value = res.fold(
                onSuccess = { info ->
                    if (info == null) UpdateState.UpToDate(UpdateManager.currentVersionName(), UpdateManager.currentVersionCode())
                    else UpdateState.Available(info, currentLabel())
                },
                onFailure = { UpdateState.Error(it.message ?: "Erreur réseau") }
            )
        }
    }

    fun downloadAndInstall() {
        val current = state.value
        if (current !is UpdateState.Available && current !is UpdateState.Ready) return
        viewModelScope.launch {
            val info = when (current) {
                is UpdateState.Available -> current.info
                is UpdateState.Ready -> current.apk.let { return@launch install(it, current.info) }
                else -> return@launch
            }
            val dest = File(app.cacheDir, "updates/app-update.apk")
            state.value = UpdateState.Downloading(0f, info)
            val res = UpdateManager.downloadUpdate(info, dest) { done, total ->
                val p = if (total > 0) done.toFloat() / total else 0f
                state.value = UpdateState.Downloading(p, info)
            }
            res.fold(
                onSuccess = { apk ->
                    state.value = UpdateState.Ready(apk, info)
                    install(apk, info)
                },
                onFailure = { state.value = UpdateState.Error(it.message ?: "Téléchargement échoué") }
            )
        }
    }

    private fun install(apk: File, info: UpdateInfo) {
        if (!UpdateManager.canInstallPackages(app)) {
            state.value = UpdateState.Error("Autorise d'abord l'installation de packages depuis des sources inconnues (Réglages système).")
            return
        }
        runCatching { UpdateManager.installApk(app, apk, info.versionCode) }.onFailure {
            state.value = UpdateState.Error("Lancement de l'installation impossible : ${it.message}")
            return
        }
        state.value = UpdateState.Installing
        // Watchdog : si aucun résultat n'arrive (dialogue système manqué), on vérifie
        // quand même la version installée après 90 s pour ne jamais rester bloqué.
        viewModelScope.launch {
            kotlinx.coroutines.delay(90_000)
            if (state.value is UpdateState.Installing) {
                val installed = UpdateManager.installedVersionCode(app)
                state.value = if (installed >= info.versionCode) {
                    UpdateState.Installed("v${info.versionName}", info.versionCode)
                } else {
                    UpdateState.Error("Installation annulée ou non confirmée (version installée : $installed). Relance « Télécharger et installer ».")
                }
            }
        }
    }

    companion object {
        const val KEY_UPDATE_URL = "update_url"
    }
}

@Composable
fun UpdateSection(app: SignalMapApp) {
    val vm: UpdateViewModel = viewModel { UpdateViewModel(app) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showUrlDialog by remember { mutableStateOf(false) }

    Card(shape = RoundedCornerShape(20.dp)) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    "  Mises à jour",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(state)
            }

            Text(
                "Version actuelle : ${UpdateManager.currentVersionName()} " +
                    "(build ${UpdateManager.currentVersionCode()})",
                style = MaterialTheme.typography.bodyMedium
            )

            when (val s = state) {
                is UpdateState.Checking -> Text("Recherche d'une mise à jour…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                is UpdateState.UpToDate -> Text("✓ Tu es à jour.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                is UpdateState.Available -> {
                    Text(
                        "Mise à jour disponible : ${s.info.versionName} (build ${s.info.versionCode}) — tu as ${s.current}.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!s.info.notes.isNullOrBlank()) {
                        Text(s.info.notes!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Text("Téléchargement… ${(s.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                }
                is UpdateState.Ready -> Text("APK téléchargé et vérifié — installation…", style = MaterialTheme.typography.bodySmall)
                is UpdateState.Installing -> Text("Installation en cours — confirme la boîte de dialogue système si elle apparaît…", style = MaterialTheme.typography.bodySmall)
                is UpdateState.Installed -> Text("✓ Version ${s.versionName} installée et vérifiée — rouvre l'app pour en profiter.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                is UpdateState.Error -> Text(s.msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                UpdateState.Idle -> {}
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.check() }, enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading) {
                    Text("Rechercher")
                }
                if (state is UpdateState.Available || state is UpdateState.Ready) {
                    Button(onClick = { vm.downloadAndInstall() }) {
                        Icon(Icons.Default.Download, null)
                        Text("  Télécharger et installer")
                    }
                }
                if (state is UpdateState.Error && !UpdateManager.canInstallPackages(context)) {
                    Button(onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }) {
                        Icon(Icons.Default.OpenInNew, null)
                        Text("  Autoriser l'installation")
                    }
                }
            }
            TextButton(onClick = { showUrlDialog = true }) {
                Text("Modifier l'URL des mises à jour")
            }
        }
    }

    if (showUrlDialog) {
        var url by remember { mutableStateOf(vm.updateUrl) }
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("URL des mises à jour") },
            text = {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Fichier version.json (raw GitHub…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateUrl = url.trim()
                    showUrlDialog = false
                }) { Text("Enregistrer") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Annuler") }
            }
        )
    }
}

@Composable
private fun StatusChip(state: UpdateState) {
    val (text, color, icon) = when (state) {
        is UpdateState.UpToDate -> Triple("À jour", MaterialTheme.colorScheme.primary, Icons.Default.CheckCircle)
        is UpdateState.Installed -> Triple("Installée", MaterialTheme.colorScheme.primary, Icons.Default.CheckCircle)
        is UpdateState.Available -> Triple("v${state.info.versionName}", MaterialTheme.colorScheme.tertiary, Icons.Default.Download)
        is UpdateState.Error -> Triple("Erreur", MaterialTheme.colorScheme.error, Icons.Default.Warning)
        else -> Triple("", MaterialTheme.colorScheme.onSurfaceVariant, Icons.Default.CheckCircle)
    }
    if (text.isEmpty()) return
    Card(
        shape = RoundedCornerShape(999.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f))
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, modifier = Modifier.size(14.dp), tint = color)
            Text(text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold)
        }
    }
}
