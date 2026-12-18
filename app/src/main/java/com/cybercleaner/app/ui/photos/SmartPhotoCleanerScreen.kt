package com.cybercleaner.app.ui.photos

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.domain.model.PhotoAnalysisResult
import com.cybercleaner.app.domain.model.PhotoAnalysisState
import com.cybercleaner.app.domain.model.PhotoItem
import com.cybercleaner.app.domain.model.SimilarGroup
import com.cybercleaner.app.ui.components.ConfirmDialog
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.EmptyState
import com.cybercleaner.app.ui.components.GradientButton
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.components.SelectionBar
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.ui.theme.CyberGold
import com.cybercleaner.app.util.formatBytes

@Composable
fun SmartPhotoCleanerScreen(onBack: () -> Unit, vm: SmartPhotoCleanerViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    val albumsLoading by vm.albumsLoading.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val includeSub by vm.includeSubfolders.collectAsStateWithLifecycle()
    LaunchedEffect(permissions.media) { vm.loadAlbums() }
    val actions = rememberPermissionActions(onChanged = vm::refreshPermissions)
    OnResumeEffect { vm.refreshPermissions() }

    val snackbar = remember { SnackbarHostState() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onRemovalResult(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is PhotoEvent.Confirm -> launcher.launch(IntentSenderRequest.Builder(event.sender).build())
                is PhotoEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }

    var confirm by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<PhotoItem?>(null) }

    val result = (state as? PhotoAnalysisState.Done)?.result
    val selectedPhotos = result?.let { r -> (r.groups.flatMap { it.photos } + r.blurryPhotos).distinctBy { it.id }.filter { it.id in selected } }.orEmpty()
    val selectedBytes = selectedPhotos.sumOf { it.sizeBytes }

    CyberScaffold(
        title = "Galería inteligente",
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selectedPhotos.isNotEmpty()) {
                SelectionBar("Mover ${selectedPhotos.size} fotos a la papelera · ${formatBytes(selectedBytes)}", onAction = { confirm = true })
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                !permissions.media -> Column(Modifier.padding(20.dp)) {
                    PermissionCard(AppPermission.MEDIA, onRequest = { actions.request(AppPermission.MEDIA) })
                }

                state is PhotoAnalysisState.Running -> {
                    val s = state as PhotoAnalysisState.Running
                    Column(Modifier.padding(20.dp)) {
                        ProgressCard(
                            title = "Analizando tu galería",
                            detail = if (s.total > 0) "${s.phase} · ${s.done} de ${s.total}" else s.phase,
                            progress = if (s.total > 0) s.done.toFloat() / s.total else null,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Se ejecuta en segundo plano con WorkManager y todo ocurre en tu teléfono.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                result != null -> PhotoResults(
                    result = result,
                    tab = tab,
                    selected = selected,
                    onTab = vm::selectTab,
                    onToggle = vm::toggle,
                    onPreview = { preview = it },
                    onSelectAll = vm::selectAll,
                    onClear = vm::clearSelection,
                    onRescan = vm::changeFolder,
                )

                else -> FolderPicker(
                    errorMessage = (state as? PhotoAnalysisState.Error)?.message,
                    albums = albums,
                    loading = albumsLoading,
                    selected = folders,
                    includeSub = includeSub,
                    onToggle = vm::toggleFolder,
                    onClear = vm::clearFolders,
                    onIncludeSub = vm::setIncludeSubfolders,
                    onStart = vm::startAnalysis,
                )
            }
        }
    }

    if (confirm) {
        ConfirmDialog(
            title = "¿Mover ${selectedPhotos.size} fotos a la papelera?",
            text = "Android te pedirá confirmación. Las fotos irán a la papelera del sistema y podrás restaurarlas desde tu galería durante unos 30 días. Las mejores tomas están protegidas.",
            confirmLabel = "Continuar",
            onConfirm = { confirm = false; vm.deleteSelected() },
            onDismiss = { confirm = false },
        )
    }

    preview?.let { photo -> PhotoPreviewDialog(photo, onDismiss = { preview = null }) }
}

@Composable
private fun PhotoResults(
    result: PhotoAnalysisResult,
    tab: PhotoTab,
    selected: Set<Long>,
    onTab: (PhotoTab) -> Unit,
    onToggle: (Long) -> Unit,
    onPreview: (PhotoItem) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onRescan: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatBytes(result.reclaimableBytes), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("recuperables · ${result.analyzedCount} fotos analizadas" + (if (result.skippedCount > 0) " · ${result.skippedCount} omitidas por dañar el análisis" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onRescan) { Text("Cambiar carpeta") }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = onSelectAll) { Text("Preseleccionar") }
            TextButton(onClick = onClear) { Text("Ninguna") }
        }
        TabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent) {
            PhotoTab.entries.forEach { t ->
                val count = if (t == PhotoTab.SIMILAR) result.groups.size else result.blurryPhotos.size
                Tab(selected = tab == t, onClick = { onTab(t) }, text = { Text("${t.label} ($count)") })
            }
        }
        when (tab) {
            PhotoTab.SIMILAR -> {
                if (result.groups.isEmpty()) EmptyState("No se encontraron fotos similares o duplicadas.")
                else LazyColumn(
                    contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(result.groups, key = { it.id }) { group ->
                        GroupCard(group, selected, onToggle, onPreview)
                    }
                }
            }
            PhotoTab.BLURRY -> {
                if (result.blurryPhotos.isEmpty()) EmptyState("No hay fotos de mala calidad fuera de los grupos.")
                else LazyColumn(
                    contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(result.blurryPhotos.chunked(3), key = { row -> row.first().id }) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { photo ->
                                Box(Modifier.weight(1f)) {
                                    PhotoTile(photo, isBest = false, checked = photo.id in selected,
                                        onToggle = { onToggle(photo.id) }, onPreview = { onPreview(photo) }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCard(group: SimilarGroup, selected: Set<Long>, onToggle: (Long) -> Unit, onPreview: (PhotoItem) -> Unit) {
    Card(
        shape = com.cybercleaner.app.ui.theme.NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("${group.kind.label} · ${group.photos.size} fotos", fontWeight = FontWeight.SemiBold)
            if (group.reason.isNotBlank()) Text(group.reason, style = MaterialTheme.typography.bodySmall, color = CyberGold)
            Text("Recuperable: ${formatBytes(group.removable.sumOf { it.sizeBytes })}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(group.photos, key = { it.id }) { photo ->
                    val isBest = photo.id == group.bestPhotoId
                    PhotoTile(photo, isBest, checked = photo.id in selected,
                        onToggle = { onToggle(photo.id) }, onPreview = { onPreview(photo) }, modifier = Modifier.width(150.dp),
                        note = if (isBest) null else group.notes[photo.id])
                }
            }
        }
    }
}

@Composable
private fun PhotoTile(
    photo: PhotoItem,
    isBest: Boolean,
    checked: Boolean,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onPreview)) {
            AsyncImage(
                model = photo.uri, contentDescription = photo.name,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            if (isBest) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(50))
                        .background(CyberGold).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), tint = Color(0xFF3A2A00))
                    Spacer(Modifier.width(3.dp))
                    Text("Mejor Foto", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF3A2A00))
                }
                Icon(Icons.Rounded.Lock, "Protegida", Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp), tint = Color.White)
            } else {
                Checkbox(checked = checked, onCheckedChange = { onToggle() }, modifier = Modifier.align(Alignment.TopEnd))
            }
            if (photo.isBlurry) {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(50))
                        .background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.BlurOn, null, Modifier.size(12.dp), tint = Color.White)
                    Spacer(Modifier.width(3.dp))
                    Text(photo.lowQualityReason ?: "Borrosa", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        Text("Nitidez ${(photo.sharpnessScore * 100).toInt()}% · ${formatBytes(photo.sizeBytes)}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp))
        if (note != null) {
            Text(note, style = MaterialTheme.typography.labelSmall,
                color = if (note.startsWith("Muy parecida") || note.startsWith("Favorita")) CyberGold else MaterialTheme.colorScheme.primary,
                maxLines = 3)
        }
    }
}

@Composable
private fun PhotoPreviewDialog(photo: PhotoItem, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape) {
            Column(Modifier.padding(12.dp)) {
                AsyncImage(
                    model = photo.uri, contentDescription = photo.name,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(380.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(photo.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${photo.width}×${photo.height} · ${formatBytes(photo.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                Text("Nitidez ${(photo.sharpnessScore * 100).toInt()}% · Iluminación ${(photo.exposureScore * 100).toInt()}% · Encuadre ${(photo.compositionScore * 100).toInt()}%" +
                    (photo.faceScore?.let { " · Rostros ${(it * 100).toInt()}%" } ?: "") +
                    " · Puntuación global ${(photo.qualityScore * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (photo.issues.isNotEmpty()) {
                    Text("Problemas detectados: " + photo.issues.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    Text("Sin problemas detectados", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                if (photo.favorite) Text("⭐ Marcada como favorita", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Cerrar") }
            }
        }
    }
}


@Composable
private fun FolderPicker(
    errorMessage: String?,
    albums: List<com.cybercleaner.app.domain.model.PhotoAlbum>,
    loading: Boolean,
    selected: Set<String>,
    includeSub: Boolean,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onIncludeSub: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val chosenPhotos = albums.filter { it.path in selected }.sumOf { it.count }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (errorMessage != null) {
            item { Text("No se pudo completar el análisis: $errorMessage", color = MaterialTheme.colorScheme.error) }
        }
        item {
            Text(
                "Elige qué carpetas analizar. Sin elegir ninguna se analiza toda la galería (más lento). Detecta fotos borrosas, duplicados y ráfagas, y escoge la mejor toma; todo en tu teléfono.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            GradientButton(
                text = when {
                    selected.isEmpty() -> "Analizar toda la galería"
                    else -> "Analizar ${selected.size} carpeta(s) · $chosenPhotos fotos"
                },
                onClick = onStart, icon = Icons.Rounded.AutoAwesome, modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Incluir subcarpetas", Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = includeSub, onCheckedChange = onIncludeSub)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Carpetas (${albums.size})", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (selected.isNotEmpty()) TextButton(onClick = onClear) { Text("Quitar selección") }
            }
        }
        if (loading && albums.isEmpty()) {
            item { androidx.compose.material3.CircularProgressIndicator(Modifier.padding(16.dp)) }
        } else if (albums.isEmpty()) {
            item { EmptyState("No se encontraron carpetas con fotos.") }
        }
        items(albums, key = { it.path }) { album ->
            val checked = album.path in selected
            Card(
                onClick = { onToggle(album.path) },
                shape = com.cybercleaner.app.ui.theme.NeonCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ),
            ) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(album.path) })
                    AsyncImage(
                        model = album.coverUri, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(album.name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text("${album.count} fotos", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
