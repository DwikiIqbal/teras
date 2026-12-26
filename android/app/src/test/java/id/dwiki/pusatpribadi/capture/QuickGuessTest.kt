package id.dwiki.pusatpribadi.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickGuessTest {
    @Test
    fun gopayToOwnJagoIsTransfer() {
        val g = QuickGuess.guess("com.gojek.gopay", "Transfer berhasil",
            "Rp16.000 udah dikirim ke BANK JAGO BUDI SANTOSO.", null, ownerName = "Budi Santoso")!!
        assertEquals(GuessKind.TRANSFER, g.kind)
        assertEquals(16000L, g.amountIdr)
        assertEquals("Jago", g.targetWallet)
    }

    @Test
    fun brimoMoneyInIsIncome() {
        val g = QuickGuess.guess("id.co.bri.brimo", "BRImo",
            "Sobat BRI! Dana Rp100.000 masuk ke rekening 000001000000500 pada 12/12/2026 09:12:03 KET.:NBMB SITI RAHMA", null)!!
        assertEquals(GuessKind.INCOME, g.kind)
        assertEquals(100000L, g.amountIdr)
        assertNull(g.targetWallet)
    }

    @Test
    fun amountLessNoticeStillGuessesWithNullAmount() {
        val g = QuickGuess.guess("id.co.bri.brimo", "BRImo", "Ada transaksi masuk ke rekening Anda, cek di aplikasi BRImo", null)!!
        assertEquals(GuessKind.INCOME, g.kind)
        assertNull(g.amountIdr)
    }

    @Test
    fun paymentIsSpending() {
        val g = QuickGuess.guess("id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp25.000 ke TOKO SINAR", null)!!
        assertEquals(GuessKind.SPENDING, g.kind)
        assertEquals(25000L, g.amountIdr)
    }

    @Test
    fun promoOtpAndInvestmentAppsGiveNothing() {
        assertNull(QuickGuess.guess("com.gojek.gopay", "🎁 Gosok kartu hadiah s.d. 100rb", "makasih udah transfer!", null))
        assertNull(QuickGuess.guess("id.dana", "Kode OTP", "Kode OTP Rp jangan berikan 123456", null))
        assertNull(QuickGuess.guess("com.bibit.bibitid", "Pembelian", "Pembelian Rp100.000 berhasil", null))
        assertNull(QuickGuess.guess("com.whatsapp", "Pesan", "Transfer Rp10.000 ya", null))
        assertNull(QuickGuess.guess("com.gojek.gopay", "🔁 Transfer pakai GoPay udah OK", "Isi survei soal Transfer cuma ~1 menit", null))
    }

    @Test
    fun snippetIsFirst40Chars() {
        val g = QuickGuess.guess("id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp25.000 ke TOKO SINAR JAYA ABADI", null)!!
        assertEquals("Kamu telah membayar Rp25.000 ke TOKO SIN", g.snippet)
    }

    @Test
    fun moneyInFromOwnWalletIsTransferIntoThisWallet() {
        val g = QuickGuess.guess("com.jago.digitalBanking", "Uang masuk", "Rp16.000 masuk ke Kantong Utama dari GOPAY", null)!!
        assertEquals(GuessKind.TRANSFER, g.kind)
        assertEquals("Jago", g.targetWallet)
    }
}
