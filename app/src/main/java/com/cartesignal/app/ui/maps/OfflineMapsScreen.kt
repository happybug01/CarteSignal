package com.cartesignal.app.ui.maps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.OfflineMapEntity
import com.cartesignal.app.loc.LocationTracker
import com.cartesignal.app.maps.TileMath
import com.cartesignal.app.ui.components.EmptyState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsScreen(app: SignalMapApp) {
    val maps by app.repo.offlineMaps.collectAsStateWithLifecycle(emptyList())
    val activeMap by app.repo.activeOfflineMap.collectAsStateWithLifecycle(null)
    val jobs by app.downloader.jobsFlow.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showDialog by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<OfflineMapEntity?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Cartes hors ligne", fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Télécharge une zone pour l'utiliser sans aucune connexion. La carte active est utilisée automatiquement sur l'onglet Carte.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // téléchargements en cours
            jobs.filter { it.running }.forEach { job ->
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Téléchargement : ${job.name}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { app.downloader.cancel(job.id) }) { Text("Annuler") }
                        }
                        LinearProgressIndicator(
                            progress = { if (job.total > 0) job.done.toFloat() / job.total else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "${job.done} / ${job.total} tuiles" + (if (job.failed > 0) " • ${job.failed} échecs (nouvelle tentative au prochain lancement)" else ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            jobs.filter { !it.running && it.error != null }.forEach { job ->
                Text("Échec « ${job.name} » : ${job.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                onClick = { showDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp),
                shape = RoundedCornerShape(999.dp)
            ) {
                Icon(Icons.Default.Download, null)
                Text("  Télécharger une zone")
            }

            if (maps.isEmpty()) {
                EmptyState(
                    Icons.Default.Map,
                    "Aucune carte téléchargée",
                    "Tes futures cartes hors ligne apparaîtront ici. Source : tuiles © OpenStreetMap."
                )
            } else {
                maps.forEach { m ->
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = activeMap?.id == m.id,
                                onClick = { app.repo.activeMapId = m.id }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(m.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Rayon ${"%.1f".format(Locale.FRANCE, m.radiusKm)} km • zooms ${m.minZoom}–${m.maxZoom} • " +
                                        "${m.tileCount} tuiles • ${"%.1f".format(Locale.FRANCE, m.sizeBytes / 1_048_576.0)} Mo" +
                                        if (activeMap?.id == m.id) " • active" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { toDelete = m }) {
                                Icon(Icons.Default.Delete, null)
                            }
                        }
                    }
                }
            }

            Text(
                "Attribution : © OpenStreetMap contributors",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showDialog) {
        DownloadDialog(
            onDismiss = { showDialog = false },
            onDownload = { name, lat, lon, radiusKm ->
                showDialog = false
                scope.launch {
                    app.downloader.download(name, lat, lon, radiusKm, 12, 17)
                }
            },
            context = context
        )
    }

    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Supprimer la carte ?") },
            text = { Text("« ${toDelete!!.name} » sera supprimée du stockage local.") },
            confirmButton = {
                TextButton(onClick = {
                    val m = toDelete!!
                    toDelete = null
                    if (app.repo.activeMapId == m.id) app.repo.activeMapId = -1L
                    scope.launch { app.downloader.delete(m) }
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annuler") } }
        )
    }
}

@Composable
private fun DownloadDialog(
    onDismiss: () -> Unit,
    onDownload: (name: String, lat: Double, lon: Double, radiusKm: Double) -> Unit,
    context: android.content.Context
) {
    var name by remember { mutableStateOf("Ma zone") }
    var latText by remember { mutableStateOf("") }
    var lonText by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf(5f) }

    // Pré-remplissage : position GPS actuelle si dispo, sinon centre de Paris — le bouton est actif tout de suite.
    LaunchedEffect(Unit) {
        val loc = withContext(Dispatchers.IO) {
            try {
                if (com.cartesignal.app.ui.components.hasRequiredPermissions(context)) {
                    LocationTracker(context).lastKnown()
                } else null
            } catch (_: Exception) { null }
        }
        latText = "%.6f".format(loc?.latitude ?: 48.8566)
        lonText = "%.6f".format(loc?.longitude ?: 2.3522)
    }

    val lat = latText.toDoubleOrNull()
    val lon = lonText.toDoubleOrNull()
    val estimate = if (lat != null && lon != null)
        TileMath.estimateTiles(lat, lon, radius.toDouble(), 12, 17) else 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Télécharger une zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nom de la carte") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        loadLastLocation(context) { loc ->
                            loc?.let {
                                latText = "%.6f".format(it.latitude)
                                lonText = "%.6f".format(it.longitude)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.LocationOn, null)
                    Text("  Utiliser ma position actuelle")
                }
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("Latitude du centre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("Longitude du centre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Rayon : ${radius.toInt()} km (zooms 12 à 17)")
                Slider(
                    value = radius,
                    onValueChange = { radius = it },
                    valueRange = 1f..50f,
                    steps = 48
                )
                if (lat != null && lon != null) {
                    Text(
                        "≈ $estimate tuiles à télécharger (connexion requise pendant le téléchargement uniquement)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = lat != null && lon != null,
                onClick = { onDownload(name, lat!!, lon!!, radius.toDouble()) }
            ) { Text("Télécharger") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

/** Récupère la dernière position connue hors composition (callback). */
private fun loadLastLocation(context: android.content.Context, cb: (android.location.Location?) -> Unit) {
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        val loc = try {
            LocationTracker(context).lastKnown()
        } catch (_: Exception) {
            null
        }
        withContext(Dispatchers.Main) { cb(loc) }
    }
}
