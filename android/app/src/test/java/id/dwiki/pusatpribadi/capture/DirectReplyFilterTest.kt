package id.dwiki.pusatpribadi.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectReplyFilterTest {

    @Test
    fun promptsForAmbiguousQrisOrWarungPayment() {
        assertTrue(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Pembayaran Berhasil",
                text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
                bigText = null,
            ),
        )
    }

    @Test
    fun promptsForPersonToPersonTransfer() {
        assertTrue(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.co.bri.brimo",
                title = "Transfer Berhasil",
                text = "Transfer Rp150.000 ke ANDI WIJAYA",
                bigText = null,
            ),
        )
    }

    @Test
    fun promptsWhenCurrencyAndDetailAreOnlyInBigText() {
        assertTrue(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.co.bri.brimo",
                title = "Transaksi",
                text = "Ketuk untuk melihat detail",
                bigText = "Pembayaran QRIS IDR 45.000 di KEDAI KOPI",
            ),
        )
    }

    @Test
    fun suppressesClearInvestmentNotifications() {
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.bibit.bibitid",
                title = "Pembelian Berhasil",
                text = "Pembelian Reksa Dana Sucorinvest Money Market Fund Rp500.000 berhasil",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.stockbit.android",
                title = "Order Match",
                text = "Beli saham BBCA Rp1.000.000 selesai",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.EmasDigi",
                title = "Beli Emas Berhasil",
                text = "Pembelian emas 0.1 gram senilai Rp150.000",
                bigText = null,
            ),
        )
    }

    @Test
    fun promptsOnInvestmentAppOnlyWhenNoIdentifiableProductName() {
        assertTrue(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.bibit.bibitid",
                title = "Bibit",
                text = "Transaksi Rp500.000 berhasil diproses",
                bigText = null,
            ),
        )
    }

    @Test
    fun suppressesKnownSubscriptionsAndUtilities() {
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.jago.digitalBanking",
                title = "Transaksi Berhasil",
                text = "Pembayaran Spotify Rp54.990",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Pembayaran Berhasil",
                text = "Tagihan PLN Token Listrik Rp102.500",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.gojek.gopay",
                title = "Pembayaran Berhasil",
                text = "Pembayaran Claude Anthropic Rp320.000",
                bigText = null,
            ),
        )
    }

    @Test
    fun suppressesOwnWalletTopUpsAndTransfers() {
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.co.bri.brimo",
                title = "Top Up",
                text = "Top up DANA Rp100.000 berhasil",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.jago.digitalBanking",
                title = "Pindah Saldo",
                text = "Pindah saldo Rp250.000 ke Kantong Nabung",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.co.bri.brimo",
                title = "Transaksi",
                text = "Isi saldo ke rekening sendiri Rp500.000 berhasil",
                bigText = null,
            ),
        )
    }

    @Test
    fun suppressesOtpPromoAndFailedMessages() {
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Kode OTP",
                text = "Jangan bagikan kode OTP 123456. Promo cashback Rp50.000",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Pembayaran Gagal",
                text = "Transaksi Rp25.000 dibatalkan",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.co.bri.brimo",
                title = "Voucher Menanti",
                text = "Klaim voucher belanja Rp20.000 hari ini",
                bigText = null,
            ),
        )
    }

    @Test
    fun suppressesNonAllowListedAppAndMessagesWithoutCurrency() {
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "com.whatsapp",
                title = "Budi",
                text = "Transfer Rp50.000",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Info Akun",
                text = "Login berhasil dari perangkat baru",
                bigText = null,
            ),
        )
        assertFalse(
            DirectReplyFilter.shouldPrompt(
                pkg = "id.dana",
                title = "Info Transaksi",
                text = "Transaksi berhasil diproses",
                bigText = null,
            ),
        )
    }

    @Test
    fun summaryTitleFormatsConciseNotificationHeader() {
        assertEquals(
            "DANA · Pembayaran Rp25.000",
            DirectReplyFilter.summaryTitle(
                pkg = "id.dana",
                title = "Pembayaran Berhasil",
                text = "Kamu bayar Rp25.000 ke WARUNG BU SRI",
            ),
        )
        assertEquals(
            "BRImo · Transaksi",
            DirectReplyFilter.summaryTitle(
                pkg = "id.co.bri.brimo",
                title = "BRImo",
                text = "Transaksi selesai",
            ),
        )
        assertEquals(
            "BRImo · Transfer Rp150.000",
            DirectReplyFilter.summaryTitle(
                pkg = "id.co.bri.brimo",
                title = "Transfer Berhasil",
                text = "Transfer Rp150.000 ke ANDI WIJAYA",
            ),
        )
    }

    @Test
    fun summaryTitleStripsTrailingPunctuationFromAmountToken() {
        assertEquals(
            "DANA · Pembayaran Rp25.000",
            DirectReplyFilter.summaryTitle(
                pkg = "id.dana",
                title = "Pembayaran Berhasil",
                text = "Kamu bayar Rp25.000.",
            ),
        )
        assertEquals(
            "BRImo · Transaksi Rp1.250.000,50",
            DirectReplyFilter.summaryTitle(
                pkg = "id.co.bri.brimo",
                title = "BRImo",
                text = "Transaksi Rp1.250.000,50, berhasil!",
            ),
        )
    }

    @Test
    fun summaryTitleFallsBackToBigTextForAmountWhenTitleAndTextLackOne() {
        assertEquals(
            "BRImo · Transaksi IDR 45.000",
            DirectReplyFilter.summaryTitle(
                pkg = "id.co.bri.brimo",
                title = "Transaksi",
                text = "Ketuk untuk melihat detail",
                bigText = "Pembayaran QRIS IDR 45.000 di KEDAI KOPI.",
            ),
        )
    }
}
