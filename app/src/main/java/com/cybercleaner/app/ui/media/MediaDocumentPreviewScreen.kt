package com.cybercleaner.app.ui.media

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.data.repository.DocPreview
import com.cybercleaner.app.domain.model.MediaFile
import com.cybercleaner.app.ui.components.ConfirmDialog
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.EmptyState
import com.cybercleaner.app.ui.components.MediaThumbnail
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.components.SelectionBar
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.util.formatAgo
import com.cybercleaner.app.util.formatBytes
import com.cybercleaner.app.util.formatDuration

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

    CyberScaffold(
        title = "Videos y documentos",
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selectedFiles.isNotEmpty()) {
                SelectionBar("Mover ${selectedFiles.size} a la papelera · ${formatBytes(selectedBytes)}", onAction = { confirm = true })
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
            if (!permissions.allFiles && ui.tab != MediaTab.VIDEOS) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    PermissionCard(AppPermission.ALL_FILES, onRequest = { actions.request(AppPermission.ALL_FILES) })
                }
            }

            TabRow(selectedTabIndex = ui.tab.ordinal, containerColor = Color.Transparent) {
                MediaTab.entries.forEach { t ->
                    Tab(selected = ui.tab == t, onClick = { vm.selectTab(t) }, text = { Text(t.label, maxLines = 1) })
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
                            isVideo = file.mimeType.startsWith("video"),
                            onToggle = { vm.toggle(file) },
                            onOpen = { vm.openPreview(file) },
                            onCompress = { compressTarget = file },
                        )
                    }
                }
            }
        }
    }

    // Previsualización integrada
    ui.preview?.let { file ->
        PreviewDialog(
            file = file,
            docPreview = ui.docPreview,
            onDismiss = vm::closePreview,
            onDelete = { vm.deleteOne(file) },
            onCompress = { compressTarget = file },
        )
    }

    // Diálogo de compresión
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
            Card(shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(20.dp)) {
                    ProgressCard("Comprimiendo…", c.file.name, c.progress)
                    TextButton(onClick = { vm.cancelCompression(); compressTarget = null }, modifier = Modifier.align(Alignment.End)) {
                        Text("Cancelar")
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

@Composable
private fun FileRow(
    file: MediaFile,
    checked: Boolean,
    isVideo: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onCompress: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            if (isVideo) {
                Box {
                    MediaThumbnail(file.uri, Modifier.size(width = 96.dp, height = 64.dp))
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.Center), tint = Color.White)
                }
            } else {
                Box(Modifier.size(width = 64.dp, height = 64.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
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
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isVideo) {
                IconButton(onClick = onCompress) { Icon(Icons.Rounded.Compress, "Comprimir", tint = MaterialTheme.colorScheme.secondary) }
            }
        }
    }
}

@Composable
private fun PreviewDialog(
    file: MediaFile,
    docPreview: DocPreview?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onCompress: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Cerrar") }
                    Column(Modifier.weight(1f)) {
                        Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatBytes(file.sizeBytes)} · ${file.relativePath.ifBlank { file.mimeType }}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                    if (file.mimeType.startsWith("video")) {
                        VideoPlayer(file.uri, Modifier.fillMaxSize())
                    } else {
                        when (docPreview) {
                            null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            is DocPreview.Pdf -> PdfViewer(docPreview.uri, Modifier.fillMaxSize())
                            is DocPreview.Text -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                Text(docPreview.content, style = MaterialTheme.typography.bodyMedium)
                                if (docPreview.truncated) Text("… (vista parcial)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            is DocPreview.Listing -> LazyColumn(Modifier.fillMaxSize()) {
                                item { Text(docPreview.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp)) }
                                items(docPreview.entries) { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
                                if (docPreview.truncated) item { Text("… (vista parcial)", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            is DocPreview.Unsupported -> Text(docPreview.message, Modifier.align(Alignment.Center).padding(24.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (file.mimeType.startsWith("video")) {
                        OutlinedButton(onClick = onCompress, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Compress, null); Spacer(Modifier.width(6.dp)); Text("Comprimir")
                        }
                    }
                    OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(6.dp)); Text("A la papelera")
                    }
                }
            }
        }
    }
}
