package com.cybercleaner.app.ui.media

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.ApkDetails
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.data.repository.DocPreview
import com.cybercleaner.app.domain.model.MediaFile
import com.cybercleaner.app.domain.model.PreviewKind
import com.cybercleaner.app.domain.model.previewKind
import com.cybercleaner.app.ui.components.ConfirmDialog
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.EmptyState
import com.cybercleaner.app.ui.components.MediaThumbnail
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.components.SelectionBar
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.ui.theme.HudFont
import com.cybercleaner.app.ui.theme.NeonBorder
import com.cybercleaner.app.ui.theme.NeonCardShape
import com.cybercleaner.app.ui.theme.NeonCyan
import com.cybercleaner.app.ui.theme.NeonDivider
import com.cybercleaner.app.ui.theme.NeonGold
import com.cybercleaner.app.ui.theme.NeonLime
import com.cybercleaner.app.ui.theme.NeonMagenta
import com.cybercleaner.app.ui.theme.NeonViolet
import com.cybercleaner.app.util.formatAgo
import com.cybercleaner.app.util.formatBytes
import com.cybercleaner.app.util.formatDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MediaDocumentPreviewScreen(onBack: () -> Unit, vm: MediaViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val compress by vm.compress.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val actions = rememberPermissionActions(onChanged = vm::refreshPermissions)
    OnResumeEffect { vm.refreshPermissions() }
    LaunchedEffect(Unit) { vm.load() }

    val snackbar = remember { SnackbarHostState() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onRemovalResult(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                is MediaEvent.Confirm -> launcher.launch(IntentSenderRequest.Builder(e.sender).build())
                is MediaEvent.Message -> snackbar.showSnackbar(e.text)
            }
        }
    }

    var confirm by remember { mutableStateOf(false) }
    var compressTarget by remember { mutableStateOf<MediaFile?>(null) }
    val selectedFiles = ui.current.filter { it.key in ui.selected }
    val selectedBytes = selectedFiles.sumOf { it.sizeBytes }
    val needsAllFiles = ui.tab == MediaTab.DOCUMENTS || ui.tab == MediaTab.LARGE

    CyberScaffold(
        title = "Videos y archivos",
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selectedFiles.isNotEmpty()) {
                SelectionBar("A la papelera ${selectedFiles.size} · ${formatBytes(selectedBytes)}", onAction = { confirm = true })
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!permissions.media && !permissions.allFiles) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PermissionCard(AppPermission.MEDIA, onRequest = { actions.request(AppPermission.MEDIA) })
                    PermissionCard(AppPermission.ALL_FILES, onRequest = { actions.request(AppPermission.ALL_FILES) })
                }
                return@Column
            }
            if (!permissions.allFiles && needsAllFiles) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    PermissionCard(AppPermission.ALL_FILES, onRequest = { actions.request(AppPermission.ALL_FILES) })
                }
            }

            ScrollableTabRow(selectedTabIndex = ui.tab.ordinal, containerColor = Color.Transparent, edgePadding = 8.dp) {
                MediaTab.entries.forEach { t ->
                    Tab(selected = ui.tab == t, onClick = { vm.selectTab(t) }, text = { Text(t.label.uppercase(), maxLines = 1, fontFamily = HudFont) })
                }
            }

            when {
                ui.loading && ui.current.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                ui.current.isEmpty() -> EmptyState("No hay archivos para mostrar en esta categoría.")
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(ui.current, key = { it.key }) { file ->
                        FileRow(
                            file = file,
                            checked = file.key in ui.selected,
                            onToggle = { vm.toggle(file) },
                            onOpen = { vm.openPreview(file) },
                            onCompress = { compressTarget = file },
                        )
                    }
                }
            }
        }
    }

    ui.preview?.let { file ->
        PreviewDialog(
            file = file,
            docPreview = ui.docPreview,
            onDismiss = vm::closePreview,
            onDelete = { vm.deleteOne(file) },
            onCompress = { compressTarget = file },
        )
    }

    compressTarget?.let { file ->
        if (compress is CompressState.Idle) {
            ConfirmDialog(
                title = "Comprimir video",
                text = "Se creará una copia en Películas/CyberClean con menor bitrate (H.264)" +
                    (if (file.sizeBytes > 0) " a partir de ${formatBytes(file.sizeBytes)}" else "") +
                    " y, si supera 720p, se reducirá la resolución. El original no se borra hasta que tú lo decidas.",
                confirmLabel = "Comprimir",
                onConfirm = { vm.compressVideo(file) },
                onDismiss = { compressTarget = null },
            )
        }
    }
    when (val c = compress) {
        is CompressState.Running -> Dialog(onDismissRequest = {}) {
            Card(shape = NeonCardShape, border = NeonBorder) {
                Column(Modifier.padding(20.dp)) {
                    ProgressCard("Comprimiendo…", c.file.name, c.progress)
                    TextButton(onClick = { vm.cancelCompression(); compressTarget = null }, modifier = Modifier.align(Alignment.End)) {
                        Text("CANCELAR", fontFamily = HudFont)
                    }
                }
            }
        }
        is CompressState.Done -> ConfirmDialog(
            title = "Compresión terminada",
            text = "De ${formatBytes(c.original.sizeBytes)} a ${formatBytes(c.newBytes)} " +
                "(ahorras ${formatBytes(c.original.sizeBytes - c.newBytes)}). ¿Mover el original a la papelera?",
            confirmLabel = "Borrar original",
            onConfirm = { vm.deleteOne(c.original); vm.dismissCompression(); compressTarget = null },
            onDismiss = { vm.dismissCompression(); compressTarget = null },
        )
        is CompressState.Failed -> ConfirmDialog(
            title = "No se pudo comprimir",
            text = c.message,
            confirmLabel = "Aceptar",
            onConfirm = { vm.dismissCompression(); compressTarget = null },
            onDismiss = { vm.dismissCompression(); compressTarget = null },
        )
        CompressState.Idle -> Unit
    }

    if (confirm) {
        ConfirmDialog(
            title = "¿Mover ${selectedFiles.size} archivos a la papelera?",
            text = "Android pedirá confirmación y los guardará en la papelera del sistema por unos 30 días.",
            confirmLabel = "Continuar",
            onConfirm = { confirm = false; vm.deleteSelected() },
            onDismiss = { confirm = false },
        )
    }
}

private fun iconFor(kind: PreviewKind): ImageVector = when (kind) {
    PreviewKind.IMAGE -> Icons.Rounded.Image
    PreviewKind.VIDEO -> Icons.Rounded.VideoLibrary
    PreviewKind.AUDIO -> Icons.Rounded.AudioFile
    PreviewKind.PDF -> Icons.Rounded.PictureAsPdf
    PreviewKind.APK -> Icons.Rounded.Android
    PreviewKind.ARCHIVE -> Icons.Rounded.Archive
    PreviewKind.OFFICE, PreviewKind.TEXT -> Icons.Rounded.Description
    PreviewKind.OTHER -> Icons.Rounded.InsertDriveFile
}

private fun accentFor(kind: PreviewKind): Color = when (kind) {
    PreviewKind.IMAGE -> NeonMagenta
    PreviewKind.VIDEO -> NeonViolet
    PreviewKind.AUDIO -> NeonCyan
    PreviewKind.PDF -> Color(0xFFFF3D71)
    PreviewKind.APK -> NeonLime
    PreviewKind.ARCHIVE -> NeonGold
    else -> NeonCyan
}

@Composable
private fun FileRow(
    file: MediaFile,
    checked: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onCompress: () -> Unit,
) {
    val kind = file.previewKind
    val accent = accentFor(kind)
    Card(
        shape = NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = NeonBorder,
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            when (kind) {
                PreviewKind.VIDEO, PreviewKind.IMAGE, PreviewKind.AUDIO -> Box {
                    MediaThumbnail(file.uri, Modifier.size(width = 84.dp, height = 60.dp), fallbackIcon = iconFor(kind))
                    if (kind == PreviewKind.VIDEO) Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.Center), tint = Color.White)
                }
                else -> Box(Modifier.size(width = 60.dp, height = 60.dp), contentAlignment = Alignment.Center) {
                    Icon(iconFor(kind), null, tint = accent, modifier = Modifier.size(36.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append(formatBytes(file.sizeBytes))
                        if (file.durationMs > 0) append(" · ${formatDuration(file.durationMs)}")
                        append(" · ${formatAgo(file.dateModifiedSec * 1000)}")
                    },
                    style = MaterialTheme.typography.labelSmall, color = accent,
                )
                if (file.relativePath.isNotBlank()) {
                    Text(file.relativePath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (kind == PreviewKind.VIDEO) {
                IconButton(onClick = onCompress) { Icon(Icons.Rounded.Compress, "Comprimir", tint = NeonCyan) }
            }
        }
    }
}

// ───────────────────────── Previsualización ─────────────────────────

private fun openExternally(context: Context, file: MediaFile) {
    val mime = file.mimeType.ifBlank { "*/*" }
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(file.uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(view) }
}

@Composable
private fun PreviewDialog(
    file: MediaFile,
    docPreview: DocPreview?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onCompress: () -> Unit,
) {
    val context = LocalContext.current
    var playerError by remember(file.key) { mutableStateOf<String?>(null) }
    val kind = file.previewKind
    val date = remember(file.key) { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(file.dateModifiedSec * 1000)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Cerrar", tint = NeonCyan) }
                    Column(Modifier.weight(1f)) {
                        Text(file.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatBytes(file.sizeBytes)} · $date · ${file.mimeType.ifBlank { kind.name }}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            file.path ?: (file.relativePath + file.name),
                            style = MaterialTheme.typography.labelSmall, color = accentFor(kind),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                NeonDivider()
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    val error = playerError
                    if (error != null) {
                        Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Este formato no se puede reproducir dentro de la app.", textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = { openExternally(context, file) }) { Text("ABRIR CON OTRA APP", fontFamily = HudFont) }
                        }
                    } else when (docPreview) {
                        null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        is DocPreview.Image -> ZoomableImage(docPreview.uri, Modifier.fillMaxSize(), onFailed = { playerError = "No se pudo decodificar la imagen" })
                        is DocPreview.Video -> VideoPlayer(docPreview.uri, Modifier.fillMaxSize(), onError = { playerError = it })
                        is DocPreview.Audio -> AudioPanel(docPreview, onError = { playerError = it })
                        is DocPreview.Pdf -> PdfViewer(docPreview.uri, Modifier.fillMaxSize())
                        is DocPreview.Text -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text(docPreview.content, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = HudFont))
                            if (docPreview.truncated) Text("… (vista parcial)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        is DocPreview.Listing -> LazyColumn(Modifier.fillMaxSize()) {
                            item { Text(docPreview.title.uppercase(), style = MaterialTheme.typography.titleMedium, color = NeonGold, modifier = Modifier.padding(bottom = 8.dp)) }
                            items(docPreview.entries) { Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 2.dp)) }
                            if (docPreview.truncated) item { Text("… (lista parcial)", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        is DocPreview.Apk -> ApkPanel(docPreview.details)
                        is DocPreview.Hex -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text("TIPO DETECTADO: ${docPreview.typeLabel}", style = MaterialTheme.typography.titleMedium, color = NeonGold)
                            Spacer(Modifier.height(8.dp))
                            Text("Primeros bytes del archivo:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(docPreview.dump, style = MaterialTheme.typography.labelSmall.copy(fontFamily = HudFont), color = NeonLime)
                        }
                        is DocPreview.Unsupported -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(docPreview.message, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = { openExternally(context, file) }) { Text("ABRIR CON OTRA APP", fontFamily = HudFont) }
                        }
                    }
                }
                NeonDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openExternally(context, file) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.OpenInNew, null); Spacer(Modifier.width(4.dp)); Text("ABRIR", fontFamily = HudFont)
                    }
                    if (kind == PreviewKind.VIDEO) {
                        OutlinedButton(onClick = onCompress, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Compress, null); Spacer(Modifier.width(4.dp)); Text("COMPRIMIR", fontFamily = HudFont)
                        }
                    }
                    OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Delete, null, tint = NeonMagenta); Spacer(Modifier.width(4.dp)); Text("PAPELERA", fontFamily = HudFont, color = NeonMagenta)
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioPanel(preview: DocPreview.Audio, onError: (String) -> Unit) {
    val d = preview.details
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (d.art != null) {
                    Image(d.art.asImageBitmap(), null, Modifier.size(200.dp).clip(NeonCardShape), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.AudioFile, null, Modifier.size(120.dp), tint = NeonMagenta)
                }
                Text(d.title ?: "(sin título)", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                val line = listOfNotNull(d.artist, d.album).joinToString(" · ")
                if (line.isNotBlank()) Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    buildString {
                        if (d.durationMs > 0) append(formatDuration(d.durationMs))
                        if (d.bitrateKbps > 0) append("  ·  ${d.bitrateKbps} kbps")
                    },
                    style = MaterialTheme.typography.labelMedium, color = NeonCyan,
                )
            }
        }
        VideoPlayer(preview.uri, Modifier.fillMaxWidth().height(150.dp), audioOnly = true, onError = onError)
    }
}

private val SENSITIVE_PERMISSIONS = setOf(
    "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECORD_AUDIO", "CAMERA", "ACCESS_FINE_LOCATION", "READ_CONTACTS",
    "READ_CALL_LOG", "SYSTEM_ALERT_WINDOW", "BIND_ACCESSIBILITY_SERVICE", "REQUEST_INSTALL_PACKAGES",
    "MANAGE_EXTERNAL_STORAGE", "BIND_DEVICE_ADMIN", "READ_PHONE_STATE", "QUERY_ALL_PACKAGES",
)

@Composable
private fun ApkPanel(d: ApkDetails) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (d.icon != null) Image(d.icon.asImageBitmap(), null, Modifier.size(64.dp).clip(NeonCardShape))
                else Icon(Icons.Rounded.Android, null, Modifier.size(64.dp), tint = NeonLime)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(d.label, style = MaterialTheme.typography.titleLarge)
                    Text(d.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Text("Versión ${d.versionName} (${d.versionCode})", fontWeight = FontWeight.SemiBold) }
        item { Text("Android mínimo (API) ${d.minSdk} · objetivo ${d.targetSdk}", style = MaterialTheme.typography.labelMedium) }
        item {
            val installed = d.installedVersion
            Text(
                if (installed == null) "No está instalada en este teléfono" else "Ya instalada (versión $installed): este APK es un instalador que probablemente sobra",
                color = if (installed == null) NeonGold else NeonLime, style = MaterialTheme.typography.labelMedium,
            )
        }
        item { Text("PERMISOS QUE PIDE (${d.permissions.size})", style = MaterialTheme.typography.titleMedium, color = NeonCyan, modifier = Modifier.padding(top = 8.dp)) }
        items(d.permissions) { p ->
            Text(
                (if (p in SENSITIVE_PERMISSIONS) "⚠ " else "• ") + p,
                style = MaterialTheme.typography.labelSmall,
                color = if (p in SENSITIVE_PERMISSIONS) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
