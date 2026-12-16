package com.cybercleaner.app.util

import java.util.Locale
import java.util.concurrent.TimeUnit

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) "$bytes B" else String.format(Locale.getDefault(), "%.1f %s", value, units[index])
}

fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
    else String.format(Locale.getDefault(), "%d:%02d", m, s)
}

fun formatAgo(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Sin uso reciente"
    val days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - timestampMs)
    return when {
        days <= 0L -> "Hoy"
        days == 1L -> "Ayer"
        else -> "Hace $days días"
    }
}

/** Luminancia (0..255) de un píxel ARGB. */
fun luma(pixel: Int): Float =
    0.299f * ((pixel shr 16) and 0xFF) + 0.587f * ((pixel shr 8) and 0xFF) + 0.114f * (pixel and 0xFF)
