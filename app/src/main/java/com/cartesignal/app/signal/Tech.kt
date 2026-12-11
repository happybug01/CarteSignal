package com.cartesignal.app.signal

/** Technologies réseau affichées + leur couleur (ARGB) utilisée carte et UI. */
object Tech {
    const val NR = "5G"
    const val LTE_CA = "4G+"
    const val LTE = "4G"
    const val G3 = "3G"
    const val G2 = "2G"
    const val NONE = "AUCUN"

    val order = listOf(NR, LTE_CA, LTE, G3, G2, NONE)

    fun color(tech: String): Int = when (tech) {
        NR -> 0xFF059669.toInt()   // émeraude
        LTE_CA -> 0xFF65A30D.toInt() // vert clair
        LTE -> 0xFFD97706.toInt()   // ambre
        G3 -> 0xFFEA580C.toInt()    // orange
        G2 -> 0xFFDC2626.toInt()    // rouge
        else -> 0xFF9CA3AF.toInt()  // gris
    }

    fun label(tech: String): String = when (tech) {
        NR -> "5G"
        LTE_CA -> "4G+"
        LTE -> "4G"
        G3 -> "3G"
        G2 -> "2G"
        else -> "Aucun réseau"
    }
}
