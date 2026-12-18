# CyberClean

App Android nativa de limpieza inteligente (Kotlin · Jetpack Compose · Material 3 · Hilt · MVVM + Clean Architecture).
Todo el análisis (incluida la "IA" de fotos) se ejecuta **en el dispositivo**, sin internet.

## Compilar el APK con GitHub Actions
1. Crea un repositorio en GitHub y sube **todo el contenido de esta carpeta** (incluida `.github/`).
2. Ve a la pestaña **Actions → Android Build** (se ejecuta solo en cada `push`; también con *Run workflow*).
3. Al terminar, descarga en **Artifacts**: `CyberClean-debug-apk` o `CyberClean-release-apk`.
4. Pásalo al móvil y ábrelo (permite "instalar apps desconocidas").

El workflow usa JDK 17 y Gradle 8.10.2 (no necesita `gradlew`). Si prefieres el wrapper, ejecuta una vez `gradle wrapper --gradle-version 8.10.2`.

### Firma propia (opcional)
Crea los secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Sin ellos, el APK release se firma con la clave debug (instalable igualmente). El debug usa el sufijo `.debug`, así que ambos pueden coexistir.

## Estructura
- `data/ml`: `BlurDetector` (varianza del Laplaciano), `ExposureAnalyzer` (histograma), `ImageSimilarityAnalyzer` (dHash + agrupación por tiempo + ML Kit Face Detection).
- `data/repository`: `FileScannerRepository`, `SystemCleanerRepository`, `PhotoAnalysisRepository`, `MediaDeleter` (papelera `createTrashRequest`), `DocumentPreviewer`, `HistoryRepository`.
- `data/media/VideoCompressor`: re-codifica H.264 con Media3 Transformer (usa MediaCodec).
- `service/`: asistente de caché por accesibilidad (opcional, activación explícita).
- `worker/PhotoAnalysisWorker`: análisis de galería en segundo plano (WorkManager).
- `ui/`: Dashboard, Limpieza profunda, Galería inteligente, Videos y documentos, RAM y apps.

## Límites de Android a tener en cuenta
- Android 11+ impide ver procesos/RAM de otras apps y borrar su caché sin root: la RAM se libera con `killBackgroundProcesses` (solo apps en segundo plano) y la caché con el asistente de accesibilidad (al mejor esfuerzo; los textos varían por fabricante).
- Android 10 no tiene papelera del sistema: allí el borrado es directo.
- `MANAGE_EXTERNAL_STORAGE` y `QUERY_ALL_PACKAGES` están pensados para instalación manual (APK), no para Google Play.


## Novedades v1.1: Convertidor de medios + Asistente IA
**Convertidor** (motor FFmpeg: fork mantenido `dev.ffmpegkit-maintained:ffmpeg-kit-full-gpl`):
- Video: MP4 / MKV / MOV / WebM / AVI / GIF; códecs H.264 (x264), H.265 (x265), VP9 o sin recodificar; calidad (CRF), **tamaño objetivo en MB**, resolución y fps máximos, recorte, quitar audio, lotes y estimación de tamaño.
- Audio: extrae el sonido de cualquier video y exporta **MP3 (64–320 kbps)**, AAC, OGG, Opus, FLAC o WAV; mono, frecuencia de muestreo, normalización de volumen y recorte.
- Fotos: cambiar tamaño en **píxeles / porcentaje / lado mayor**, JPG/PNG/WebP, calidad o **tamaño objetivo en KB**; se eliminan los metadatos GPS.
- Cola en segundo plano con notificación de progreso; resultados guardados en Películas/Música/Imágenes › CyberClean, con botón de compartir.
- "Objetivo inteligente" offline: WhatsApp (≤16 MB), Correo (≤25 MB), Archivar (HEVC), Máxima calidad.

**Asistente IA (opcional, con Internet):** chat y "plan de limpieza" con la API de Claude usando *tu propia API key* (guardada cifrada con Android Keystore). Solo se envía un resumen en texto (tamaños y categorías; los nombres de archivo son opcionales y están desactivados por defecto). También puede sugerir ajustes de conversión a partir de una frase («subir a Telegram, máx 50 MB»). Sin clave o sin conexión, todo lo demás sigue funcionando.

### Notas importantes
- **Licencia:** la variante `-gpl` (x264/x265) es GPL-3.0. Para uso personal está bien; si distribuyes la app deberás publicar su código bajo GPL. Para una app cerrada cambia a `ffmpeg-kit-full` (LGPL; H.265 con kvazaar, más lento).
- FFmpeg solo se publica para 64 bits (`arm64-v8a`); el APK ya no funciona en móviles de 32 bits ni en emuladores x86.
- El APK pesa bastante más por las librerías de FFmpeg.
- Codificar H.265 en el móvil es lento (más con "Mejor compresión"); conviene mantener el móvil cargando.

## v1.2: permisos, estabilidad y conversión
- **Firma fija** (`app/keystore/cyberclean.jks`): todos los APK nuevos se instalan *encima* del anterior y conservan permisos y datos. Mantén el repositorio **privado** (la clave está dentro). La primera vez debes desinstalar la versión anterior.
- **Centro de permisos** (Dashboard → tarjeta «Permisos»): estado en vivo, re-comprobación al volver de Ajustes, guía para «ajustes restringidos».
- **Diagnóstico**: si la app se cierra, al reabrirla muestra la causa (error, falta de memoria, cambio de permisos...) con botones Copiar/Compartir.
- **Análisis de fotos más seguro**: corre en primer plano, con menos paralelismo, y omite fotos que hayan tumbado la app dos veces.
- **Imagen**: cambio de proporción (16:9, 9:16, 1:1, 4:3, 4:5...) con fondo difuminado (intensidad 0–100 %), barras negras o recorte, con vista previa.
- **Video**: 15–120 fps o los originales; control por calidad (CRF), bitrate fijo (kbps/Mbps) o tamaño objetivo.

## v1.2.1: Galería inteligente por carpetas
Antes de analizar eliges una o varias carpetas (con foto de portada y número de fotos), con opción de incluir subcarpetas. Sin elegir ninguna se analiza toda la galería. «Cambiar carpeta» vuelve al selector tras un análisis.

## v1.3: análisis de fotos más inteligente, previsualización total y estilo gamer
- **Fotos:** nitidez global + por zonas (no marca como borrosos los retratos con fondo desenfocado), iluminación, encuadre (tercios, horizonte inclinado, rostro cortado), ruido, sonrisa/ojos (ML Kit). Duplicados y ráfagas verificados por correlación de miniaturas, incluidas copias en otras fechas o resoluciones. Explica por qué elige la mejor y por qué cada otra es peor; solo preselecciona las claramente peores; nunca las favoritas.
- **Previsualización:** imágenes (JPG/PNG/WebP/HEIC/AVIF/GIF/BMP...), video, **audio con reproductor**, PDF, texto/código, DOCX/XLSX/PPTX/ODT/EPUB, **APK** (icono, versión, permisos, si ya está instalada), **ZIP/RAR/7z/TAR/GZ** (lista de contenido) y volcado hex con detección de tipo para archivos desconocidos. Botón «Abrir con otra app».
- **Estilo gamer:** tema oscuro neón siempre activo, fondo animado, esquinas angulares, medidores con resplandor, radar de escaneo, rangos con XP, animaciones de entrada y de pulsación.
- Memoria: caché de imágenes limitada y liberada ante presión de RAM. Nuevo permiso: audio (READ_MEDIA_AUDIO).
