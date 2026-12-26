package id.dwiki.pusatpribadi.ui.components

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ComponentsSemanticsTest {
    @get:Rule val compose = createComposeRule()

    private fun tx(direction: String, kind: String, amount: Long, counterparty: String = "BUDI") = TransactionDto(
        id = 1, occurredAt = "2026-12-10T05:00:00Z", wallet = "DANA", direction = direction, amountIdr = amount,
        counterparty = counterparty, category = if (kind == "spending") "Makan" else null, kind = kind,
        source = "notification",
    )

    @Test fun arcGaugeDescribesShares() {
        compose.setContent {
            PusatTheme {
                ArcGauge(listOf(ArcSegment("Makan", 42.2f, PusatColors.orangeMain),
                    ArcSegment("Kebutuhan", 22.7f, PusatColors.orangePeach))) { Text("x") }
            }
        }
        compose.onNodeWithContentDescription("Makan 42 persen, Kebutuhan 23 persen").assertExists()
    }

    @Test fun incomeRowShowsPlusAmount() {
        compose.setContent { PusatTheme { TransactionRow(tx("in", "income", 500_000)) {} } }
        compose.onNodeWithText("+Rp500.000").assertExists()
    }

    @Test fun spendingRowShowsMinusAmountAndCategory() {
        compose.setContent { PusatTheme { TransactionRow(tx("out", "spending", 25_000, "WARUNG BU SRI")) {} } }
        compose.onNodeWithText("−Rp25.000").assertExists()
        compose.onNodeWithText("WARUNG BU SRI").assertExists()
        compose.onNodeWithText("Makan · DANA").assertExists()
        compose.onNodeWithText("12.00").assertExists()  // own line under the amount, never cut off at large font
    }

    @Test fun transferRowSaysPindahDompet() {
        compose.setContent { PusatTheme { TransactionRow(tx("out", "transfer", 100_000, "DANA - 0812")) {} } }
        compose.onNodeWithText("DANA · pindah dompet").assertExists()
        compose.onNodeWithText("12.00").assertExists()
        compose.onNodeWithText("Rp100.000").assertExists()
    }
}
