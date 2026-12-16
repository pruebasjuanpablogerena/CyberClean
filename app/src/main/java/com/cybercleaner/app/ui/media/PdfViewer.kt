package com.cybercleaner.app.ui.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Visor de PDF con el PdfRenderer nativo de Android (renderiza las páginas bajo demanda). */
@Composable
fun PdfViewer(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val holder = remember(uri) { PdfHolder(context, uri) }
    DisposableEffect(holder) { onDispose { holder.close() } }

    if (holder.pageCount == 0) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No se pudo abrir el PDF") }
        return
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items((0 until holder.pageCount).toList()) { index ->
            val bitmap by produceState<Bitmap?>(initialValue = null, holder, index) {
                value = holder.render(index, 1080)
            }
            val b = bitmap
            if (b == null) {
                Box(Modifier.fillMaxWidth().height(360.dp).background(Color.White), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Image(
                    bitmap = b.asImageBitmap(), contentDescription = "Página ${index + 1}",
                    modifier = Modifier.fillMaxWidth().background(Color.White),
                    contentScale = ContentScale.FillWidth,
                )
            }
        }
    }
}

private class PdfHolder(context: Context, uri: Uri) {
    private val pfd: ParcelFileDescriptor? = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    private val renderer: PdfRenderer? = pfd?.let { runCatching { PdfRenderer(it) }.getOrNull() }
    private val mutex = Mutex()
    @Volatile private var closed = false

    val pageCount: Int = renderer?.pageCount ?: 0

    suspend fun render(index: Int, targetWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (closed) return@withLock null
            runCatching {
                renderer!!.openPage(index).use { page ->
                    val scale = targetWidth / page.width.toFloat()
                    val bmp = Bitmap.createBitmap(targetWidth, (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()
        }
    }

    fun close() {
        closed = true
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
    }
}
