package com.cartesignal.app.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.data.db.SessionEntity
import com.cartesignal.app.stats.Stats
import com.cartesignal.app.ui.components.EmptyState
import com.cartesignal.app.ui.components.TechChip
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(app: SignalMapApp, onOpenDetail: (Long) -> Unit) {
    val sessions by app.repo.sessions.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var toDelete by remember { mutableStateOf<SessionEntity?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Sessions", fontWeight = FontWeight.Bold) }) }
    ) { padding ->
        if (sessions.isEmpty()) {
            EmptyState(
                Icons.Default.History,
                "Aucune session",
                "Lance une session depuis l'onglet « Session » : à la fin, tu retrouveras ici le trajet, les kilomètres et les statistiques.",
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            )
        } else {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(sessions, key = { it.id }) { s ->
                    SessionCard(
                        session = s,
                        onClick = { onOpenDetail(s.id) },
                        onDelete = { toDelete = s }
                    )
                }
            }
        }

        if (toDelete != null) {
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("Supprimer la session ?") },
                text = { Text("« ${toDelete!!.name} » et tous ses points, scans Wi-Fi et Bluetooth seront supprimés définitivement.") },
                confirmButton = {
                    TextButton(onClick = {
                        val s = toDelete!!
                        toDelete = null
                        scope.launch { app.repo.deleteSession(s.id) }
                    }) { Text("Supprimer") }
                },
                dismissButton = {
                    TextButton(onClick = { toDelete = null }) { Text("Annuler") }
                }
            )
        }
    }
}

@Composable
private fun SessionCard(session: SessionEntity, onClick: () -> Unit, onDelete: () -> Unit) {
    val date = SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.FRANCE).format(Date(session.startedAt))
    val duration = if (session.endedAt != null) {
        Stats.formatDuration(session.endedAt!! - session.startedAt)
    } else "en cours"
    val breakdown = Stats.breakdownFromJson(session.techBreakdown)
    val dominant = breakdown.maxByOrNull { it.value }?.key ?: "AUCUN"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(session.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TechChip(dominant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MiniStat("${Stats.formatDistance(session.distanceMeters)}", "parcourus")
                MiniStat("${Stats.formatDistance(session.measuredDistanceMeters)}", "mesurés")
                MiniStat("$duration", "durée")
                MiniStat("${session.pointCount}", "points")
                MiniStat("${session.avgDbm?.let { "$it dBm" } ?: "—"}", "signal moy.")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Wifi, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${session.uniqueWifi} Wi-Fi", style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Default.Bluetooth, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${session.uniqueBt} BT", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDelete) { Text("Supprimer") }
                    Icon(Icons.Default.ChevronRight, null)
                }
            }
        }
    }
}

@Composable
private fun MiniStat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
