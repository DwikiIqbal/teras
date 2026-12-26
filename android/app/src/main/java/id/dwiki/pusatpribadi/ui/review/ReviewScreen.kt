package id.dwiki.pusatpribadi.ui.review

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.ReviewItemDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.InboxCheckSilhouette
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.timeLabel
import id.dwiki.pusatpribadi.ui.detail.CATEGORY_NAMES
import id.dwiki.pusatpribadi.ui.detail.dateLabel
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

@Composable
fun ReviewScreen(vm: ReviewViewModel) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        vm.loadDismissed()
        onPauseOrDispose { }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.loadCategories() }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var dismissedOpen by rememberSaveable { mutableStateOf(false) }
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { BodyText("Notifikasi yang belum bisa dibaca otomatis. Jadikan transaksi atau abaikan.") }
        ui.message?.let { m -> item { Text(m, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) } }
        if (ui.items.isEmpty() && !ui.loading) {
            item {
                PusatCard {
                    Box(Modifier.fillMaxWidth()) {
                        if (isSiluet) {
                            InboxCheckSilhouette(
                                color = PusatColors.statusOk.copy(alpha = 0.20f),
                                modifier = Modifier.align(Alignment.CenterEnd).size(48.dp),
                            )
                        }
                        BodyText("Tidak ada yang perlu dicek.")
                    }
                }
            }
        }
        items(ui.items, key = { "${it.source}:${it.id}" }) { r ->
            ReviewCard(r, ui.categories.ifEmpty { CATEGORY_NAMES }, expanded = open == r.id, onExpand = { open = if (open == r.id) null else r.id },
                onIgnore = { vm.ignore(r.id, r.source) },
                onSave = { dir, amount, name, cat -> vm.makeTransaction(r.id, dir, amount, name, cat, r.source) })
        }
        item(key = "dismissed-header") {
            TextButton(onClick = { dismissedOpen = !dismissedOpen }, modifier = Modifier.testTag("review-dismissed")) {
                Text("Disingkirkan Gemini (7 hari)${if (ui.dismissed.isEmpty()) "" else " · ${ui.dismissed.size}"}")
                Spacer(Modifier.width(4.dp))
                RotatingChevron(expanded = dismissedOpen, tint = PusatColors.orangeDeep)
            }
        }
        if (dismissedOpen) {
            if (ui.dismissed.isEmpty()) item(key = "dismissed-empty") { PusatCard { BodyText("Tidak ada yang disingkirkan.") } }
            items(ui.dismissed, key = { "dismissed:${it.id}" }) { r ->
                PusatCard {
                    CardTitle(r.title)
                    BodyText(r.bigText ?: r.text, muted = false)
                    BodyText("${r.`package`} · ${dateLabel(r.postedAt)} ${timeLabel(r.postedAt)}")
                    TextButton(onClick = { vm.restore(r.id) }) { Text("Kembalikan") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(
    r: ReviewItemDto,
    categories: List<String>,
    expanded: Boolean,
    onExpand: () -> Unit,
    onIgnore: () -> Unit,
    onSave: (direction: String, amount: String, name: String, category: String?) -> Unit,
) {
    var direction by rememberSaveable(r.id) { mutableStateOf("out") }
    var amount by rememberSaveable(r.id) { mutableStateOf("") }
    var name by rememberSaveable(r.id) { mutableStateOf("") }
    var category by rememberSaveable(r.id) { mutableStateOf<String?>(null) }
    PusatCard(Modifier.animateContentSize(tween(320, easing = FastOutSlowInEasing))) {
        CardTitle(r.title)
        BodyText(r.bigText ?: r.text, muted = false)
        BodyText("${r.`package`} · ${dateLabel(r.postedAt)} ${timeLabel(r.postedAt)}")
        Row {
            TextButton(onClick = onIgnore) { Text("Abaikan") }
            TextButton(onClick = onExpand) {
                Text("Jadikan transaksi")
                Spacer(Modifier.width(4.dp))
                RotatingChevron(expanded = expanded, tint = PusatColors.orangeDeep)
            }
        }
        SmoothExpand(expanded = expanded) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("out" to "Keluar", "in" to "Masuk").forEach { (k, label) ->
                        val on = k == direction
                        Chip(label, if (on) PusatColors.orangeMain else PusatColors.bgSunken,
                            if (on) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk, Modifier.clickable { direction = k })
                    }
                }
                PusatTextField(amount, { amount = it }, "Nominal", "50rb")
                PusatTextField(name, { name = it }, "Nama", "nama toko / orang")
                if (direction == "out") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { c ->
                            val on = c == category
                            Chip(c, if (on) PusatColors.orangeMain else PusatColors.bgSunken,
                                if (on) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk, Modifier.clickable { category = c })
                        }
                    }
                }
                PrimaryButton("Simpan", enabled = amount.isNotBlank(), onClick = {
                    onSave(direction, amount, name, category.takeIf { direction == "out" })
                })
            }
        }
    }
}
