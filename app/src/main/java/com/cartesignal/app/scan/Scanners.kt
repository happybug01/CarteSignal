package com.cartesignal.app.scan

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.cartesignal.app.data.db.BtScanEntity
import com.cartesignal.app.data.db.WifiScanEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Scans Wi-Fi et Bluetooth BLE.
 * Retourne des entités prêtes à être stockées (sessionId renseigné par l'appelant).
 */
object Scanners {

    @SuppressLint("MissingPermission")
    suspend fun scanWifi(context: Context, sessionId: Long?, waitMs: Long = 3000): List<WifiScanEntity> {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return emptyList()
        return withContext(Dispatchers.Main) {
            try {
                wifi.startScan()
            } catch (_: Exception) {
            }
            delay(waitMs)
            val results = try {
                wifi.scanResults
            } catch (_: SecurityException) {
                emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val now = System.currentTimeMillis()
            results.map { r ->
                WifiScanEntity(
                    timestamp = now,
                    sessionId = sessionId,
                    ssid = r.SSID?.takeIf { it.isNotBlank() } ?: "<masqué>",
                    bssid = r.BSSID ?: "",
                    frequencyMhz = r.frequency,
                    levelDbm = r.level,
                    capabilities = r.capabilities ?: ""
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanBluetooth(context: Context, sessionId: Long?, durationMs: Long = 5000): List<BtScanEntity> {
        val manager = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = manager?.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        val scanner = adapter.bluetoothLeScanner ?: return emptyList()
        val results = Collections.synchronizedList(mutableListOf<ScanResult>())
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                results.add(result)
            }

            override fun onScanFailed(errorCode: Int) {}
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                }
            }
            .build()
        return withContext(Dispatchers.Main) {
            try {
                scanner.startScan(null, settings, callback)
            } catch (_: Exception) {
            }
            delay(durationMs)
            try {
                scanner.stopScan(callback)
            } catch (_: Exception) {
            }
            val now = System.currentTimeMillis()
            results.distinctBy { it.device?.address }.map { r ->
                val type = when (r.device?.type) {
                    android.bluetooth.BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Classique"
                    android.bluetooth.BluetoothDevice.DEVICE_TYPE_LE -> "BLE"
                    android.bluetooth.BluetoothDevice.DEVICE_TYPE_DUAL -> "Dual"
                    else -> "Inconnu"
                }
                BtScanEntity(
                    timestamp = now,
                    sessionId = sessionId,
                    name = r.device?.name?.takeIf { it.isNotBlank() },
                    address = r.device?.address ?: "",
                    rssi = r.rssi,
                    deviceType = type
                )
            }
        }
    }
}
