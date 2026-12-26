package id.dwiki.pusatpribadi.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as server/tests/test_sensitive.py — both sides must agree. */
class OneTimeCodeTest {
    @Test
    fun codesAreDetected() {
        listOf(
            "Kode OTP kamu 482913. Jangan berikan kode ini ke siapa pun.",
            "482913 adalah kode OTP DANA kamu. Berlaku 2 menit.",
            "Kode verifikasi BRImo: 7731. RAHASIA",
            "Your verification code is 55120",
            "OTP untuk transaksi Rp50.000 adalah 908172",
        ).forEach { assertTrue(it, OneTimeCode.matches("DANA", it)) }
    }

    @Test
    fun transactionsAreKept() {
        listOf(
            "Transfer Rp1.250.000 ke BUDI berhasil. Jangan berikan PIN/OTP kepada siapa pun.",
            "Kamu bayar Rp25.000 ke Warung Bu Sri",
            "Top up Rp100.000 berhasil. No. Ref 202612110987",
        ).forEach { assertFalse(it, OneTimeCode.matches("BRImo", it)) }
    }
}
