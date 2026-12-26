package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DuitV2ModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun oldServerSummaryWithoutBudgetDecodes() {
        val s = json.decodeFromString<SummaryDto>(
            """{"period":"month","range":{"start":"2026-12-01","end":"2026-12-12"},"spent":1,"income":0,
               "spent_this_week":0,"spent_today":0,"previous":{"start":"a","end":"b","spent":0}}""")
        assertNull(s.budget)
        assertEquals(emptyList<DayDto>(), s.days)
    }

    @Test
    fun budgetAndLiveAssetsDecode() {
        val s = json.decodeFromString<SummaryDto>(
            """{"period":"month","range":{"start":"a","end":"b"},"spent":1830000,"income":0,"spent_this_week":0,
               "spent_today":0,"previous":{"start":"a","end":"b","spent":0},
               "budget":{"amount":3000000,"used_pct":61.0,"elapsed_pct":38.7,"pace":"kebablasan"},
               "days":[{"date":"2026-12-01","spent":40000}]}""")
        assertEquals("kebablasan", s.budget?.pace)
        val a = json.decodeFromString<AssetsDto>(
            """{"total_idr":10,"change_today_idr":-5,"as_of":null,"items":[{"name":"Jago","group":"Belum diisi",
               "wallet":"Jago","balance_idr":16000,"change_today_idr":0,"needs_opening":true}]}""")
        assertEquals(true, a.items.single().needsOpening)
        assertEquals(-5L, a.changeTodayIdr)
    }

    @Test
    fun aiToggleDoesNotSendBudget() {
        assertFalse(Json.encodeToString(AppSettingsDto(llmEnabled = false)).contains("budget"))
    }
}
