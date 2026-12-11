package org.gachichio.pixelims.core

/**
 * Kenya presets (build sheet M5). A preset applies only when the SIM's MCC/MNC matches, and only
 * if it has a check code: the USSD check after Apply is what proves M-PESA still works.
 */
data class Preset(val id: String, val mccMnc: String, val carrier: String, val checkCode: String, val selection: Selection)

object Presets {
    /**
     * Airtel's free balance code is an assumption until T0 confirms it on Brian's phone.
     * Until then the Airtel preset is not offered (F5-7) and Airtel SIMs get manual controls.
     */
    const val AIRTEL_CODE_CONFIRMED = false

    val SAFARICOM =
        Preset("kenya-safaricom", "63902", "Safaricom", "*144#", Selection(setOf(Toggle.VOLTE, Toggle.VIDEO, Toggle.USSD_CS), FiveG.NSA))
    val AIRTEL =
        Preset("kenya-airtel", "63903", "Airtel", "*131#", Selection(setOf(Toggle.VOLTE, Toggle.USSD_CS), FiveG.NSA))

    val ALL: List<Preset> = listOfNotNull(SAFARICOM, AIRTEL.takeIf { AIRTEL_CODE_CONFIRMED })

    fun byId(id: String): Preset? = ALL.firstOrNull { it.id == id }

    fun forNetwork(mccMnc: String): Preset? = ALL.firstOrNull { it.mccMnc == mccMnc }

    /** The USSD check code for a network, or null: "IMS only, USSD not checked". */
    fun checkCodeFor(mccMnc: String): String? = forNetwork(mccMnc)?.checkCode
}
