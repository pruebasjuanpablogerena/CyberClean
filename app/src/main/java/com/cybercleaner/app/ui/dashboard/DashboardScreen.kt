package com.cybercleaner.app.ui.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.domain.model.PhotoAnalysisState
import com.cybercleaner.app.domain.model.ReclaimEntry
import com.cybercleaner.app.domain.model.ScanSummary
import com.cybercleaner.app.ui.components.CircularGauge
import com.cybercleaner.app.ui.components.GradientButton
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.components.QuickAccessCard
import com.cybercleaner.app.ui.components.SectionTitle
import com.cybercleaner.app.ui.navigation.Routes
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.theme.HudFont
import com.cybercleaner.app.ui.theme.NeonBorder
import com.cybercleaner.app.ui.theme.NeonButtonShape
import com.cybercleaner.app.ui.theme.NeonCardShape
import com.cybercleaner.app.ui.theme.NeonCyan
import com.cybercleaner.app.ui.theme.NeonGold
import com.cybercleaner.app.ui.theme.NeonLime
import com.cybercleaner.app.ui.theme.NeonMagenta
import com.cybercleaner.app.ui.theme.NeonProgressBar
import com.cybercleaner.app.ui.theme.NeonViolet
import com.cybercleaner.app.ui.theme.RadarSweep
import com.cybercleaner.app.ui.theme.appear
import com.cybercleaner.app.ui.theme.neonGlow
import com.cybercleaner.app.util.formatBytes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(onNavigate: (String) -> Unit, viewModel: DashboardViewModel = hiltViewModel()) {
    val metrics by viewModel.metrics.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scan by viewModel.scan.collectAsStateWithLifecycle()
    val photoState by viewModel.photoState.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val totalReclaimed by viewModel.totalReclaimed.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()

    OnResumeEffect { viewModel.refreshPermissions() }

    Scaffold(containerColor = Color.Transparent) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Box(Modifier.appear(0)) { Header() } }

            item { Box(Modifier.appear(70)) { RankCard(totalReclaimed) } }

            item {
                Box(Modifier.appear(140)) {
                    Card(
                        shape = NeonCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = NeonBorder,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Top,
                        ) {
                            val storage = metrics.storage
                            val ram = metrics.ram
                            CircularGauge(
                                fraction = storage?.usedFraction ?: 0f,
                                title = "Disco",
                                valueLabel = "${((storage?.usedFraction ?: 0f) * 100).toInt()}%",
                                caption = if (storage != null) "${formatBytes(storage.usedBytes)} / ${formatBytes(storage.totalBytes)}" else "Calculando…",
                            )
                            CircularGauge(
                                fraction = ram?.usedFraction ?: 0f,
                                title = "RAM",
                                valueLabel = "${((ram?.usedFraction ?: 0f) * 100).toInt()}%",
                                caption = if (ram != null) "${formatBytes(ram.usedBytes)} / ${formatBytes(ram.totalBytes)}" else "Calculando…",
                                colorA = NeonMagenta,
                                colorB = NeonCyan,
                            )
                        }
                    }
                }
            }

            diagnostics?.let { report ->
                item { DiagnosticsCard(report, onDismiss = viewModel::dismissDiagnostics) }
            }

            item {
                val granted = AppPermission.entries.count { permissions.isGranted(it) }
                val total = AppPermission.entries.size
                Box(Modifier.appear(200)) {
                    Card(
                        onClick = { onNavigate(Routes.PERMISSIONS) },
                        shape = NeonCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (granted == total) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.secondaryContainer
                        ),
                        border = NeonBorder,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Security, null, tint = if (granted == total) NeonLime else NeonMagenta)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("PERMISOS  $granted/$total", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    if (granted == total) "Sistema listo" else "Toca para revisar y conceder los que faltan",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Box(Modifier.appear(260)) {
                    GradientButton(
                        text = if (scan is ScanUiState.Scanning) "Escaneando…" else "Análisis inteligente · 1 toque",
                        icon = Icons.Rounded.AutoAwesome,
                        enabled = scan !is ScanUiState.Scanning,
                        pulse = scan !is ScanUiState.Scanning,
                        onClick = viewModel::startSmartScan,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                AnimatedContent(targetState = scan, label = "scan", modifier = Modifier.animateContentSize()) { state ->
                    when (state) {
                        ScanUiState.Idle -> Unit
                        is ScanUiState.Scanning -> ScanningCard(state.step)
                        is ScanUiState.Done -> ScanSummaryCard(state.summary, photoState, onNavigate)
                    }
                }
            }

            item { SectionTitle("Módulos") }
            item {
                Row(Modifier.appear(300), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.CleaningServices, "Limpieza profunda", "Basura, caché y temporales",
                        { onNavigate(Routes.DEEP_CLEAN) }, Modifier.weight(1f), accent = NeonCyan)
                    QuickAccessCard(Icons.Rounded.PhotoLibrary, "Galería inteligente", "IA: borrosas y repetidas",
                        { onNavigate(Routes.PHOTOS) }, Modifier.weight(1f), accent = NeonMagenta)
                }
            }
            item {
                Row(Modifier.appear(360), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.VideoLibrary, "Videos y archivos", "Previsualiza y borra",
                        { onNavigate(Routes.MEDIA) }, Modifier.weight(1f), accent = NeonViolet)
                    QuickAccessCard(Icons.Rounded.Memory, "RAM y apps", "Libera memoria",
                        { onNavigate(Routes.RAM) }, Modifier.weight(1f), accent = NeonLime)
                }
            }
            item {
                Row(Modifier.appear(420), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.Transform, "Convertidor", "H.265, MP3 320 kbps, fotos",
                        { onNavigate(Routes.CONVERTER) }, Modifier.weight(1f), accent = NeonGold)
                    QuickAccessCard(Icons.Rounded.SmartToy, "Asistente IA", "Plan de limpieza",
                        { onNavigate(Routes.ASSISTANT) }, Modifier.weight(1f), accent = NeonCyan)
                }
            }

            item { Box(Modifier.appear(480)) { ReclaimedHistoryCard(history, totalReclaimed) } }
            item { PrivacyNote() }
        }
    }
}

// ───────────────────────── Cabecera y rango ─────────────────────────

@Composable
private fun Header() {
    val transition = rememberInfiniteTransition(label = "cursor")
    val blink by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "blink")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(50.dp).neonGlow(NeonCyan, NeonButtonShape, 1.dp, 10.dp).clip(NeonButtonShape)
                .background(Brush.linearGradient(listOf(NeonViolet, NeonCyan))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Security, null, tint = Color(0xFF05060F), modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                "CYBERCLEAN",
                style = MaterialTheme.typography.headlineMedium.copy(
                    brush = Brush.horizontalGradient(listOf(NeonCyan, NeonMagenta)), fontWeight = FontWeight.Black,
                ),
            )
            Row {
                Text("LIMPIEZA INTELIGENTE // IA OFFLINE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (blink < 0.5f) " █" else "  ", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            }
        }
    }
}

private data class Rank(val level: Int, val name: String, val from: Long, val to: Long?)

private const val GB = 1024L * 1024 * 1024
private val RANKS = listOf(
    Rank(1, "Recluta", 0, GB / 2),
    Rank(2, "Limpiador", GB / 2, 2 * GB),
    Rank(3, "Cazador de Basura", 2 * GB, 10 * GB),
    Rank(4, "Maestro del Espacio", 10 * GB, 30 * GB),
    Rank(5, "Guardián Cyber", 30 * GB, 100 * GB),
    Rank(6, "Leyenda Neón", 100 * GB, null),
)

/** Sistema de rangos: cada byte liberado es XP. */
@Composable
private fun RankCard(totalBytes: Long) {
    val rank = RANKS.last { totalBytes >= it.from }
    val next = RANKS.firstOrNull { it.level == rank.level + 1 }
    val progress = if (rank.to == null) 1f else ((totalBytes - rank.from).toFloat() / (rank.to - rank.from)).coerceIn(0f, 1f)
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = NeonBorder,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(54.dp).neonGlow(NeonGold, NeonButtonShape, 1.dp, 8.dp).clip(NeonButtonShape)
                        .background(Brush.linearGradient(listOf(NeonMagenta.copy(alpha = 0.5f), NeonViolet.copy(alpha = 0.5f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LV", style = MaterialTheme.typography.labelSmall, color = NeonGold)
                        Text("${rank.level}", style = MaterialTheme.typography.titleLarge.copy(fontFamily = HudFont), fontWeight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(rank.name.uppercase(), style = MaterialTheme.typography.titleLarge, color = NeonGold)
                    Text(
                        "XP  ${formatBytes(totalBytes)}" + (rank.to?.let { " / ${formatBytes(it)}" } ?: "  ·  RANGO MÁXIMO"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            NeonProgressBar(progress, Modifier.fillMaxWidth(), color = NeonGold)
            if (next != null) {
                Text(
                    "Libera ${formatBytes(rank.to!! - totalBytes)} más para ascender a «${next.name}»",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("Has alcanzado la cima. Eres una leyenda.", style = MaterialTheme.typography.bodySmall, color = NeonGold)
            }
        }
    }
}

// ───────────────────────── Escaneo y resumen ─────────────────────────

@Composable
private fun ScanningCard(step: String) {
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = NeonBorder,
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RadarSweep()
            Spacer(Modifier.width(16.dp))
            Column {
                Text("ESCANEANDO SISTEMA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = NeonCyan)
                Text(step, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ScanSummaryCard(summary: ScanSummary, photoState: PhotoAnalysisState, onNavigate: (String) -> Unit) {
    val photoBytes = (photoState as? PhotoAnalysisState.Done)?.result?.reclaimableBytes ?: 0L
    val total = summary.junkBytes + photoBytes
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = NeonBorder,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("RECUPERABLE AHORA", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                formatBytes(total),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = HudFont, fontWeight = FontWeight.Black,
                    brush = Brush.horizontalGradient(listOf(NeonCyan, NeonLime)),
                ),
            )

            SummaryRow(Icons.Rounded.CleaningServices, "Basura y temporales",
                if (summary.allFilesGranted) "${summary.junkCount} elementos" else "Requiere acceso a todos los archivos",
                formatBytes(summary.junkBytes), NeonCyan) { onNavigate(Routes.DEEP_CLEAN) }

            val photoDetail: String
            val photoValue: String
            when (photoState) {
                is PhotoAnalysisState.Running -> {
                    photoDetail = if (photoState.total > 0) "${photoState.phase} · ${photoState.done}/${photoState.total}" else photoState.phase
                    photoValue = "…"
                }
                is PhotoAnalysisState.Done -> {
                    photoDetail = "${photoState.result.groups.size} grupos repetidos · ${photoState.result.blurryPhotos.size} de mala calidad"
                    photoValue = formatBytes(photoState.result.reclaimableBytes)
                }
                is PhotoAnalysisState.Error -> { photoDetail = "Error: ${photoState.message}"; photoValue = "—" }
                PhotoAnalysisState.Idle -> { photoDetail = "Elige carpetas en Galería inteligente"; photoValue = "—" }
            }
            SummaryRow(Icons.Rounded.PhotoLibrary, "Fotos (IA local)", photoDetail, photoValue, NeonMagenta) { onNavigate(Routes.PHOTOS) }

            SummaryRow(Icons.Rounded.VideoLibrary, "Videos", "${summary.videoCount} videos", formatBytes(summary.videoBytes), NeonViolet) { onNavigate(Routes.MEDIA) }
            SummaryRow(Icons.Rounded.Storage, "Archivos de más de 50 MB", "${summary.largeCount} archivos", formatBytes(summary.largeBytes), NeonGold) { onNavigate(Routes.MEDIA) }
            SummaryRow(Icons.Rounded.Description, "Documentos y descargas", "${summary.docCount} archivos", formatBytes(summary.docBytes), NeonLime) { onNavigate(Routes.MEDIA) }
        }
    }
}

@Composable
private fun SummaryRow(icon: ImageVector, title: String, detail: String, value: String, accent: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(NeonButtonShape).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFamily = HudFont), color = accent, fontWeight = FontWeight.Bold)
    }
}

// ───────────────────────── Historial ─────────────────────────

@Composable
private fun ReclaimedHistoryCard(entries: List<ReclaimEntry>, total: Long) {
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = NeonBorder,
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, null, tint = NeonCyan)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("ESPACIO RECUPERADO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Total acumulado: ${formatBytes(total)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            ReclaimedChart(entries)
        }
    }
}

@Composable
private fun ReclaimedChart(entries: List<ReclaimEntry>) {
    val days = remember(entries) {
        val cal = Calendar.getInstance()
        val formatter = SimpleDateFormat("EEE", Locale.getDefault())
        (6 downTo 0).map { back ->
            val start = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -back)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val from = start.timeInMillis
            val to = from + 24L * 3600 * 1000
            formatter.format(Date(from)).take(3).uppercase() to entries.filter { it.timestamp in from until to }.sumOf { it.bytes }
        }
    }
    val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)

    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val progress by animateFloatAsState(if (started) 1f else 0f, tween(1000), label = "bars")
    val barBrush = Brush.verticalGradient(listOf(NeonCyan, NeonViolet))

    Column {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val slot = size.width / days.size
            val barWidth = slot * 0.5f
            days.forEachIndexed { i, (_, bytes) ->
                val x = i * slot + (slot - barWidth) / 2
                drawRoundRect(Color.White.copy(alpha = 0.05f), Offset(x, 0f), Size(barWidth, size.height), CornerRadius(6f, 6f))
                val h = size.height * (bytes.toFloat() / max) * progress
                if (h > 0f) {
                    drawRoundRect(NeonCyan.copy(alpha = 0.25f), Offset(x - 3f, size.height - h - 3f), Size(barWidth + 6f, h + 6f), CornerRadius(8f, 8f))
                    drawRoundRect(barBrush, Offset(x, size.height - h), Size(barWidth, h), CornerRadius(6f, 6f))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (label, _) ->
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PrivacyNote() {
    Text(
        "// Todo el análisis (IA incluida) ocurre en tu dispositivo. CyberClean no sube tus fotos ni archivos a ningún servidor.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DiagnosticsCard(report: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        border = NeonBorder,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LA APP SE CERRÓ INESPERADAMENTE", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(report.take(900), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("CyberClean diagnóstico", report))
                }) { Text("COPIAR", fontFamily = HudFont) }
                TextButton(onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, report)
                    context.startActivity(android.content.Intent.createChooser(send, "Compartir diagnóstico")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("COMPARTIR", fontFamily = HudFont) }
                TextButton(onClick = onDismiss) { Text("DESCARTAR", fontFamily = HudFont) }
            }
        }
    }
}
