package com.cybercleaner.app.ui.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cybercleaner.app.data.ai.ChatMessage
import com.cybercleaner.app.data.ai.ClaudeClient
import com.cybercleaner.app.data.ai.DeviceReportBuilder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val loading: Boolean = false,
    val hasKey: Boolean = false,
    val includeReport: Boolean = true,
    val includeFileNames: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val claude: ClaudeClient,
    private val report: DeviceReportBuilder,
) : ViewModel() {

    private val _ui = MutableStateFlow(AssistantUiState(hasKey = claude.hasKey()))
    val ui: StateFlow<AssistantUiState> = _ui.asStateFlow()

    fun saveKey(key: String) {
        if (key.isBlank()) return
        claude.saveKey(key)
        _ui.update { it.copy(hasKey = true, error = null) }
    }

    fun clearKey() {
        claude.clearKey()
        _ui.update { it.copy(hasKey = false) }
    }

    fun setIncludeReport(on: Boolean) = _ui.update { it.copy(includeReport = on) }
    fun setIncludeNames(on: Boolean) = _ui.update { it.copy(includeFileNames = on) }
    fun clearChat() = _ui.update { it.copy(messages = emptyList(), error = null) }

    fun quickPlan() = send(
        "Analiza el informe de mi teléfono y dame un plan de limpieza priorizado por GB recuperables, " +
            "indicando en qué pantalla de CyberClean hacer cada paso y qué riesgos hay."
    )

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || _ui.value.loading) return
        val history = _ui.value.messages + ChatMessage("user", clean)
        _ui.update { it.copy(messages = history, loading = true, error = null) }

        viewModelScope.launch {
            val state = _ui.value
            val system = buildString {
                append(SYSTEM_PROMPT)
                if (state.includeReport) {
                    append("\n\n")
                    append(report.build(state.includeFileNames))
                } else {
                    append("\n\n(El usuario decidió no compartir el informe del dispositivo.)")
                }
            }
            val result = claude.chat(system, history.takeLast(14))
            _ui.update { s ->
                result.fold(
                    onSuccess = { s.copy(messages = s.messages + ChatMessage("assistant", it), loading = false) },
                    onFailure = { s.copy(loading = false, error = it.message ?: "Error desconocido") },
                )
            }
        }
    }

    private companion object {
        val SYSTEM_PROMPT = """
            Eres el asistente de CyberClean, una app Android de limpieza, optimización y conversión de medios.
            Responde siempre en español, de forma clara y breve (máx. ~200 palabras salvo que pidan más), con listas cortas cuando ayuden.
            Usa SOLO los datos del informe; si falta información, dilo y sugiere qué pantalla de la app ejecutar para obtenerla.
            Pantallas de la app: "Limpieza profunda" (basura/caché/temporales), "Galería inteligente" (fotos borrosas y duplicadas, con papelera),
            "Videos y documentos" (previsualizar, comprimir, borrar), "RAM y apps" (liberar RAM, caché de apps, desinstalar), "Convertidor de medios" (video H.264/H.265, MP3 hasta 320 kbps, tamaño de fotos).
            Prioriza por GB recuperables y seguridad. Nunca recomiendes borrar sin que el usuario revise antes; recuerda que las fotos y documentos van a la papelera.
            No inventes cifras. No pidas datos personales.
        """.trimIndent()
    }
}
