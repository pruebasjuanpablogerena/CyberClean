package com.cybercleaner.app.ui.assistant

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.ai.ClaudeClient
import com.cybercleaner.app.ui.components.CyberScaffold

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(onBack: () -> Unit, vm: AssistantViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(ui.messages.size, ui.loading) {
        val last = ui.messages.size + (if (ui.loading || ui.error != null) 1 else 0) + 1
        if (last > 0) listState.animateScrollToItem(last - 1)
    }

    CyberScaffold(
        title = "Asistente IA",
        onBack = onBack,
        actions = { IconButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Settings, "Ajustes de IA") } },
        modifier = Modifier.imePadding(),
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                    placeholder = { Text("Pregúntame sobre tu almacenamiento…") }, maxLines = 4,
                    shape = com.cybercleaner.app.ui.theme.NeonCardShape,
                )
                IconButton(
                    onClick = { vm.send(input); input = "" },
                    enabled = input.isNotBlank() && !ui.loading && ui.hasKey,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Enviar") }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding), state = listState,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), border = com.cybercleaner.app.ui.theme.NeonBorder) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("  IA conectada (opcional)", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Text(
                            if (ui.hasKey) "Usa ${ClaudeClient.MODEL} con tu propia API key. Se envía solo un resumen en texto (tamaños y categorías); nunca fotos, videos ni documentos."
                            else "Pega tu API key de Anthropic (console.anthropic.com) en ajustes para activarla. El resto de la app funciona 100 % sin Internet.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (!ui.hasKey) TextButton(onClick = { showSettings = true }) { Text("Añadir API key") }
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = vm::quickPlan, label = { Text("Plan de limpieza") }, enabled = !ui.loading)
                            AssistChip(onClick = { vm.send("¿Qué debería borrar o comprimir primero para liberar más espacio?") }, label = { Text("¿Qué borro primero?") }, enabled = !ui.loading)
                            AssistChip(onClick = { vm.send("Explícame qué ajustes de conversión usar para videos de 4K y ahorrar espacio sin perder calidad.") }, label = { Text("Ahorrar en videos") }, enabled = !ui.loading)
                        }
                    }
                }
            }
            itemsIndexed(ui.messages) { _, m ->
                val mine = m.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Box(
                        Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .padding(12.dp)
                    ) {
                        Text(m.text, color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            if (ui.loading) item { CircularProgressIndicator(Modifier.padding(8.dp)) }
            ui.error?.let { err -> item { Text(err, color = MaterialTheme.colorScheme.error) } }
            item { Spacer(Modifier.height(4.dp)) }
        }
    }

    if (showSettings) {
        var key by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Ajustes de IA") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = key, onValueChange = { key = it }, singleLine = true,
                        label = { Text(if (ui.hasKey) "API key guardada (pega otra para cambiarla)" else "API key de Anthropic") },
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    Text("La clave se guarda cifrada con el Keystore de Android y solo se envía a api.anthropic.com. El uso de la API tiene coste en tu cuenta.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Compartir informe del teléfono", Modifier.weight(1f))
                        Switch(checked = ui.includeReport, onCheckedChange = vm::setIncludeReport)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Incluir nombres de archivos grandes", Modifier.weight(1f))
                        Switch(checked = ui.includeFileNames, onCheckedChange = vm::setIncludeNames, enabled = ui.includeReport)
                    }
                    Row {
                        if (ui.hasKey) TextButton(onClick = { vm.clearKey(); showSettings = false }) { Text("Borrar clave") }
                        TextButton(onClick = { vm.clearChat(); showSettings = false }) { Text("Limpiar chat") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { if (key.isNotBlank()) vm.saveKey(key); showSettings = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cerrar") } },
        )
    }
}
