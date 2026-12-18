package com.cybercleaner.app.ui.permissions

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cybercleaner.app.data.repository.AppPermission
import com.cybercleaner.app.data.repository.PermissionRepository
import com.cybercleaner.app.ui.components.CyberScaffold
import com.cybercleaner.app.ui.theme.CyberSuccess
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class PermissionsViewModel @Inject constructor(private val repository: PermissionRepository) : ViewModel() {
    val state = repository.state
    fun refresh() = repository.refresh()
}

@Composable
fun PermissionsScreen(onBack: () -> Unit, vm: PermissionsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val actions = rememberPermissionActions(onChanged = vm::refresh)
    OnResumeEffect { vm.refresh() }
    val context = LocalContext.current

    val total = AppPermission.entries.size
    val granted = AppPermission.entries.count { state.isGranted(it) }

    CyberScaffold(title = "Permisos", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text("$granted de $total concedidos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { granted / total.toFloat() }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "El estado se vuelve a comprobar solo cada vez que regresas de Ajustes. Los permisos de CyberClean los guarda Android; la app no los almacena.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), border = com.cybercleaner.app.ui.theme.NeonBorder) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Importante: no elijas «Solo esta vez»", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(
                            "Si concedes un permiso con «Solo esta vez», Android lo revoca en cuanto sales de la app y tendrás que aceptarlo otra vez. " +
                                "Elige siempre «Permitir» / «Permitir todo». Si ya lo diste «una vez», ve a Ajustes → Aplicaciones → CyberClean → Permisos y cámbialo a «Permitir».",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
            items(AppPermission.entries.toList(), key = { it.name }) { permission ->
                val ok = state.isGranted(permission)
                Card(
                    shape = com.cybercleaner.app.ui.theme.NeonCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = com.cybercleaner.app.ui.theme.NeonBorder,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Lock, null,
                                tint = if (ok) CyberSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(permission.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(if (ok) "Concedido" else "Pendiente", color = if (ok) CyberSuccess else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(permission.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!ok) {
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { actions.request(permission) }) { Text(permission.buttonLabel) }
                        }
                    }
                }
            }
            item {
                Card(shape = com.cybercleaner.app.ui.theme.NeonCardShape, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), border = com.cybercleaner.app.ui.theme.NeonBorder) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("¿Un permiso no te deja activarlo?", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            "1. Abre la información de la app (botón de abajo).\n" +
                                "2. Toca ⋮ arriba a la derecha → «Permitir ajustes restringidos».\n" +
                                "3. Desactiva «Quitar permisos si no se usa la app» / «Pausar actividad si no se usa».\n" +
                                "4. Vuelve aquí y pulsa el permiso otra vez.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        OutlinedButton(onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }) { Text("Abrir información de la app") }
                        OutlinedButton(onClick = vm::refresh) { Text("Volver a comprobar") }
                    }
                }
            }
        }
    }
}
