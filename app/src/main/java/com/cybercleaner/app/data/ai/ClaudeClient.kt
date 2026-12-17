package com.cybercleaner.app.data.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.cybercleaner.app.data.converter.MediaProbe
import com.cybercleaner.app.data.converter.VideoSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

data class ChatMessage(val role: String, val text: String)

/**
 * Cliente mínimo de la API de Claude (https://api.anthropic.com). Es OPCIONAL: solo funciona si el usuario
 * pega su propia API key y hay conexión. Nunca se envían fotos ni archivos: solo texto/metadatos.
 */
@Singleton
class ClaudeClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyStore: SecureKeyStore,
) {
    fun hasKey(): Boolean = !keyStore.readApiKey().isNullOrBlank()
    fun saveKey(key: String) = keyStore.saveApiKey(key)
    fun clearKey() = keyStore.clear()

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun chat(system: String, messages: List<ChatMessage>, maxTokens: Int = 1200): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = keyStore.readApiKey() ?: error("Falta la API key. Añádela en los ajustes del asistente.")
                if (!isOnline()) error("Sin conexión a Internet.")

                val msgs = JSONArray()
                messages.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.text)) }
                val body = JSONObject()
                    .put("model", MODEL)
                    .put("max_tokens", maxTokens)
                    .put("system", system)
                    .put("messages", msgs)

                val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 90_000
                    doOutput = true
                    setRequestProperty("content-type", "application/json")
                    setRequestProperty("x-api-key", key)
                    setRequestProperty("anthropic-version", "2023-06-01")
                }
                try {
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault(text.take(200))
                        error("Error $code: $msg")
                    }
                    val content = JSONObject(text).getJSONArray("content")
                    buildString {
                        for (i in 0 until content.length()) {
                            val block = content.getJSONObject(i)
                            if (block.optString("type") == "text") append(block.getString("text"))
                        }
                    }.ifBlank { error("Respuesta vacía.") }
                } finally {
                    conn.disconnect()
                }
            }
        }

    /** Pide a la IA ajustes de conversión para un objetivo en lenguaje natural. */
    suspend fun recommendVideoSettings(probe: MediaProbe?, goal: String, base: VideoSettings): Result<VideoSettings> {
        val system = """
            Eres un experto en codificación de video para móviles. Responde SOLO con un objeto JSON, sin texto extra, con estas claves:
            container (MP4|MKV|MOV|WEBM|AVI), codec (H264|H265|VP9), quality (HIGH|BALANCED|SMALL),
            resolution (ORIGINAL|P1080|P720|P480|P360), fps (entero entre 15 y 120, o null para conservar el original),
            targetSizeMb (entero o null), videoKbps (bitrate fijo en kbps o null), keepAudio (true|false), audioKbps (entero 32-320).
            Usa targetSizeMb O videoKbps, nunca ambos; si no hay límite, deja los dos en null.
            Usa H264 si el objetivo es compatibilidad máxima y H265 si es ahorrar espacio. Si el usuario da un límite de tamaño, usa targetSizeMb.
        """.trimIndent()
        val info = if (probe == null) "Sin datos del video." else
            "Video: ${probe.summary}; duración ${probe.durationMs / 1000}s; tamaño ${probe.sizeBytes / 1_000_000} MB; audio=${probe.hasAudio}."
        return chat(system, listOf(ChatMessage("user", "$info\nObjetivo del usuario: $goal")), 300).mapCatching { raw ->
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            require(start >= 0 && end > start) { "La IA no devolvió un JSON válido." }
            VideoSettings.fromJson(JSONObject(raw.substring(start, end + 1)), base)
        }
    }

    companion object {
        /** Modelo de la API de Claude. Cámbialo aquí si quieres otro. */
        const val MODEL = "claude-sonnet-5-5"
        private const val ENDPOINT = "https://api.anthropic.com/v1/messages"
    }
}
