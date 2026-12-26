package id.dwiki.pusatpribadi.debug

import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SampleExporterTest {
    private val rows = listOf(
        RawNotificationEntity(id = 1, key = "k1", pkg = "id.dana", title = "Pembayaran Berhasil", text = "Rp25.000",
            bigText = null, postedAtEpochMs = 1796967605000L, zoneId = "Asia/Jakarta"),
        RawNotificationEntity(id = 2, key = "k2", pkg = "id.co.bri.brimo", title = "BRImo", text = "Transfer",
            bigText = "Transfer Rp1.250.000\nke 🦎 \"Reptil\"", postedAtEpochMs = 1796967606000L, zoneId = "Asia/Jakarta"),
    )

    @Test
    fun exportsOneJsonObjectPerLineWithSixKeys() {
        val lines = SampleExporter.export(rows).trimEnd('\n').split('\n')
        assertEquals(2, lines.size)
        val objs = lines.map { Json.parseToJsonElement(it).jsonObject }
        objs.forEach { assertEquals(setOf("pkg", "key", "title", "text", "big_text", "posted_at"), it.keys) }
        assertEquals("2026-12-11T12:40:05+07:00", objs[0]["posted_at"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, objs[0]["big_text"])
        assertEquals("Transfer Rp1.250.000\nke 🦎 \"Reptil\"", objs[1]["big_text"]!!.jsonPrimitive.content)
    }

    @Test
    fun exportsUserNoteWhenSet() {
        val withNote = listOf(
            rows[0].copy(userNote = "Warung bu sri"),
        )
        val line = SampleExporter.export(withNote).trimEnd('\n')
        val obj = Json.parseToJsonElement(line).jsonObject
        assertEquals("Warung bu sri", obj["user_note"]!!.jsonPrimitive.content)
    }
}
