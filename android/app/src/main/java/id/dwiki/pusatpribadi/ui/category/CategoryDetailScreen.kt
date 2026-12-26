package id.dwiki.pusatpribadi.ui.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.components.TransactionRow
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.theme.PusatColors

/** The latest 100 transactions in one category. */
@Composable
fun CategoryDetailScreen(repo: DuitRepository, name: String, onOpenTx: (TransactionDto) -> Unit) {
    val result by produceState<Result<List<TransactionDto>>?>(null, name) {
        value = repo.transactionsPage(beforeId = null, limit = 100, category = name)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val r = result
        when {
            r == null -> item { BodyText("Memuat…") }
            r.isFailure -> item {
                Text(r.exceptionOrNull()?.message.orEmpty(), color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                val txs = r.getOrThrow()
                item {
                    PusatCard {
                        CardTitle(name)
                        BodyText("${txs.size} transaksi terakhir · ${formatRupiah(txs.filter { it.kind == "spending" }.sumOf { it.amountIdr })}")
                    }
                }
                item {
                    PusatCard {
                        if (txs.isEmpty()) BodyText("Belum ada transaksi.")
                        txs.forEach { tx -> TransactionRow(tx) { onOpenTx(tx) } }
                    }
                }
            }
        }
    }
}
