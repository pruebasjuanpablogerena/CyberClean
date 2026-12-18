package com.cybercleaner.app.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnóstico local: guarda el último error no controlado y consulta por qué Android cerró la app
 * la última vez (memoria, crash nativo, cambio de permisos, etc.). Nada sale del teléfono.
 */
object CrashReporter {
    private const val FILE = "last_crash.txt"
    private const val PREFS = "diagnostics"
    private const val KEY_DISMISSED = "dismissed_ts"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val rt = Runtime.getRuntime()
                val mb = 1024 * 1024
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
                File(app.filesDir, FILE).writeText(
                    "Fecha: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n" +
                        "Hilo: ${thread.name}\n" +
                        "Memoria de la app: ${(rt.totalMemory() - rt.freeMemory()) / mb} MB usados de ${rt.maxMemory() / mb} MB\n" +
                        "Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n\n$trace"
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun pendingReport(context: Context): String? {
        val parts = mutableListOf<String>()
        val file = File(context.filesDir, FILE)
        if (file.exists()) parts += "ERROR REGISTRADO:\n" + runCatching { file.readText().take(3500) }.getOrDefault("")
        exitReasons(context)?.let { parts += it }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }

    fun dismiss(context: Context) {
        File(context.filesDir, FILE).delete()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_DISMISSED, System.currentTimeMillis()).apply()
    }

    private fun exitReasons(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val since = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DISMISSED, 0L)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val list = runCatching { am.getHistoricalProcessExitReasons(null, 0, 8) }.getOrNull().orEmpty()
            .filter { it.timestamp > since && it.reason in ABNORMAL }
        if (list.isEmpty()) return null
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        return "ÚLTIMOS CIERRES DE LA APP (según Android):\n" + list.take(4).joinToString("\n") { info ->
            "• ${fmt.format(Date(info.timestamp))} — ${label(info.reason)}" +
                (info.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") +
                if (info.description?.contains("one-time", ignoreCase = true) == true)
                    "\n   ⚠ Concediste un permiso con «Solo esta vez»: Android lo retira al salir. Ve a Ajustes → Aplicaciones → CyberClean → Permisos y elige «Permitir» (no «Solo esta vez»)."
                else ""
        }
    }

    private val ABNORMAL = setOf(
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )

    private fun label(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Error de la app (excepción)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Fallo nativo (códec/imagen/ML)"
        ApplicationExitInfo.REASON_ANR -> "La app dejó de responder"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Android la cerró por poca memoria"
        ApplicationExitInfo.REASON_SIGNALED -> "El sistema la terminó (batería/memoria del fabricante)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Uso excesivo de recursos"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "Cambio de permisos (Android reinicia la app; es normal)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Fallo al iniciar"
        else -> "Otro ($reason)"
    }
}
