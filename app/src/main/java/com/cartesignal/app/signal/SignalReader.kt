package com.cartesignal.app.signal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellIdentityCdma
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/** Lecture instantanée de la cellule cellulaire (technologie, niveau, dBm, opérateur...). */
data class SignalReading(
    val tech: String = Tech.NONE,
    val bars: Int = 0,
    val dbm: Int? = null,
    val rsrq: Int? = null,
    val snr: Int? = null,
    val operator: String? = null,
    val mccMnc: String? = null,
    val cellId: Long? = null,
    val tac: Int? = null,
    val roaming: Boolean = false
)

class SignalReader(context: Context) {

    private val appContext = context.applicationContext
    private val tm = appContext.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager

    fun current(): SignalReading {
        val base = baseReading()
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return base
        // Multi-SIM (eSIM) : on lit les cellules de chaque abonnement actif et on garde
        // la meilleure cellule enregistrée, avec le nom d'opérateur de la cellule/SIM.
        val infos: List<CellInfo> = try {
            val all = ArrayList<CellInfo>()
            for (subId in activeSubscriptionIds()) {
                val tmSub = try { tm.createForSubscriptionId(subId) } catch (_: Exception) { null }
                if (tmSub != null) {
                    all.addAll(tmSub.allCellInfo ?: emptyList())
                }
            }
            if (all.isEmpty()) tm.allCellInfo ?: emptyList() else all
        } catch (_: Exception) {
            emptyList()
        }
        if (infos.isEmpty()) return registrationFallback(base)

        // --- Détection 5G globale ---
        // En 5G NSA, le téléphone s'ancre en LTE (dataNetworkType = LTE/LTE_CA) mais affiche 5G
        // car une cellule NR est connectée en parallèle. On détecte donc le 5G globalement :
        // dataNetworkType == NR, OU cellule NR enregistrée, OU cellule NR présente avec bon niveau.
        val nrCells = infos.filterIsInstance<CellInfoNr>()
        val bestNr = nrCells.maxByOrNull { nrDbm(it) }
        val is5G = safeDataNetworkType() == TelephonyManager.NETWORK_TYPE_NR ||
            nrCells.any { it.isRegistered } ||
            (bestNr != null && bestNr.cellSignalStrength.level >= 3)

        // Choisit la meilleure cellule : priorité 5G > 4G > 3G > 2G, enregistrée de préférence
        var best: CellInfo? = null
        var bestScore = -1
        for (info in infos) {
            val score = when (info) {
                is CellInfoNr -> 60
                is CellInfoLte -> 50
                is CellInfoWcdma -> 40
                is CellInfoGsm -> 30
                is CellInfoCdma -> 20
                else -> 10
            } + if (info.isRegistered) 5 else 0
            if (score > bestScore) {
                bestScore = score
                best = info
            }
        }
        // En 5G, on lit les mesures sur la cellule NR si elle est dispo
        val cell = if (is5G && bestNr != null) bestNr else best ?: return base
        return try {
            readCell(cell, base, forceTech = if (is5G) Tech.NR else null)
        } catch (_: Exception) {
            base
        }
    }

    private fun nrDbm(cell: CellInfoNr): Int =
        cell.cellSignalStrength.dbm.takeIf { it != Int.MAX_VALUE } ?: -140

    private fun readCell(cell: CellInfo, base: SignalReading, forceTech: String? = null): SignalReading {
        val ss = cell.cellSignalStrength
        val dbm = ss.dbm.takeIf { it != Int.MAX_VALUE }
        val bars = ss.level.coerceIn(0, 4).takeIf { it > 0 } ?: levelFromDbm(dbm)
        val tech = forceTech ?: when (cell) {
            is CellInfoNr -> Tech.NR
            is CellInfoLte ->
                // "4G+" = Carrier Aggregation. La constante NETWORK_TYPE_LTE_CA (19) n'est plus
                // exposée dans les stubs récents : on la compare en littéral + heuristic largeur de bande.
                if (tm.dataNetworkType == 19 || lteBandwidthKHz(cell) >= 15000) Tech.LTE_CA else Tech.LTE
            is CellInfoWcdma -> Tech.G3
            is CellInfoGsm, is CellInfoCdma -> Tech.G2
            else -> networkTypeToTech(tm.dataNetworkType)
        }
        val rsrq = when (ss) {
            is CellSignalStrengthLte -> ss.rsrq.takeIf { it != Int.MAX_VALUE }
            is CellSignalStrengthNr -> ss.ssRsrq.takeIf { it != Int.MAX_VALUE }
            else -> null
        }
        val snr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (ss as? CellSignalStrengthNr)?.ssSinr?.takeIf { it != Int.MAX_VALUE }
        } else null
        val (cellId, tac) = extractIdentity(cell)
        val cellOperator = try {
            cell.cellIdentity.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
        return SignalReading(
            tech = tech,
            bars = bars,
            dbm = dbm,
            rsrq = rsrq,
            snr = snr,
            operator = cellOperator ?: base.operator,
            mccMnc = base.mccMnc,
            cellId = cellId,
            tac = tac,
            roaming = base.roaming
        )
    }

    /**
     * Repli quand allCellInfo est vide (certains émulateurs, mesure entre deux cellules) :
     * le RAT legacy (networkType/dataNetworkType) + l'ancien SignalStrength pour le niveau.
     */
    private fun registrationFallback(base: SignalReading): SignalReading {
        var tech = base.tech
        if (tech == Tech.NONE) {
            tech = networkTypeToTech(safeDataNetworkType()).takeIf { it != Tech.NONE }
                ?: networkTypeToTech(safeNetworkType())
        }
        var dbm: Int? = null
        var bars = 0
        val ss = try {
            @Suppress("DEPRECATION")
            tm.signalStrength
        } catch (_: Exception) {
            null
        }
        if (ss != null) {
            val asu = ss.gsmSignalStrength
            if (asu in 0..31) {
                dbm = -113 + 2 * asu
                bars = levelFromDbm(dbm)
            } else {
                bars = ss.level.coerceIn(0, 4)
            }
        }
        return base.copy(tech = tech, dbm = dbm, bars = bars)
    }

    private fun safeNetworkType(): Int = try {
        @Suppress("DEPRECATION")
        tm.networkType
    } catch (_: Exception) {
        TelephonyManager.NETWORK_TYPE_UNKNOWN
    }

    private fun baseReading(): SignalReading = SignalReading(
        tech = networkTypeToTech(safeDataNetworkType()),
        operator = tm.networkOperatorName?.takeIf { it.isNotBlank() },
        mccMnc = tm.networkOperator?.takeIf { it.isNotBlank() },
        roaming = tm.isNetworkRoaming
    )

    private fun safeDataNetworkType(): Int = try {
        tm.dataNetworkType
    } catch (_: Exception) {
        TelephonyManager.NETWORK_TYPE_UNKNOWN
    }

    private fun lteBandwidthKHz(cell: CellInfo): Int = try {
        (cell.cellIdentity as? CellIdentityLte)?.bandwidth ?: 0
    } catch (_: Exception) {
        0
    }

    private fun extractIdentity(cell: CellInfo): Pair<Long?, Int?> = try {
        when (val id = cell.cellIdentity) {
            is CellIdentityLte -> Pair(id.ci.toLong() and 0xFFFFFFFFL, id.tac)
            is CellIdentityNr -> Pair(
                id.nci,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) id.tac else null
            )
            is CellIdentityWcdma -> Pair(id.cid.toLong() and 0xFFFFFFFFL, id.lac)
            is CellIdentityGsm -> Pair(id.cid.toLong() and 0xFFFFFFFFL, id.lac)
            is CellIdentityCdma -> Pair(id.basestationId.toLong() and 0xFFFFL, id.systemId)
            else -> Pair(null, null)
        }
    } catch (_: Exception) {
        Pair(null, null)
    }

    /** IDs des abonnements (SIM/eSIM) actifs. */
    fun activeSubscriptionIds(): List<Int> = try {
        val sm = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        @Suppress("MissingPermission")
        sm.activeSubscriptionInfoList?.map { it.subscriptionId } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /** Opérateurs des SIM/eSIM actives + opérateur réseau courant (pour le choix manuel). */
    fun availableOperators(): List<String> = try {
        val sm = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        @Suppress("MissingPermission")
        val names = sm.activeSubscriptionInfoList?.mapNotNull { it.carrierName?.toString()?.takeIf { b -> b.isNotBlank() } } ?: emptyList()
        (names + listOfNotNull(tm.networkOperatorName?.takeIf { it.isNotBlank() })).distinct()
    } catch (_: Exception) {
        listOfNotNull(tm.networkOperatorName?.takeIf { it.isNotBlank() })
    }

    /** Opérateur actuellement utilisé pour les données (détection auto au démarrage de session). */
    fun currentDataOperator(): String? = try {
        val sm = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        @Suppress("MissingPermission")
        val subs = sm.activeSubscriptionInfoList ?: emptyList()
        val dataSubId = try { SubscriptionManager.getDefaultDataSubscriptionId() } catch (_: Exception) { SubscriptionManager.INVALID_SUBSCRIPTION_ID }
        val dataSub = subs.firstOrNull { it.subscriptionId == dataSubId }
        dataSub?.carrierName?.toString()?.takeIf { it.isNotBlank() }
            ?: tm.networkOperatorName?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        tm.networkOperatorName?.takeIf { it.isNotBlank() }
    }

    companion object {
        /** Conversion dBm -> barres (algorithme proche de celui d'Android). */
        fun levelFromDbm(dbm: Int?): Int = when {
            dbm == null -> 0
            dbm >= -85 -> 4
            dbm >= -95 -> 3
            dbm >= -105 -> 2
            dbm >= -115 -> 1
            else -> 0
        }

        fun networkTypeToTech(type: Int): String = when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> Tech.NR
            19 -> Tech.LTE_CA // NETWORK_TYPE_LTE_CA, constante retirée des stubs récents
            TelephonyManager.NETWORK_TYPE_LTE -> Tech.LTE
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_UMTS,
            TelephonyManager.NETWORK_TYPE_EHRPD -> Tech.G3
            TelephonyManager.NETWORK_TYPE_EDGE,
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_1xRTT,
            TelephonyManager.NETWORK_TYPE_GSM -> Tech.G2
            else -> Tech.NONE
        }
    }
}
