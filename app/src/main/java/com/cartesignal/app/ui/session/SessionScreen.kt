package com.cartesignal.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.cartesignal.app.data.db.SampleEntity
import com.cartesignal.app.service.SessionService
import com.cartesignal.app.stats.Stats
import com.cartesignal.app.ui.components.PermissionGateCard
import com.cartesignal.app.ui.components.SectionTitle
import com.cartesignal.app.ui.components.SignalBars
import com.cartesignal.app.ui.components.StatCard
import com.cartesignal.app.ui.components.TechChip
import com.cartesignal.app.ui.components.hasRequiredPermissions
import com.cartesignal.app.ui.theme.techColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

class SessionViewModel(app: SignalMapApp) : ViewModel() {
    private val repo = app.repo

    val activeSession = repo.activeSession.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val activeSamples: Flow<List<SampleEntity>> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(emptyList()) else repo.samplesBySessionFlow(s.id)
    }
    val lastSample = repo.lastSample.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val wifiCount: Flow<Int> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(0) else repo.wifiCountFlow(s.id)
    }
    val btCount: Flow<Int> = repo.activeSession.flatMapLatest { s ->
        if (s == null) flowOf(0) else repo.btCountFlow(s.id)
    }
    val mockGpsEnabled: Boolean = app.repo.mockGpsEnabled
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(app: SignalMapApp) {
    val vm: SessionViewModel = viewModel { SessionViewModel(app) }
    val context = LocalContext.current
    val active by vm.activeSession.collectAsStateWithLifecycle(null)
    val samples by vm.activeSamples.collectAsStateWithLifecycle(emptyList())
    val last by vm.lastSample.collectAsStateWithLifecycle(null)
    val wifiCount by vm.wifiCount.collectAsStateWithLifecycle(0)
    val btCount by vm.btCount.collectAsStateWithLifecycle(0)
    // copies locales pour les smart casts
    val act: com.cartesignal.app.data.db.SessionEntity? = active
    val lastS: SampleEntity? = last

    var name by remember { mutableStateOf(SessionService.defaultName()) }
    var permsGranted by remember { mutableStateOf(hasRequiredPermissions(context)) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active?.id) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    val distance = remember(samples) { Stats.distanceOf(samples) }
    val elapsed = act?.let { now - it.startedAt } ?: 0L

    Scaffold(
        topBar = { TopAppBar(title = { Text("Session", fontWeight = FontWeight.Bold) }) }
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

            if (act == null) {
                // ---- Écran de démarrage ----
                Card(shape = RoundedCornerShape(24.dp)) {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            androidx.compose.foundation.Image(
                                painter = androidx.compose.ui.res.painterResource(com.cartesignal.app.R.drawable.ic_logo),
                                contentDescription = "Logo CarteSignal",
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                "Nouvelle session",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Avant de partir, lance une session : l'app enregistre en continu ta position GPS et ton signal cellulaire, scanne les Wi-Fi et Bluetooth croisés, puis calcule les kilomètres parcourus à la fin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Nom de la session") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                if (permsGranted) {
                                    SessionService.start(context, name.ifBlank { SessionService.defaultName() })
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = RoundedCornerShape(999.dp),
                            enabled = permsGranted
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text("  Démarrer la session", style = MaterialTheme.typography.titleMedium)
                        }
                        if (!permsGranted) {
                            Text(
                                "Autorise d'abord la position et les notifications (carte ci-dessus).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            "Pendant la session : position GPS en temps réel, signal (5G/4G+/4G/3G/2G, dBm, barres), scan Wi-Fi toutes les 30 s, scan Bluetooth toutes les 60 s.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // ---- Session en cours ----
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                act.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            if (vm.mockGpsEnabled) TechChip("GPS OS")
                        }
                        Text(
                            Stats.formatElapsed(elapsed),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "enregistrement en cours…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(
                        "Distance",
                        Stats.formatDistance(distance),
                        null,
                        Modifier.weight(1f)
                    )
                    StatCard(
                        "Points",
                        "${samples.size}",
                        null,
                        Modifier.weight(1f)
                    )
                }

                Card(shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("Signal actuel")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (lastS != null) {
                                TechChip(lastS.tech)
                                SignalBars(lastS.bars, techColor(lastS.tech))
                            }
                            Text(
                                lastS?.dbm?.let { "$it dBm" } ?: "—",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        DetailLine(Icons.Default.Timer, "Échantillon toutes les ${app.repo.sessionSampleSeconds} s")
                        DetailLine(Icons.Default.Straighten, "Précision GPS du dernier point : ${lastS?.accuracy?.let { "±${it.toInt()} m" } ?: "—"}")
                        DetailLine(Icons.Default.Wifi, "$wifiCount scans Wi-Fi enregistrés")
                        DetailLine(Icons.Default.Bluetooth, "$btCount scans Bluetooth enregistrés")
                        lastS?.operator?.let { DetailLine(Icons.Default.SignalCellularAlt, "Opérateur : $it") }
                    }
                }

                Button(
                    onClick = { SessionService.stop(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Stop, null)
                    Text("  Terminer la session", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "À la fin, la session est enregistrée avec son trajet, les kilomètres, le signal moyen et les appareils Wi-Fi/Bluetooth croisés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DetailLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
