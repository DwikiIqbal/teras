package id.dwiki.pusatpribadi.capture

/** The ONLY apps whose notifications are read. Verified on the owner's SM-A556E on 2026-12-11. */
object AllowedApps {
    val labels: Map<String, String> = mapOf(
        "id.co.bri.brimo" to "BRImo",
        "id.dana" to "DANA",
        "com.shopee.id" to "Shopee",
        "com.shopeepay.id" to "ShopeePay",
        "com.jago.digitalBanking" to "Bank Jago",
        "com.gojek.gopay" to "GoPay",
        "com.gojek.app" to "Gojek",
        "com.dev.jakone.mbanking" to "JakOne Mobile",
        "com.telkom.mwallet" to "LinkAja",
        "com.yup.bank.digital.kartu.kredit.debit.pascabayar.pinjaman.investasi" to "Yup",
        "com.bibit.bibitid" to "Bibit",
        "com.stockbit.android" to "Stockbit",
        "com.EmasDigi" to "EmasDigi",
    )

    val packages: Set<String> = labels.keys

    val investmentPackages: Set<String> = setOf(
        "com.bibit.bibitid",
        "com.stockbit.android",
        "com.EmasDigi",
    )

    fun isAllowed(pkg: String): Boolean = pkg in packages

    fun isInvestment(pkg: String): Boolean = pkg in investmentPackages
}
