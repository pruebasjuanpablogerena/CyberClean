package com.cybercleaner.app.ui.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.ui.theme.CyberCobalt
import com.cybercleaner.app.ui.theme.CyberCyan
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

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Header() }

            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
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
                            title = "Almacenamiento",
                            valueLabel = "${((storage?.usedFraction ?: 0f) * 100).toInt()}%",
                            caption = if (storage != null) "${formatBytes(storage.usedBytes)} / ${formatBytes(storage.totalBytes)}" else "Calculando…",
                        )
                        CircularGauge(
                            fraction = ram?.usedFraction ?: 0f,
                            title = "RAM activa",
                            valueLabel = "${((ram?.usedFraction ?: 0f) * 100).toInt()}%",
                            caption = if (ram != null) "${formatBytes(ram.usedBytes)} / ${formatBytes(ram.totalBytes)}" else "Calculando…",
                            colorA = CyberCyan,
                            colorB = CyberCobalt,
                        )
                    }
                }
            }

            diagnostics?.let { report ->
                item { DiagnosticsCard(report, onDismiss = viewModel::dismissDiagnostics) }
            }

            item {
                val granted = AppPermission.entries.count { permissions.isGranted(it) }
                val total = AppPermission.entries.size
                Card(
                    onClick = { onNavigate(Routes.PERMISSIONS) },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (granted == total) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer
                    ),
                ) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Security, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Permisos: $granted de $total concedidos", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (granted == total) "Todo listo" else "Toca para revisar y conceder los que faltan",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                GradientButton(
                    text = if (scan is ScanUiState.Scanning) "Analizando…" else "Análisis inteligente con 1 toque",
                    icon = Icons.Rounded.AutoAwesome,
                    enabled = scan !is ScanUiState.Scanning,
                    onClick = viewModel::startSmartScan,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                AnimatedContent(targetState = scan, label = "scan", modifier = Modifier.animateContentSize()) { state ->
                    when (state) {
                        ScanUiState.Idle -> Unit
                        is ScanUiState.Scanning -> ProgressCard("Escaneando tu teléfono", state.step, null)
                        is ScanUiState.Done -> ScanSummaryCard(state.summary, photoState, onNavigate)
                    }
                }
            }

            item { SectionTitle("Acceso rápido") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.CleaningServices, "Limpieza profunda", "Basura, caché y temporales",
                        { onNavigate(Routes.DEEP_CLEAN) }, Modifier.weight(1f))
                    QuickAccessCard(Icons.Rounded.PhotoLibrary, "Galería inteligente", "IA local: borrosas y repetidas",
                        { onNavigate(Routes.PHOTOS) }, Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.VideoLibrary, "Videos y documentos", "Previsualiza y comprime",
                        { onNavigate(Routes.MEDIA) }, Modifier.weight(1f))
                    QuickAccessCard(Icons.Rounded.Memory, "RAM y apps", "Libera memoria y desinstala",
                        { onNavigate(Routes.RAM) }, Modifier.weight(1f))
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAccessCard(Icons.Rounded.Transform, "Convertidor de medios", "H.265, MP3 320 kbps, fotos",
                        { onNavigate(Routes.CONVERTER) }, Modifier.weight(1f))
                    QuickAccessCard(Icons.Rounded.SmartToy, "Asistente IA", "Plan de limpieza inteligente",
                        { onNavigate(Routes.ASSISTANT) }, Modifier.weight(1f))
                }
            }

            item { ReclaimedHistoryCard(history, totalReclaimed) }
            item { PrivacyNote() }
        }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(CyberCobalt, CyberCyan))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Security, null, tint = androidx.compose.ui.graphics.Color.White) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("CyberClean", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Limpieza inteligente 100% offline", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ScanSummaryCard(summary: ScanSummary, photoState: PhotoAnalysisState, onNavigate: (String) -> Unit) {
    val photoBytes = (photoState as? PhotoAnalysisState.Done)?.result?.reclaimableBytes ?: 0L
    val total = summary.junkBytes + photoBytes
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Recuperable ahora mismo", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatBytes(total), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)

            SummaryRow(Icons.Rounded.CleaningServices, "Basura y temporales",
                if (summary.allFilesGranted) "${summary.junkCount} elementos" else "Requiere acceso a todos los archivos",
                formatBytes(summary.junkBytes)) { onNavigate(Routes.DEEP_CLEAN) }

            val photoDetail: String
            val photoValue: String
            when (photoState) {
                is PhotoAnalysisState.Running -> {
                    photoDetail = if (photoState.total > 0) "${photoState.phase} · ${photoState.done}/${photoState.total}" else photoState.phase
                    photoValue = "…"
                }
                is PhotoAnalysisState.Done -> {
                    photoDetail = "${photoState.result.groups.size} grupos similares · ${photoState.result.blurryPhotos.size} borrosas"
                    photoValue = formatBytes(photoState.result.reclaimableBytes)
                }
                is PhotoAnalysisState.Error -> { photoDetail = "Error: ${photoState.message}"; photoValue = "—" }
                PhotoAnalysisState.Idle -> { photoDetail = "Concede acceso a fotos para analizar"; photoValue = "—" }
            }
            SummaryRow(Icons.Rounded.PhotoLibrary, "Fotos (IA local)", photoDetail, photoValue) { onNavigate(Routes.PHOTOS) }

            SummaryRow(Icons.Rounded.VideoLibrary, "Videos", "${summary.videoCount} videos", formatBytes(summary.videoBytes)) { onNavigate(Routes.MEDIA) }
            SummaryRow(Icons.Rounded.Storage, "Archivos de más de 50 MB", "${summary.largeCount} archivos", formatBytes(summary.largeBytes)) { onNavigate(Routes.MEDIA) }
            SummaryRow(Icons.Rounded.Description, "Documentos y descargas", "${summary.docCount} archivos", formatBytes(summary.docBytes)) { onNavigate(Routes.MEDIA) }
        }
    }
}

@Composable
private fun SummaryRow(icon: ImageVector, title: String, detail: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReclaimedHistoryCard(entries: List<ReclaimEntry>, total: Long) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Espacio recuperado", fontWeight = FontWeight.SemiBold)
                    Text("Total desde que instalaste la app: ${formatBytes(total)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            formatter.format(Date(from)).take(3) to entries.filter { it.timestamp in from until to }.sumOf { it.bytes }
        }
    }
    val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)

    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val progress by animateFloatAsState(if (started) 1f else 0f, tween(900), label = "bars")
    val barBrush = Brush.verticalGradient(listOf(CyberCyan, CyberCobalt))
    val track = MaterialTheme.colorScheme.surface

    Column {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val slot = size.width / days.size
            val barWidth = slot * 0.5f
            days.forEachIndexed { i, (_, bytes) ->
                val x = i * slot + (slot - barWidth) / 2
                drawRoundRect(track, Offset(x, 0f), Size(barWidth, size.height), CornerRadius(12f, 12f))
                val h = size.height * (bytes.toFloat() / max) * progress
                if (h > 0f) drawRoundRect(barBrush, Offset(x, size.height - h), Size(barWidth, h), CornerRadius(12f, 12f))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (label, _) ->
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PrivacyNote() {
    Text(
        "Todo el análisis (IA incluida) ocurre en tu dispositivo. CyberClean no sube tus fotos ni archivos a ningún servidor.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}


@Composable
private fun DiagnosticsCard(report: String, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("La app se cerró inesperadamente la última vez", fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(report.take(900), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.material3.TextButton(onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("CyberClean diagnóstico", report))
                }) { Text("Copiar") }
                androidx.compose.material3.TextButton(onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, report)
                    context.startActivity(android.content.Intent.createChooser(send, "Compartir diagnóstico")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Compartir") }
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Descartar") }
            }
        }
    }
}
