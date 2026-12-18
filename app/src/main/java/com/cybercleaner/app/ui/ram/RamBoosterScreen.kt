package com.cybercleaner.app.ui.ram

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.service.CacheCleanCoordinator
import com.cybercleaner.app.ui.components.CircularGauge
import com.cybercleaner.app.ui.components.ConfirmDialog
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.components.EmptyState
import com.cybercleaner.app.ui.components.GradientButton
import com.cybercleaner.app.ui.components.ProgressCard
import com.cybercleaner.app.ui.permissions.OnResumeEffect
import com.cybercleaner.app.ui.permissions.PermissionCard
import com.cybercleaner.app.ui.permissions.rememberPermissionActions
import com.cybercleaner.app.util.formatAgo
import com.cybercleaner.app.util.formatBytes

private val TABS = listOf("Memoria", "Caché de apps", "Desinstalar")

@Composable
fun RamBoosterScreen(onBack: () -> Unit, vm: RamBoosterViewModel = hiltViewModel()) {
    val ram by vm.ram.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val assistant by vm.cacheAssistant.collectAsStateWithLifecycle()
    val currentUninstall by vm.currentUninstall.collectAsStateWithLifecycle()

    val actions = rememberPermissionActions(onChanged = vm::refreshPermissions)
    OnResumeEffect { vm.refreshPermissions() }

    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() }
    }

    // Desinstalación en cadena: se lanza un diálogo del sistema por app
    val uninstallLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onUninstallFinished()
    }
    LaunchedEffect(currentUninstall) {
        currentUninstall?.let { pkg ->
            uninstallLauncher.launch(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        }
    }

    var tab by remember { mutableIntStateOf(0) }
    var confirmUninstall by remember { mutableStateOf(false) }

    CyberScaffold(title = "RAM y apps", onBack = onBack, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                TABS.forEachIndexed { i, title -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, maxLines = 1) }) }
            }

            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Gauge de RAM siempre visible en la primera pestaña
                if (tab == 0) {
                    item {
                        val r = ram
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            CircularGauge(
                                fraction = r?.usedFraction ?: 0f,
                                title = "En uso",
                                valueLabel = "${((r?.usedFraction ?: 0f) * 100).toInt()}%",
                                caption = if (r != null) "${formatBytes(r.usedBytes)} de ${formatBytes(r.totalBytes)} · libres ${formatBytes(r.availableBytes)}" else "Calculando…",
                                diameter = 160.dp,
                            )
                        }
                    }
                }

                if (!permissions.usageStats) {
                    item { PermissionCard(AppPermission.USAGE, onRequest = { actions.request(AppPermission.USAGE) }) }
                } else when (tab) {
                    0 -> memoryTab(ui, vm, ui.boosting)
                    1 -> cacheTab(ui, vm, assistant, context)
                    else -> uninstallTab(ui, vm) { confirmUninstall = true }
                }
            }
        }
    }

    if (confirmUninstall) {
        ConfirmDialog(
            title = "¿Desinstalar ${ui.unusedSelected.size} apps?",
            text = "Android mostrará una confirmación por cada app, una detrás de otra. Puedes cancelar cualquiera.",
            confirmLabel = "Empezar",
            onConfirm = { confirmUninstall = false; vm.startUninstall() },
            onDismiss = { confirmUninstall = false },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.memoryTab(ui: RamUiState, vm: RamBoosterViewModel, boosting: Boolean) {
    item {
        Text(
            "Apps abiertas en las últimas 24 h. Android no permite ver la RAM exacta de otras apps; la mejora se mide comparando la memoria libre antes y después.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    item {
        GradientButton(
            text = if (boosting) "Liberando…" else "Liberar RAM (${ui.backgroundSelected.size})",
            icon = Icons.Rounded.Speed,
            enabled = !boosting && ui.backgroundSelected.isNotEmpty(),
            onClick = vm::boost,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (ui.loadingApps) item { ProgressCard("Buscando apps", "Leyendo historial de uso…", null) }
    else if (ui.background.isEmpty()) item { EmptyState("No hay apps recientes en segundo plano.") }
    items(ui.background, key = { it.packageName }) { app ->
        AppRow(
            title = app.label, subtitle = "Último uso: ${formatAgo(app.lastUsedMs)}", trailing = null,
            checked = app.packageName in ui.backgroundSelected, onToggle = { vm.toggleBackground(app.packageName) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.cacheTab(
    ui: RamUiState, vm: RamBoosterViewModel, assistant: CacheCleanCoordinator.State, context: android.content.Context,
) {
    item {
        Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), border = com.cybercleaner.app.ui.theme.NeonBorder) {
            Column(Modifier.padding(16.dp)) {
                Text("Asistente de caché", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Android prohíbe borrar la caché de otras apps sin root. El asistente (opcional) usa un servicio de accesibilidad que abre los ajustes de cada app elegida y pulsa Almacenamiento → Borrar caché por ti. Solo actúa mientras lo ejecutas y no lee tu contenido.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.height(10.dp))
                if (!ui.accessibilityEnabled) {
                    OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                        Text("Activar en Accesibilidad")
                    }
                } else {
                    Text("Asistente activado ✓", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
    if (assistant.running) {
        item {
            ProgressCard(
                "Limpiando caché…", "${assistant.processed} de ${assistant.total}" + (assistant.currentPackage?.let { " · $it" } ?: ""),
                if (assistant.total > 0) assistant.processed.toFloat() / assistant.total else null,
            )
        }
    } else {
        item {
            GradientButton(
                text = "Iniciar asistente (${ui.cacheSelected.size})",
                enabled = ui.cacheSelected.isNotEmpty(),
                onClick = vm::startCacheAssistant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (ui.heavyCache.isEmpty()) item { EmptyState(if (ui.loadingApps) "Calculando caché…" else "Ninguna app tiene caché significativa.") }
    items(ui.heavyCache, key = { it.packageName }) { app ->
        AppRow(
            title = app.label, subtitle = "Caché ${formatBytes(app.cacheBytes)} · App ${formatBytes(app.sizeBytes)}",
            trailing = { IconButton(onClick = { vm.openAppDetails(app.packageName) }) { Icon(Icons.Rounded.Settings, "Abrir ajustes de la app") } },
            checked = app.packageName in ui.cacheSelected, onToggle = { vm.toggleCache(app.packageName) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.uninstallTab(ui: RamUiState, vm: RamBoosterViewModel, onUninstall: () -> Unit) {
    item {
        Text("Apps sin abrir en los últimos 30 días, ordenadas por tamaño.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    item {
        GradientButton(
            text = "Desinstalar seleccionadas (${ui.unusedSelected.size})",
            icon = Icons.Rounded.Delete,
            enabled = ui.unusedSelected.isNotEmpty(),
            onClick = onUninstall,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (ui.unused.isEmpty()) item { EmptyState(if (ui.loadingApps) "Buscando apps…" else "No hay apps sin usar.") }
    items(ui.unused, key = { it.packageName }) { app ->
        AppRow(
            title = app.label, subtitle = "${formatBytes(app.sizeBytes)} · ${formatAgo(app.lastUsedMs)}", trailing = null,
            checked = app.packageName in ui.unusedSelected, onToggle = { vm.toggleUnused(app.packageName) },
        )
    }
}

@Composable
private fun AppRow(title: String, subtitle: String, trailing: (@Composable () -> Unit)?, checked: Boolean, onToggle: () -> Unit) {
    Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(4.dp))
            trailing?.invoke()
        }
    }
}
