package com.cartesignal.app.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cartesignal.app.SignalMapApp
import kotlinx.coroutines.launch
import com.cartesignal.app.ui.home.HomeScreen
import com.cartesignal.app.ui.maps.OfflineMapsScreen
import com.cartesignal.app.ui.session.SessionScreen
import com.cartesignal.app.ui.sessions.SessionDetailScreen
import com.cartesignal.app.ui.sessions.SessionsScreen
import com.cartesignal.app.ui.settings.SettingsScreen

sealed class Screen(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    data object Home : Screen("home", "Carte", Icons.Default.Map)
    data object Session : Screen("session", "Session", Icons.Default.PlayArrow)
    data object Sessions : Screen("sessions", "Sessions", Icons.Default.History)
    data object Maps : Screen("maps", "Cartes", Icons.Default.Download)
    data object Settings : Screen("settings", "Réglages", Icons.Default.Settings)
}

private val bottomScreens = listOf(
    Screen.Home, Screen.Session, Screen.Sessions, Screen.Maps, Screen.Settings
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNav(app: SignalMapApp) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val activeSession by app.repo.activeSession.collectAsStateWithLifecycle(null)
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val showRestore by app.showRestorePrompt.collectAsStateWithLifecycle()
    val restorePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = com.cartesignal.app.backup.BackupRestore.restoreFromUri(
                    context, uri, com.cartesignal.app.data.db.AppDatabase.SCHEMA_VERSION
                )
                if (res.isSuccess) {
                    app.showRestorePrompt.value = false
                    val nm = context.getSystemService(android.app.NotificationManager::class.java)
                    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { li ->
                        android.app.PendingIntent.getActivity(context, 0, li, android.app.PendingIntent.FLAG_IMMUTABLE)
                    }
                    nm?.notify(4103, androidx.core.app.NotificationCompat.Builder(context, SignalMapApp.CHANNEL_UPDATE)
                        .setSmallIcon(com.cartesignal.app.R.drawable.ic_stat_signal)
                        .setContentTitle("Sauvegarde restaurée")
                        .setContentText("Rouvre CarteSignal : ta carte est de retour.")
                        .setAutoCancel(true)
                        .setContentIntent(launch)
                        .build())
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
            }
        }
    }
    if (showRestore) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { app.showRestorePrompt.value = false },
            title = { Text("Restaurer une sauvegarde ?") },
            text = { Text("Cette installation est nouvelle. Si tu as enregistré un fichier carte-signal-backup-….zip (dans Téléchargements par ex.), choisis-le : toute ta carte (points, sessions, cartes offline) sera restaurée.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    restorePicker.launch(arrayOf("application/zip", "application/octet-stream"))
                }) { Text("Choisir un .zip") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { app.showRestorePrompt.value = false }) { Text("Commencer vide") }
            }
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                bottomScreens.forEach { screen ->
                    NavigationBarItem(
                        selected = currentRoute == screen.route,
                        onClick = {
                            nav.navigate(screen.route) {
                                popUpTo(nav.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (screen is Screen.Session && activeSession != null) {
                                        Badge()
                                    }
                                }
                            ) { Icon(screen.icon, contentDescription = screen.label) }
                        },
                        label = { Text(screen.label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(Screen.Home.route) {
                HomeScreen(app) { nav.navigate(Screen.Session.route) }
            }
            composable(Screen.Session.route) {
                SessionScreen(app)
            }
            composable(Screen.Sessions.route) {
                SessionsScreen(app) { id -> nav.navigate("session_detail/$id") }
            }
            composable(
                "session_detail/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                SessionDetailScreen(app, entry.arguments!!.getLong("id")) {
                    nav.popBackStack()
                }
            }
            composable(Screen.Maps.route) {
                OfflineMapsScreen(app)
            }
            composable(Screen.Settings.route) {
                SettingsScreen(app)
            }
        }
    }
}
