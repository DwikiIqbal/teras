package id.dwiki.pusatpribadi.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {
    @Test fun rupiah() {
        assertEquals("Rp25.000", formatRupiah(25_000))
        assertEquals("Rp1.850.000", formatRupiah(1_850_000))
        assertEquals("Rp0", formatRupiah(0))
        assertEquals("−Rp25.000", formatRupiah(-25_000))
    }

    @Test fun short() {
        assertEquals("Rp1,85jt", formatShort(1_850_000))
        assertEquals("Rp2jt", formatShort(2_000_000))
        assertEquals("Rp1,5jt", formatShort(1_500_000))
        assertEquals("Rp412rb", formatShort(412_000))
        assertEquals("Rp999", formatShort(999))
        assertEquals("−Rp412rb", formatShort(-412_000))
    }
}
