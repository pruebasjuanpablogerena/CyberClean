package com.cybercleaner.app.ui.deepclean

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.domain.model.JunkCategory
import com.cybercleaner.app.domain.model.JunkItem
import com.cybercleaner.app.ui.components.ConfirmDialog
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.EmptyState
import com.cybercleaner.app.ui.components.GradientButton
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.components.SelectionBar
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.util.formatBytes

@Composable
fun DeepCleanScreen(onBack: () -> Unit, vm: DeepCleanViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val actions = rememberPermissionActions(onChanged = vm::refreshPermissions)
    OnResumeEffect { vm.refreshPermissions() }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            vm.dismissMessage()
        }
    }
    var confirm by remember { mutableStateOf(false) }

    val result = ui.result
    val selectedItems = result?.items?.filter { it.category in ui.selected }.orEmpty()
    val selectedBytes = selectedItems.sumOf { it.sizeBytes }

    CyberScaffold(
        title = "Limpieza profunda",
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        actions = {
            if (permissions.allFiles) {
                IconButton(onClick = vm::scan, enabled = !ui.scanning) { Icon(Icons.Rounded.Refresh, "Volver a escanear") }
            }
        },
        bottomBar = {
            if (selectedItems.isNotEmpty() && !ui.cleaning) {
                SelectionBar("Limpiar ${formatBytes(selectedBytes)}", onAction = { confirm = true })
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!permissions.allFiles) {
                item { PermissionCard(AppPermission.ALL_FILES, onRequest = { actions.request(AppPermission.ALL_FILES) }) }
            } else if (result == null && !ui.scanning) {
                item {
                    Text(
                        "Busca archivos temporales, registros, miniaturas huérfanas, APKs ya instalados, estados de WhatsApp en caché y carpetas vacías.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item { GradientButton("Escanear ahora", onClick = vm::scan, modifier = Modifier.fillMaxWidth()) }
            }

            if (ui.scanning) item { ProgressCard("Escaneando almacenamiento", "Esto puede tardar unos segundos…", null) }
            if (ui.cleaning) item { ProgressCard("Limpiando", "Eliminando archivos seleccionados…", null) }

            if (result != null) {
                if (result.items.isEmpty()) {
                    item { EmptyState("¡Todo limpio! No se encontró basura recuperable.") }
                } else {
                    items(JunkCategory.entries.filter { result.byCategory.containsKey(it) }, key = { it.name }) { category ->
                        val categoryItems = result.byCategory.getValue(category)
                        CategoryCard(
                            category = category,
                            items = categoryItems,
                            checked = category in ui.selected,
                            onToggle = { vm.toggle(category) },
                        )
                    }
                }
            }

            item {
                OutlinedButton(onClick = vm::clearOwnCache, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.DeleteSweep, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Limpiar caché de CyberClean")
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    if (confirm) {
        ConfirmDialog(
            title = "¿Eliminar ${selectedItems.size} elementos?",
            text = "Se liberarán ${formatBytes(selectedBytes)}. Son archivos temporales, de caché o instaladores; no se mueven a la papelera.",
            confirmLabel = "Eliminar",
            onConfirm = { confirm = false; vm.clean() },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun CategoryCard(category: JunkCategory, items: List<JunkItem>, checked: Boolean, onToggle: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        shape = com.cybercleaner.app.ui.theme.NeonCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = { onToggle() })
                Column(Modifier.weight(1f)) {
                    Text(category.label, fontWeight = FontWeight.SemiBold)
                    Text("${items.size} elementos · ${category.description}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(formatBytes(items.sumOf { it.sizeBytes }), fontWeight = FontWeight.Bold)
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(top = 8.dp)) {
                    items.sortedByDescending { it.sizeBytes }.take(15).forEach { item ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(item.path.substringAfter("/storage/emulated/0/"), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            Text(formatBytes(item.sizeBytes), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (items.size > 15) {
                        Text("… y ${items.size - 15} más", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
