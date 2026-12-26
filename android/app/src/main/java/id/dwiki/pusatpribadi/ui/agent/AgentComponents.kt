package id.dwiki.pusatpribadi.ui.agent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.AgentApprovalDto
import id.dwiki.pusatpribadi.data.remote.AgentFilePreviewDto
import id.dwiki.pusatpribadi.data.remote.AgentModelDto
import id.dwiki.pusatpribadi.data.remote.AgentSessionDto
import id.dwiki.pusatpribadi.data.remote.AgentSummaryItemsDto
import id.dwiki.pusatpribadi.data.remote.LaptopStatusDto
import id.dwiki.pusatpribadi.ui.components.ShieldSilhouette
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

@Composable
fun ThinkingBlock(thoughts: List<String>, streaming: Boolean) {
    if (thoughts.isEmpty()) return
    var expanded by remember(streaming) { mutableStateOf(streaming) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = PusatColors.bgSunken,
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Psychology, contentDescription = null, tint = PusatColors.textMuted, modifier = Modifier.size(16.dp))
                Text(
                    if (streaming) "Sedang berpikir..." else "Thought (${thoughts.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = PusatColors.textMuted,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = PusatColors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                Text(
                    thoughts.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.textMuted,
                )
            }
        }
    }
}

@Composable
fun ToolCallCard(tool: UiToolCall) {
    var expanded by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val hasOutput = tool.output.isNotBlank()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = PusatColors.bgSurface,
        border = BorderStroke(1.dp, PusatColors.lineSoft),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Build, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(16.dp))
                Text(
                    tool.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = PusatColors.textInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (hasOutput) PusatColors.statusOkTint else PusatColors.orangeTint)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        if (hasOutput) "Selesai" else "Berjalan",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasOutput) PusatColors.statusOk else PusatColors.orangeDeep,
                    )
                }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = PusatColors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expanded) {
                if (tool.args.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tool.args, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = PusatColors.textMuted)
                }
                if (hasOutput) {
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(10.dp), color = PusatColors.bgHero) {
                        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Output", style = MaterialTheme.typography.labelSmall, color = PusatColors.textOnHeroMuted)
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(tool.output)) },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "Salin output",
                                        tint = PusatColors.orangePeach,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Text(
                                tool.output,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = PusatColors.textOnHero,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InlineApprovalCard(
    approval: AgentApprovalDto,
    onResolve: (String) -> Unit,
) {
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = PusatColors.bgHero,
        border = BorderStroke(1.5.dp, PusatColors.orangeMain),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (isSiluet) {
                ShieldSilhouette(
                    color = PusatColors.orangePeach.copy(alpha = 0.14f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).size(64.dp),
                )
            }
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = PusatColors.orangeMain, modifier = Modifier.size(20.dp))
                    Text(
                        "Butuh Izin · ${approval.riskLevel.uppercase()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PusatColors.orangePeach,
                    )
                }
                Text(approval.toolName, style = MaterialTheme.typography.titleSmall, color = PusatColors.textOnHero)
                if (approval.summary.isNotBlank()) {
                    Text(
                        approval.summary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = PusatColors.textOnHeroMuted,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onResolve("approve_once") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PusatColors.orangeMain,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) { Text("Allow Once") }
                    if (approval.riskLevel != "external" && approval.riskLevel != "destructive") {
                        OutlinedButton(
                            onClick = { onResolve("approve_session") },
                            border = BorderStroke(1.dp, PusatColors.orangePeach),
                        ) { Text("Session", color = PusatColors.textOnHero) }
                    }
                    TextButton(onClick = { onResolve("reject") }) {
                        Text("Reject", color = PusatColors.statusAlert)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuxPaneSheet(
    summary: AgentSummaryItemsDto,
    cronSessions: List<AgentSessionDto>,
    onSelectCronSession: (String) -> Unit,
    onPreviewFile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val titles = listOf("Files (${summary.filesChanged.size})", "Cron Runs (${cronSessions.size})", "Artifacts (${summary.artifacts.size})")
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PusatColors.bgSurface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            TabRow(selectedTabIndex = tab, containerColor = PusatColors.bgSurface, contentColor = PusatColors.orangeDeep) {
                titles.forEachIndexed { idx, label ->
                    Tab(selected = tab == idx, onClick = { tab = idx }, text = { Text(label, maxLines = 1) })
                }
            }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> if (summary.filesChanged.isEmpty()) {
                    Text("Belum ada file yang diubah di sesi ini.", color = PusatColors.textMuted)
                } else {
                    summary.filesChanged.forEach { path ->
                        Text(
                            path,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PusatColors.orangeDeep,
                            modifier = Modifier.fillMaxWidth().clickable { onPreviewFile(path) }.padding(vertical = 10.dp),
                        )
                        HorizontalDivider(color = PusatColors.lineSoft)
                    }
                }
                1 -> if (cronSessions.isEmpty()) {
                    Text("Belum ada riwayat cron run.", color = PusatColors.textMuted)
                } else {
                    cronSessions.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSelectCronSession(s.id); onDismiss() }.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(s.title, color = PusatColors.textInk, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(s.status, color = PusatColors.textMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        HorizontalDivider(color = PusatColors.lineSoft)
                    }
                }
                2 -> if (summary.artifacts.isEmpty()) {
                    Text("Belum ada artifact di sesi ini.", color = PusatColors.textMuted)
                } else {
                    summary.artifacts.forEach { path ->
                        Text(
                            path,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PusatColors.orangeDeep,
                            modifier = Modifier.fillMaxWidth().clickable { onPreviewFile(path) }.padding(vertical = 10.dp),
                        )
                        HorizontalDivider(color = PusatColors.lineSoft)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun FilePreviewDialog(preview: AgentFilePreviewDto, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(preview.path, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Text(
                preview.content,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

@Composable
fun NewCronDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, expr: String, prompt: String, policy: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var expr by remember { mutableStateOf("0 7 * * *") }
    var prompt by remember { mutableStateOf("") }
    var policy by remember { mutableStateOf("safe_only") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jadwal Cron Baru") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama") }, singleLine = true)
                OutlinedTextField(value = expr, onValueChange = { expr = it }, label = { Text("Cron (WIB, mis. 0 7 * * *)") }, singleLine = true)
                OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Instruksi Agent") }, minLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = policy == "safe_only", onClick = { policy = "safe_only" }, label = { Text("Safe Only") })
                    FilterChip(selected = policy == "queue_approval", onClick = { policy = "queue_approval" }, label = { Text("Queue 24h") })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && prompt.isNotBlank()) { onCreate(name.trim(), expr.trim(), prompt.trim(), policy); onDismiss() } },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PusatColors.orangeMain,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    models: List<AgentModelDto>,
    selectedModelId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val grouped = remember(models) { models.groupBy { it.family } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PusatColors.bgSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Pilih Model Antigravity", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
            if (models.isEmpty()) {
                Text("Daftar model belum termuat. Tarik ulang atau cek server.", color = PusatColors.textMuted)
            } else {
                grouped.forEach { (family, items) ->
                    Text(
                        family,
                        style = MaterialTheme.typography.labelLarge,
                        color = PusatColors.orangeDeep,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    items.forEach { m ->
                        val active = m.id == selectedModelId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) PusatColors.orangeTint else PusatColors.bgSunken,
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(m.id); onDismiss() },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    m.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (active) PusatColors.orangeDeep else PusatColors.textInk,
                                    modifier = Modifier.weight(1f),
                                )
                                if (active) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaptopMonitorSheet(
    laptop: LaptopStatusDto,
    laptopError: String? = null,
    remoteConnected: Boolean,
    onRefresh: () -> Unit,
    onOpenRemote: (wsUrl: String, token: String, hostname: String) -> Unit,
    onDisconnectRemote: () -> Unit,
    onIntervene: (action: String, conversationId: String?, prompt: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var sendTargetId by remember { mutableStateOf<String?>(null) }
    var promptDraft by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PusatColors.bgSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Computer, contentDescription = null, tint = PusatColors.textInk)
                Column(modifier = Modifier.weight(1f)) {
                    Text(laptop.hostname ?: "Laptop Windows", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                    Text(
                        if (laptop.online) "Online · ${laptop.activeAgyCount} proses agy" else "Offline (menunggu heartbeat Tailscale)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (laptop.online) PusatColors.statusOk else PusatColors.textMuted,
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang", tint = PusatColors.textMuted)
                }
            }

            laptopError?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = PusatColors.statusAlert.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Gagal cek status laptop (pastikan Tailscale di HP aktif): $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.statusAlert,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // Primary Remote Desktop (AnyDesk-style) CTA
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val url = laptop.vncWsUrl
                        val tok = laptop.vncWsToken
                        if (url != null && tok != null) {
                            onDismiss()
                            onOpenRemote(url, tok, laptop.hostname ?: "Laptop")
                        }
                    },
                    enabled = laptop.vncReady && laptop.vncWsUrl != null && laptop.vncWsToken != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeMain,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.DesktopWindows, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (remoteConnected) "Buka Layar (Terhubung)" else "Remote Layar")
                }
                if (remoteConnected) {
                    OutlinedButton(onClick = onDisconnectRemote) {
                        Text("Matikan", color = PusatColors.statusAlert)
                    }
                }
            }

            HorizontalDivider(color = PusatColors.lineSoft)
            Text("Sesi Antigravity di Laptop (${laptop.sessions.size})", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)

            if (laptop.sessions.isEmpty()) {
                Text("Belum ada sesi Antigravity terlapor dari laptop.", style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
            } else {
                laptop.sessions.forEach { s ->
                    Surface(shape = RoundedCornerShape(16.dp), color = PusatColors.bgSunken, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (s.status == "running") PusatColors.statusOk else PusatColors.graySand)
                                )
                                Text(
                                    s.title.ifBlank { s.conversationId.take(12) },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PusatColors.textInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(s.status, style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                            }
                            if (s.lastSnippet.isNotBlank()) {
                                Text(s.lastSnippet, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { sendTargetId = s.conversationId; promptDraft = "" }) {
                                    Text("Kirim Instruksi", color = PusatColors.orangeDeep)
                                }
                                if (s.status == "running") {
                                    TextButton(onClick = { onIntervene("stop_session", s.conversationId, null) }) {
                                        Text("Stop", color = PusatColors.statusAlert)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (laptop.recentCommands.isNotEmpty()) {
                HorizontalDivider(color = PusatColors.lineSoft)
                Text("Riwayat Perintah Laptop", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                laptop.recentCommands.take(4).forEach { c ->
                    Text(
                        "${c.action} (${c.status}): ${c.output.take(120)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.textMuted,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (sendTargetId != null) {
        AlertDialog(
            onDismissRequest = { sendTargetId = null },
            title = { Text("Kirim Instruksi ke Laptop") },
            text = {
                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    label = { Text("Prompt (mode accept-edits)") },
                    minLines = 2,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (promptDraft.isNotBlank()) {
                            onIntervene("send_prompt", sendTargetId, promptDraft.trim())
                            sendTargetId = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeMain,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                ) { Text("Kirim") }
            },
            dismissButton = { TextButton(onClick = { sendTargetId = null }) { Text("Batal") } },
        )
    }
}

