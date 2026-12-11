package com.cartesignal.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cartesignal.app.SignalMapApp
import com.cartesignal.app.ThemeMode
import com.cartesignal.app.service.BackgroundScheduler
import com.cartesignal.app.service.SessionService
import com.cartesignal.app.ui.nav.AppNav
import com.cartesignal.app.ui.theme.CarteSignalTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SignalMapApp

        // Récupération : si une session était en cours et que le processus a été tué,
        // on la finalise proprement au lieu de laisser une session « active » fantôme.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val active = app.repo.activeSession.first()
            if (active != null && !SessionService.isRunning(this@MainActivity)) {
                // session laissée « active » après un kill du process : on la finalise
                app.repo.endSession(active.id)
            }
            // Réarme la collecte de fond si elle est activée
            if (BackgroundScheduler.isEnabled(this@MainActivity)) {
                BackgroundScheduler.registerMotion(this@MainActivity)
                BackgroundScheduler.schedule(this@MainActivity, BackgroundScheduler.currentIntervalMin(this@MainActivity).toLong())
            }
        }

        setContent {
            // Thème : automatique (système) ou forcé clair/sombre depuis les réglages
            val mode by app.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val dark = when (mode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            CarteSignalTheme(darkTheme = dark) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNav(app)
                }
            }
        }
    }
}
