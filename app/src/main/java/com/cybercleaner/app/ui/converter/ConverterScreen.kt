package com.cybercleaner.app.ui.converter

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.converter.AudioFormat
import com.cybercleaner.app.data.converter.AudioSettings
import com.cybercleaner.app.data.converter.ConversionTask
import com.cybercleaner.app.data.converter.EncodeSpeed
import com.cybercleaner.app.data.converter.AspectPreset
import com.cybercleaner.app.data.converter.FillMode
import com.cybercleaner.app.data.converter.RateMode
import com.cybercleaner.app.data.converter.ImageFormat
import com.cybercleaner.app.data.converter.QualityPreset
import com.cybercleaner.app.data.converter.ResizeMode
import com.cybercleaner.app.data.converter.ResolutionCap
import com.cybercleaner.app.data.converter.SmartGoal
import com.cybercleaner.app.data.converter.TaskState
import com.cybercleaner.app.data.converter.VideoCodec
import com.cybercleaner.app.data.converter.VideoContainer
import com.cybercleaner.app.data.converter.VideoSettings
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.GradientButton
import com.cybercleaner.app.ui.components.SectionTitle
import com.cybercleaner.app.util.formatBytes

@Composable
fun ConverterScreen(onBack: () -> Unit, vm: ConverterViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.refreshKeyState() }
    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() }
    }

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.pick(ui.tab, uris)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        vm.pick(ConverterTab.IMAGE, uris)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.start() }

    fun pickFiles() {
        when (ui.tab) {
            ConverterTab.VIDEO -> docPicker.launch(arrayOf("video/*"))
            ConverterTab.AUDIO -> docPicker.launch(arrayOf("audio/*", "video/*"))
            ConverterTab.IMAGE -> imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    fun startWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.start()
    }

    CyberScaffold(title = "Convertidor de medios", onBack = onBack, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = ui.tab.ordinal, containerColor = Color.Transparent) {
                ConverterTab.entries.forEach { t ->
                    Tab(selected = ui.tab == t, onClick = { vm.selectTab(t) }, text = { Text(t.label, maxLines = 1) })
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { PickerCard(ui, onPick = ::pickFiles, onRemove = { vm.removeInput(ui.tab, it) }) }

                when (ui.tab) {
                    ConverterTab.VIDEO -> videoSection(ui, vm)
                    ConverterTab.AUDIO -> audioSection(ui, vm)
                    ConverterTab.IMAGE -> imageSection(ui, vm)
                }

                item {
                    GradientButton(
                        text = "Convertir ${if (ui.inputs.isEmpty()) "" else "(${ui.inputs.size})"}".trim(),
                        enabled = ui.inputs.isNotEmpty(),
                        onClick = ::startWithPermission,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (tasks.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Cola y resultados", Modifier.weight(1f))
                            TextButton(onClick = vm::cancelAll) { Text("Cancelar") }
                            TextButton(onClick = vm::clearFinished) { Text("Limpiar") }
                        }
                    }
                    items(tasks.reversed(), key = { it.id }) { task -> TaskCard(task, context) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

// ───────────────────────────── Secciones ─────────────────────────────

@Composable
private fun PickerCard(ui: ConverterUiState, onPick: () -> Unit, onRemove: (Uri) -> Unit) {
    Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Movie, null)
                Spacer(Modifier.width(8.dp))
                Text(if (ui.inputs.isEmpty()) "Elegir archivos" else "Cambiar selección")
            }
            ui.inputs.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        if (m.sizeBytes > 0) Text(formatBytes(m.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onRemove(m.uri) }) { Icon(Icons.Rounded.Close, "Quitar") }
                }
            }
            val probe = when (ui.tab) { ConverterTab.VIDEO -> ui.videoProbe; ConverterTab.AUDIO -> ui.audioProbe; else -> null }
            probe?.let {
                Text("Análisis: ${it.summary}${if (it.durationMs > 0) " · ${it.durationMs / 1000} s" else ""}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.videoSection(ui: ConverterUiState, vm: ConverterViewModel) {
    val v = ui.video
    val isGif = v.container == VideoContainer.GIF

    item {
        Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), border = com.cybercleaner.app.ui.theme.NeonBorder) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Objetivo inteligente (sin Internet)", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                ChipRow(SmartGoal.entries.toList(), null, { it.label }) { vm.applyGoal(it) }
                var goalText by remember { mutableStateOf("") }
                if (ui.hasKey) {
                    OutlinedTextField(
                        value = goalText, onValueChange = { goalText = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("O descríbelo (IA): «subir a Telegram, máx 50 MB»") }, singleLine = true,
                    )
                    OutlinedButton(onClick = { vm.suggestWithAi(goalText) }, enabled = !ui.aiBusy && goalText.isNotBlank()) {
                        Icon(Icons.Rounded.AutoAwesome, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (ui.aiBusy) "Consultando…" else "Sugerir ajustes con IA")
                    }
                } else {
                    Text("Añade tu API key en el Asistente IA para describir el objetivo con tus palabras.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }

    item { SettingsCard {
        ChipGroup("Formato de salida", VideoContainer.entries.toList(), v.container, { it.label }) { c -> vm.updateVideo { it.copy(container = c) } }
        if (!isGif) {
            ChipGroup("Códec de video", VideoCodec.entries.toList(), v.codec, { it.label }) { c -> vm.updateVideo { it.copy(codec = c) } }
            if (v.codec != VideoCodec.COPY) {
                ChipGroup("Velocidad de compresión", EncodeSpeed.entries.toList(), v.speed, { it.label }) { s -> vm.updateVideo { it.copy(speed = s) } }
            }
        }
        if (v.codec != VideoCodec.COPY || isGif) {
            ChipGroup("Resolución máxima", ResolutionCap.entries.toList(), v.resolution, { it.label }) { r -> vm.updateVideo { it.copy(resolution = r) } }
            ChipGroup(
                "Fotogramas por segundo (15–120)",
                listOf<Int?>(null) + VideoSettings.FPS_OPTIONS, v.fps,
                { it?.let { f -> "$f fps" } ?: "Los del video" },
            ) { f -> vm.updateVideo { it.copy(fps = f) } }
            v.fps?.let { f ->
                Slider(value = f.toFloat(), onValueChange = { x -> vm.updateVideo { it.copy(fps = x.toInt()) } },
                    valueRange = VideoSettings.MIN_FPS.toFloat()..VideoSettings.MAX_FPS.toFloat())
                Text("Exacto: $f fps. Subir por encima de los fps originales repite fotogramas (no inventa movimiento) y aumenta el peso.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } }

    if (!isGif && v.codec != VideoCodec.COPY) {
        item { SettingsCard {
            ChipGroup("Control de calidad / bitrate", RateMode.entries.toList(), v.rateMode, { it.label }) { m -> vm.updateVideo { it.copy(rateMode = m) } }
            when (v.rateMode) {
                RateMode.QUALITY -> ChipGroup("Calidad (CRF)", QualityPreset.entries.toList(), v.quality, { it.label }) { q -> vm.updateVideo { it.copy(quality = q) } }
                RateMode.BITRATE -> {
                    Text("Bitrate de video: ${v.videoKbps} kbps (${"%.1f".format(v.videoKbps / 1000.0)} Mbps)", fontWeight = FontWeight.Bold)
                    ChipRow(VideoSettings.BITRATE_PRESETS, v.videoKbps, { if (it >= 1000) "${it / 1000} Mbps" else "$it kbps" }) { k -> vm.updateVideo { it.copy(videoKbps = k) } }
                    Slider(value = v.videoKbps.toFloat(), onValueChange = { x -> vm.updateVideo { it.copy(videoKbps = (x / 100).toInt() * 100) } }, valueRange = 300f..50000f)
                    NumberField("Bitrate exacto (kbps)", v.videoKbps, { n -> vm.updateVideo { it.copy(videoKbps = n ?: it.videoKbps) } }, Modifier.fillMaxWidth())
                    Text("Referencia: 1080p ≈ 4–8 Mbps, 4K ≈ 15–35 Mbps. Con H.265 puedes usar cerca de la mitad.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RateMode.TARGET_SIZE -> {
                    Text("${v.targetSizeMb} MB", fontWeight = FontWeight.Bold)
                    Slider(value = v.targetSizeMb.toFloat(), onValueChange = { x -> vm.updateVideo { it.copy(targetSizeMb = x.toInt().coerceAtLeast(1)) } }, valueRange = 2f..500f)
                }
            }
            val estimate = vm.estimateBytes(ui)
            if (estimate != null) {
                Text("Tamaño estimado ≈ ${formatBytes(estimate)}" + (ui.videoProbe?.let { " (original ${formatBytes(it.sizeBytes)})" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        } }
    }

    if (!isGif) {
        item { SettingsCard {
            SwitchRow("Conservar audio", v.keepAudio) { on -> vm.updateVideo { it.copy(keepAudio = on) } }
            if (v.keepAudio && v.codec != VideoCodec.COPY) {
                ChipGroup("Bitrate de audio", listOf(64, 96, 128, 192, 256, 320), v.audioKbps, { "$it kbps" }) { k -> vm.updateVideo { it.copy(audioKbps = k) } }
            }
        } }
    }

    if (ui.videoInputs.size == 1) {
        item { SettingsCard {
            Text("Recortar (segundos)", fontWeight = FontWeight.SemiBold)
            TrimFields(v.trimStartMs, v.trimEndMs) { s, e -> vm.updateVideo { it.copy(trimStartMs = s, trimEndMs = e) } }
        } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.audioSection(ui: ConverterUiState, vm: ConverterViewModel) {
    val a = ui.audio
    item { SettingsCard {
        ChipGroup("Formato de audio", AudioFormat.entries.toList(), a.format, { it.label }) { f -> vm.updateAudio { it.copy(format = f) } }
        if (a.format.lossy) {
            ChipGroup("Bitrate (hasta 320 kbps)", AudioSettings.BITRATES, a.kbps, { "$it kbps" }) { k -> vm.updateAudio { it.copy(kbps = k) } }
            if (a.format == AudioFormat.OPUS && a.kbps > 256) {
                Text("Opus llega como máximo a 256 kbps; se ajustará automáticamente.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ChipGroup("Frecuencia de muestreo", listOf<Int?>(null, 44100, 48000), a.sampleRateHz, { it?.let { hz -> "${hz / 1000.0} kHz" } ?: "Original" }) { r -> vm.updateAudio { it.copy(sampleRateHz = r) } }
        SwitchRow("Mono (archivo más pequeño)", a.mono) { on -> vm.updateAudio { it.copy(mono = on) } }
        SwitchRow("Normalizar volumen", a.normalize) { on -> vm.updateAudio { it.copy(normalize = on) } }
    } }
    if (ui.audioInputs.size == 1) {
        item { SettingsCard {
            Text("Recortar (segundos)", fontWeight = FontWeight.SemiBold)
            TrimFields(a.trimStartMs, a.trimEndMs) { s, e -> vm.updateAudio { it.copy(trimStartMs = s, trimEndMs = e) } }
        } }
    }
    item {
        Text("Funciona con cualquier video o audio: extrae la pista de sonido y la guarda en Música/CyberClean.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.imageSection(ui: ConverterUiState, vm: ConverterViewModel) {
    val s = ui.image

    if (ui.imageInputs.isNotEmpty()) {
        item { SettingsCard {
            Text("Vista previa (primera foto)", fontWeight = FontWeight.SemiBold)
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp), contentAlignment = Alignment.Center) {
                val bmp = ui.imagePreview
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), "Vista previa", Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit)
                }
                if (ui.previewLoading) CircularProgressIndicator()
            }
        } }
    }

    item { SettingsCard {
        ChipGroup("Proporción (vertical ↔ horizontal)", AspectPreset.entries.toList(), s.aspect, { it.label }) { a -> vm.updateImage { it.copy(aspect = a) } }
        if (s.aspect == AspectPreset.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField("Ancho (relación)", s.customW, { v -> vm.updateImage { it.copy(customW = (v ?: it.customW).coerceAtLeast(1)) } }, Modifier.weight(1f))
                NumberField("Alto (relación)", s.customH, { v -> vm.updateImage { it.copy(customH = (v ?: it.customH).coerceAtLeast(1)) } }, Modifier.weight(1f))
            }
        }
        if (s.aspect != AspectPreset.ORIGINAL) {
            ChipGroup("Zonas que sobran", FillMode.entries.toList(), s.fill, { it.label }) { f -> vm.updateImage { it.copy(fill = f) } }
            if (s.fill == FillMode.BLUR) {
                Text("Desenfoque del fondo: ${s.blur} %", fontWeight = FontWeight.Bold)
                Slider(value = s.blur.toFloat(), onValueChange = { x -> vm.updateImage { it.copy(blur = x.toInt()) } }, valueRange = 0f..100f)
                Text("Menos = fondo más nítido · Más = fondo más difuso", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } }

    item { SettingsCard {
        ChipGroup("Tamaño", ResizeMode.entries.toList(), s.resizeMode, { it.label }) { m -> vm.updateImage { it.copy(resizeMode = m) } }
        when (s.resizeMode) {
            ResizeMode.PIXELS -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField("Ancho (px)", s.width, { v -> vm.updateImage { it.copy(width = v ?: it.width) } }, Modifier.weight(1f))
                    NumberField("Alto (px)", s.height, { v -> vm.updateImage { it.copy(height = v ?: it.height) } }, Modifier.weight(1f))
                }
                SwitchRow("Mantener proporción", s.keepAspect) { on -> vm.updateImage { it.copy(keepAspect = on) } }
            }
            ResizeMode.PERCENT -> {
                Text("${s.percent} %", fontWeight = FontWeight.Bold)
                Slider(value = s.percent.toFloat(), onValueChange = { x -> vm.updateImage { it.copy(percent = x.toInt().coerceAtLeast(1)) } }, valueRange = 5f..200f)
            }
            ResizeMode.MAX_SIDE -> {
                ChipRow(listOf(640, 1080, 1280, 1920, 2560, 3840), s.maxSide, { "$it px" }) { v -> vm.updateImage { it.copy(maxSide = v) } }
                NumberField("Lado mayor (px)", s.maxSide, { v -> vm.updateImage { it.copy(maxSide = v ?: it.maxSide) } }, Modifier.fillMaxWidth())
            }
            ResizeMode.ORIGINAL -> Unit
        }
    } }
    item { SettingsCard {
        ChipGroup("Formato", ImageFormat.entries.toList(), s.format, { it.label }) { f -> vm.updateImage { it.copy(format = f) } }
        if (s.format != ImageFormat.PNG) {
            SwitchRow("Tamaño objetivo (KB)", s.targetKb != null) { on -> vm.updateImage { it.copy(targetKb = if (on) 500 else null) } }
            if (s.targetKb != null) {
                NumberField("Máximo en KB", s.targetKb, { v -> vm.updateImage { it.copy(targetKb = v ?: it.targetKb) } }, Modifier.fillMaxWidth())
            } else {
                Text("Calidad ${s.quality} %", fontWeight = FontWeight.Bold)
                Slider(value = s.quality.toFloat(), onValueChange = { x -> vm.updateImage { it.copy(quality = x.toInt()) } }, valueRange = 30f..100f)
            }
        }
        Text("Al guardar se eliminan los metadatos (incluida la ubicación GPS).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

// ───────────────────────────── Tareas ─────────────────────────────

@Composable
private fun TaskCard(task: ConversionTask, context: Context) {
    Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(task.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (task.state) {
                TaskState.QUEUED -> Text("En cola…", style = MaterialTheme.typography.bodySmall)
                TaskState.RUNNING -> {
                    LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(task.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                }
                TaskState.CANCELLED -> Text("Cancelado", style = MaterialTheme.typography.bodySmall)
                TaskState.FAILED -> Text(task.error ?: "Error", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 6)
                TaskState.DONE -> {
                    val r = task.result
                    if (r != null) {
                        val saved = task.inputBytes - r.outputBytes
                        val pct = if (task.inputBytes > 0) (saved * 100 / task.inputBytes) else 0
                        Text(
                            "${formatBytes(task.inputBytes)} → ${formatBytes(r.outputBytes)}" +
                                if (task.inputBytes > 0 && saved > 0) "  (−$pct %)" else "",
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { openFile(context, r.uri, r.mime) }) { Text("Abrir") }
                            OutlinedButton(onClick = { shareFile(context, r.uri, r.mime) }) {
                                Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(6.dp)); Text("Compartir")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareFile(context: Context, uri: Uri, mime: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openFile(context: Context, uri: Uri, mime: String) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(view) }
}

// ───────────────────────────── Piezas reutilizables ─────────────────────────────

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
private fun <T> ChipGroup(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipRow(options, selected, label, onSelect)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: Int?, onChange: (Int?) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(value) { mutableStateOf(value?.toString().orEmpty()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw -> val digits = raw.filter(Char::isDigit).take(5); text = digits; onChange(digits.toIntOrNull()) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun TrimFields(startMs: Long, endMs: Long?, onChange: (Long, Long?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NumberField("Inicio", (startMs / 1000).toInt(), { v -> onChange((v ?: 0) * 1000L, endMs) }, Modifier.weight(1f))
        NumberField("Fin (vacío = final)", endMs?.let { (it / 1000).toInt() }, { v -> onChange(startMs, v?.let { it * 1000L }) }, Modifier.weight(1f))
    }
}
