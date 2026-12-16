package com.cybercleaner.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cybercleaner.app.domain.model.ReclaimEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.cleanerDataStore by preferencesDataStore(name = "cyber_clean")

/** Historial local del espacio recuperado (se guarda en DataStore, sin conexión). */
@Singleton
class HistoryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val key = stringPreferencesKey("reclaimed_entries")

    val entries: Flow<List<ReclaimEntry>> = context.cleanerDataStore.data.map { parse(it[key]) }
    val totalBytes: Flow<Long> = entries.map { list -> list.sumOf { it.bytes } }

    suspend fun record(bytes: Long) {
        if (bytes <= 0L) return
        context.cleanerDataStore.edit { prefs ->
            val updated = (parse(prefs[key]) + ReclaimEntry(System.currentTimeMillis(), bytes)).takeLast(1000)
            prefs[key] = updated.joinToString(";") { "${it.timestamp}:${it.bytes}" }
        }
    }

    private fun parse(raw: String?): List<ReclaimEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').mapNotNull { part ->
            val seg = part.split(':')
            val t = seg.getOrNull(0)?.toLongOrNull()
            val b = seg.getOrNull(1)?.toLongOrNull()
            if (seg.size == 2 && t != null && b != null) ReclaimEntry(t, b) else null
        }
    }
}
