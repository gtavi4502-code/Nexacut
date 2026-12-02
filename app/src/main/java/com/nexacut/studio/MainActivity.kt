package com.nexacut.studio

import android.net.Uri
import android.media.MediaMetadataRetriever
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.ClipData
import android.app.ApplicationExitInfo
import android.os.Build
import android.content.ContentValues
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.GlEffect
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import android.opengl.GLES20
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.provider.OpenableColumns
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private val CanvasColor = Color(0xFF0D0D0F)
private val PanelColor = Color(0xFF19191C)
private val AccentColor = Color(0xFFD6B779)
private val MutedColor = Color(0xFFA19A8D)

private data class VideoClip(val id: Int, val startMs: Long, val endMs: Long, val speed: Float = 1f)
private data class AudioVolumeKeyframe(val offsetMs: Long, val volume: Float)
private data class ClipTransition(val leftClipId: Int, val rightClipId: Int, val type: String = "Fundido a negro", val durationMs: Long = 600L)
private data class AudioTrackClip(val id: Int, val uri: Uri, val name: String, val timelineStartMs: Long, val sourceStartMs: Long, val durationMs: Long, val volume: Float = 0.8f, val fadeInMs: Long = 0L, val fadeOutMs: Long = 0L, val waveform: List<Float> = emptyList(), val volumeKeyframes: List<AudioVolumeKeyframe> = emptyList())


private fun decodeAudioWaveform(context: android.content.Context, uri: Uri, barCount: Int = 72): List<Float> {
    val extractor = android.media.MediaExtractor()
    var codec: android.media.MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val trackIndex = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return emptyList()
        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: return emptyList()
        extractor.selectTrack(trackIndex)
        codec = android.media.MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()
        val blocks = mutableListOf<Float>()
        var sum = 0.0
        var count = 0
        var inputDone = false
        var outputDone = false
        val info = android.media.MediaCodec.BufferInfo()
        val started = System.currentTimeMillis()
        while (!outputDone && System.currentTimeMillis() - started < 12000L && blocks.size < 4000) {
            if (!inputDone) {
                val inputIndex = codec.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val input = codec.getInputBuffer(inputIndex)!!
                    val size = extractor.readSampleData(input, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outputIndex = codec.dequeueOutputBuffer(info, 10000)) {
                android.media.MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                else -> if (outputIndex >= 0) {
                    val output = codec.getOutputBuffer(outputIndex)
                    if (output != null && info.size > 0) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        val pcm = output.slice().order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        while (pcm.remaining() >= 2) {
                            val sample = pcm.short.toInt() / 32768.0
                            sum += sample * sample
                            count++
                            if (count >= 2048) {
                                blocks.add(kotlin.math.sqrt(sum / count).toFloat().coerceIn(0f, 1f))
                                sum = 0.0; count = 0
                            }
                        }
                    }
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    codec.releaseOutputBuffer(outputIndex, false)
                }
            }
        }
        if (count > 0) blocks.add(kotlin.math.sqrt(sum / count).toFloat().coerceIn(0f, 1f))
        if (blocks.isEmpty()) return emptyList()
        return List(barCount) { index ->
            val start = index * blocks.size / barCount
            val end = maxOf(start + 1, (index + 1) * blocks.size / barCount).coerceAtMost(blocks.size)
            blocks.subList(start, end).maxOrNull() ?: 0.04f
        }
    } catch (_: Exception) {
        return emptyList()
    } finally {
        try { codec?.stop() } catch (_: Exception) { }
        try { codec?.release() } catch (_: Exception) { }
        try { extractor.release() } catch (_: Exception) { }
    }
}

private data class SavedProject(val id: String, val name: String, val updatedAt: Long)
private object NexaCutProjectStore {
    private fun directory(context: android.content.Context): File = File(context.filesDir, "nexacut_projects").apply { mkdirs() }
    fun list(context: android.content.Context): List<SavedProject> =
        directory(context).listFiles { file -> file.extension == "json" }?.mapNotNull { file ->
            try { val j = org.json.JSONObject(file.readText()); SavedProject(j.optString("id", file.nameWithoutExtension), j.optString("name", "Proyecto"), j.optLong("updatedAt")) } catch (_: Exception) { null }
        }?.sortedByDescending { it.updatedAt } ?: emptyList()
    fun save(context: android.content.Context, id: String, name: String, payload: org.json.JSONObject) {
        val dir = directory(context)
        val target = File(dir, "$id.json")
        val temp = File(dir, "$id.json.tmp")
        val backup = File(dir, "$id.json.bak")
        payload.put("id", id); payload.put("name", name); payload.put("updatedAt", System.currentTimeMillis())
        try {
            java.io.FileOutputStream(temp).use { stream ->
                stream.write(payload.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            if (target.exists()) {
                if (backup.exists()) backup.delete()
                if (!target.renameTo(backup)) throw java.io.IOException("No se pudo proteger la versión anterior del proyecto.")
            }
            if (!temp.renameTo(target)) {
                if (backup.exists() && !target.exists()) backup.renameTo(target)
                throw java.io.IOException("No se pudo finalizar el guardado del proyecto.")
            }
            if (backup.exists()) backup.delete()
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
    fun read(context: android.content.Context, id: String): org.json.JSONObject? {
        val dir = directory(context)
        val primary = File(dir, "$id.json")
        val backup = File(dir, "$id.json.bak")
        for (candidate in listOf(primary, backup)) {
            try {
                if (candidate.exists()) return org.json.JSONObject(candidate.readText())
            } catch (_: Exception) { }
        }
        return null
    }
    fun delete(context: android.content.Context, id: String) {
        File(directory(context), "$id.json").delete()
        File(directory(context), "$id.json.bak").delete()
        File(directory(context), "$id.json.tmp").delete()
    }
}
private data class LayerKeyframe(val timeMs: Long, val x: Float, val y: Float, val size: Float, val rotation: Float, val opacity: Float)

private fun AudioTrackClip.volumeAt(offsetMs: Long): Float {
    if (volumeKeyframes.isEmpty()) return volume
    val frames = volumeKeyframes.sortedBy { it.offsetMs }
    val before = frames.lastOrNull { it.offsetMs <= offsetMs }
    val after = frames.firstOrNull { it.offsetMs >= offsetMs }
    if (before == null) return volume
    if (after == null || after.offsetMs == before.offsetMs) return before.volume
    val t = ((offsetMs - before.offsetMs).toFloat() / (after.offsetMs - before.offsetMs).toFloat()).coerceIn(0f, 1f)
    return before.volume + (after.volume - before.volume) * t
}
private data class OverlayLayer(val id: Int, val label: String, val uri: Uri? = null, val emoji: String? = null, val x: Float = 90f, val y: Float = 70f, val size: Float = 64f, val rotation: Float = 0f, val startMs: Long = 0L, val endMs: Long = 5000L, val isVideo: Boolean = false, val sourceDurationMs: Long = 0L, val chromaEnabled: Boolean = false, val chromaColor: Int = android.graphics.Color.GREEN, val chromaTolerance: Float = 0.22f, val chromaSoftness: Float = 0.08f, val opacity: Float = 1f, val keyframes: List<LayerKeyframe> = emptyList())

private fun OverlayLayer.atKeyframeTime(timeMs: Long): OverlayLayer {
    if (keyframes.isEmpty()) return this
    val frames = keyframes.sortedBy { it.timeMs }
    val before = frames.lastOrNull { it.timeMs <= timeMs }
    val after = frames.firstOrNull { it.timeMs >= timeMs }
    if (before == null) return copy(x = frames.first().x, y = frames.first().y, size = frames.first().size, rotation = frames.first().rotation, opacity = frames.first().opacity)
    if (after == null || after.timeMs == before.timeMs) return copy(x = before.x, y = before.y, size = before.size, rotation = before.rotation, opacity = before.opacity)
    val rawFraction = ((timeMs - before.timeMs).toFloat() / (after.timeMs - before.timeMs).toFloat()).coerceIn(0f, 1f)
    val fraction = rawFraction * rawFraction * (3f - 2f * rawFraction)
    fun mix(a: Float, b: Float) = a + (b - a) * fraction
    return copy(x = mix(before.x, after.x), y = mix(before.y, after.y), size = mix(before.size, after.size), rotation = mix(before.rotation, after.rotation), opacity = mix(before.opacity, after.opacity))
}

private fun OverlayLayer.editAtKeyframeTime(timeMs: Long, edit: (LayerKeyframe) -> LayerKeyframe, baseEdit: (OverlayLayer) -> OverlayLayer): OverlayLayer {
    if (keyframes.isEmpty()) return baseEdit(this)
    val current = atKeyframeTime(timeMs)
    val updated = edit(LayerKeyframe(timeMs, current.x, current.y, current.size, current.rotation, current.opacity))
    return copy(keyframes = (keyframes.filterNot { kotlin.math.abs(it.timeMs - timeMs) <= 80L } + updated).sortedBy { it.timeMs })
}

class MainActivity : ComponentActivity() {
    private var lastBackPressTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveMode()
        installCrashRecorder()
        showStoredCrashReport()
        reportPreviousExportExit()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val now = System.currentTimeMillis()
                if (now - lastBackPressTime <= 2000L) {
                    finish()
                } else {
                    lastBackPressTime = now
                    Toast.makeText(
                        this@MainActivity,
                        "Pulsa Atrás otra vez para salir de NexaCut",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })

        setContent { NexaCutApp() }
    }

    private fun installCrashRecorder() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val report = buildString {
                    append("ERROR NO CONTROLADO EN NEXACUT\\n")
                    append("Hilo: ").append(thread.name).append("\\n")
                    append("Tipo: ").append(error.javaClass.name).append("\\n")
                    append("Mensaje: ").append(error.message ?: "(sin mensaje)").append("\\n\\n")
                    val stackWriter = java.io.StringWriter()
                    error.printStackTrace(java.io.PrintWriter(stackWriter))
                    append(stackWriter.toString())
                    var cause = error.cause
                    var depth = 0
                    while (cause != null && depth < 5) {
                        append("\\nCAUSA ").append(depth + 1).append(": ")
                            .append(cause.javaClass.name).append(": ")
                            .append(cause.message ?: "(sin mensaje)").append("\\n")
                        cause = cause.cause
                        depth++
                    }
                }.take(12000)
                getSharedPreferences("nexacut_diagnostics", MODE_PRIVATE)
                    .edit().putString("uncaught_crash_report", report).commit()
            } catch (_: Throwable) { }
            if (previousHandler != null) previousHandler.uncaughtException(thread, error)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private fun showStoredCrashReport() {
        val prefs = getSharedPreferences("nexacut_diagnostics", MODE_PRIVATE)
        val report = prefs.getString("uncaught_crash_report", null) ?: return
        AlertDialog.Builder(this)
            .setTitle("Error técnico guardado")
            .setMessage(report)
            .setPositiveButton("Copiar diagnóstico") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico NexaCut", report))
                Toast.makeText(this, "Diagnóstico copiado. Pégalo aquí en el chat.", Toast.LENGTH_LONG).show()
                prefs.edit().remove("uncaught_crash_report").apply()
            }
            .setNegativeButton("Cerrar") { _, _ ->
                prefs.edit().remove("uncaught_crash_report").apply()
            }
            .setOnCancelListener { prefs.edit().remove("uncaught_crash_report").apply() }
            .show()
    }

    private fun reportPreviousExportExit() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val prefs = getSharedPreferences("nexacut_diagnostics", MODE_PRIVATE)
        val exportStartedAt = prefs.getLong("export_started_at", 0L)
        if (exportStartedAt <= 0L) return
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val previousExit = manager.getHistoricalProcessExitReasons(packageName, 0, 5)
            .firstOrNull { it.timestamp >= exportStartedAt }
        if (previousExit != null) {
            val reason = when (previousExit.reason) {
                ApplicationExitInfo.REASON_CRASH -> "cierre por excepción de la aplicación"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "fallo nativo del codificador o sistema multimedia"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "Android cerró la aplicación por falta de memoria"
                ApplicationExitInfo.REASON_ANR -> "la aplicación dejó de responder"
                ApplicationExitInfo.REASON_SIGNALED -> "proceso terminado por una señal del sistema"
                else -> "cierre del proceso (código ${previousExit.reason})"
            }
            val detail = previousExit.description?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
            val trace = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    previousExit.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                } else ""
            } catch (_: Exception) { "" }
            val diagnostic = buildString {
                append("Diagnóstico de NexaCut: ").append(reason).append(detail)
                if (trace.isNotBlank()) {
                    append("\\n\\nDETALLE TÉCNICO:\\n")
                    append(trace.take(7000))
                } else {
                    append("\\n\\nAndroid no proporcionó el registro técnico del cierre.")
                }
            }
            AlertDialog.Builder(this)
                .setTitle("Diagnóstico de NexaCut")
                .setMessage(diagnostic)
                .setPositiveButton("Copiar diagnóstico") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico NexaCut", diagnostic))
                    Toast.makeText(this, "Diagnóstico copiado. Pégalo aquí en el chat.", Toast.LENGTH_LONG).show()
                }
                .setNegativeButton("Cerrar", null)
                .show()
            prefs.edit().remove("export_started_at").apply()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Composable
fun NexaCutApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedVideo by remember { mutableStateOf<Uri?>(null) }
    var selectedTool by remember { mutableStateOf("Medios") }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var videoDuration by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var clips by remember { mutableStateOf<List<VideoClip>>(emptyList()) }
    var clipTransitions by remember { mutableStateOf<List<ClipTransition>>(emptyList()) }
    var selectedTransitionIndex by remember { mutableIntStateOf(0) }
    var transitionType by remember { mutableStateOf("Fundido cruzado") }
    var transitionDurationMs by remember { mutableFloatStateOf(600f) }
    var selectedClipIndex by remember { mutableIntStateOf(0) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedClipIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var undoClips by remember { mutableStateOf<List<VideoClip>?>(null) }
    var undoSelectedClipIndex by remember { mutableIntStateOf(0) }
    var undoHistory by remember { mutableStateOf<List<List<VideoClip>>>(emptyList()) }
    var redoHistory by remember { mutableStateOf<List<List<VideoClip>>>(emptyList()) }
    var nextClipId by remember { mutableIntStateOf(2) }
    var notice by remember { mutableStateOf("Importa un video para comenzar a editar.") }
    var selectedAudio by remember { mutableStateOf<Uri?>(null) }
    var audioName by remember { mutableStateOf("") }
    var audioDuration by remember { mutableLongStateOf(0L) }
    var audioVolume by remember { mutableFloatStateOf(0.8f) }
    var musicSpeed by remember { mutableFloatStateOf(1f) }
    var musicPitch by remember { mutableFloatStateOf(1f) }
    var bassLevel by remember { mutableFloatStateOf(0f) }
    var midLevel by remember { mutableFloatStateOf(0f) }
    var trebleLevel by remember { mutableFloatStateOf(0f) }
    var noiseSuppressionEnabled by remember { mutableStateOf(false) }
    var audioBeatMarkers by remember { mutableStateOf<List<Long>>(emptyList()) }
    var audioEqualizer by remember { mutableStateOf<android.media.audiofx.Equalizer?>(null) }
    var audioNoiseSuppressor by remember { mutableStateOf<android.media.audiofx.NoiseSuppressor?>(null) }
    var extraAudioTracks by remember { mutableStateOf<List<AudioTrackClip>>(emptyList()) }
    var nextAudioTrackId by remember { mutableIntStateOf(1) }
    var selectedAudioTrackId by remember { mutableIntStateOf(-1) }
    var originalAudioMuted by remember { mutableStateOf(false) }
    var overlayText by remember { mutableStateOf("") }
    var textSize by remember { mutableFloatStateOf(30f) }
    var textColor by remember { mutableStateOf(Color.White) }
    var textShadow by remember { mutableStateOf(true) }
    var textStartMs by remember { mutableLongStateOf(0L) }
    var textEndMs by remember { mutableLongStateOf(5000L) }
    var textOffsetX by remember { mutableFloatStateOf(24f) }
    var textOffsetY by remember { mutableFloatStateOf(24f) }
    var overlayLayers by remember { mutableStateOf<List<OverlayLayer>>(emptyList()) }
    var selectedLayerId by remember { mutableIntStateOf(-1) }
    var undoOverlayLayers by remember { mutableStateOf<List<OverlayLayer>?>(null) }
    var nextLayerId by remember { mutableIntStateOf(1) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportQuality by remember { mutableIntStateOf(1080) }
    var exportBitrateMbps by remember { mutableIntStateOf(8) }
    var colorBrightness by remember { mutableFloatStateOf(0f) }
    var colorContrast by remember { mutableFloatStateOf(0f) }
    var monochromeEnabled by remember { mutableStateOf(false) }
    var saturation by remember { mutableFloatStateOf(0f) }
    var temperature by remember { mutableFloatStateOf(0f) }
    var tint by remember { mutableFloatStateOf(0f) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var shadows by remember { mutableFloatStateOf(0f) }
    var highlights by remember { mutableFloatStateOf(0f) }
    var sharpness by remember { mutableFloatStateOf(0f) }
    var fade by remember { mutableFloatStateOf(0f) }
    var vignette by remember { mutableFloatStateOf(0f) }
    var hue by remember { mutableFloatStateOf(0f) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var exportStartedAtMs by remember { mutableLongStateOf(0L) }
    var projectId by remember { mutableStateOf("") }
    var projectName by remember { mutableStateOf("Mi proyecto") }
    var projectNameInput by remember { mutableStateOf("Mi proyecto") }
    var showProjectsDialog by remember { mutableStateOf(false) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var showSaveProjectDialog by remember { mutableStateOf(false) }
    var savedProjects by remember { mutableStateOf(NexaCutProjectStore.list(context)) }
    var restoringProject by remember { mutableStateOf(false) }
    var autoSaveLabel by remember { mutableStateOf("Sin cambios guardados") }

    // Duration and playhead shown to the editor must use the assembled timeline,
    // not the original source video's timestamps (which remain on each clip).
    val timelineDuration = if (clips.isNotEmpty()) {
        clips.sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }
    } else videoDuration
    val timelinePosition = if (clips.isNotEmpty() && selectedClipIndex in clips.indices) {
        val preceding = clips.take(selectedClipIndex).sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }
        val active = clips[selectedClipIndex]
        preceding + (currentPosition - active.startMs).coerceIn(0L, (active.endMs - active.startMs).coerceAtLeast(0L))
    } else currentPosition.coerceIn(0L, timelineDuration)
    val latestTimelinePosition by rememberUpdatedState(timelinePosition)

    // Convert source-time layer intervals into positions on the assembled edit timeline.
    fun sourceTimeAtTimelinePosition(positionMs: Long): Long {
        var remaining = positionMs.coerceAtLeast(0L)
        clips.forEach { clip ->
            val length = (clip.endMs - clip.startMs).coerceAtLeast(0L)
            if (remaining <= length) return clip.startMs + remaining
            remaining -= length
        }
        return clips.lastOrNull()?.endMs ?: positionMs
    }

    fun mapToTimelineRanges(startMs: Long, endMs: Long): List<Pair<Long, Long>> {
        val ranges = mutableListOf<Pair<Long, Long>>()
        var cursor = 0L
        val sourceClips = clips.ifEmpty { if (videoDuration > 0L) listOf(VideoClip(0, 0L, videoDuration)) else emptyList() }
        sourceClips.forEach { clip ->
            val a = maxOf(startMs, clip.startMs)
            val b = minOf(endMs, clip.endMs)
            if (b > a) ranges.add((cursor + a - clip.startMs) to (cursor + b - clip.startMs))
            cursor += (clip.endMs - clip.startMs).coerceAtLeast(0L)
        }
        return ranges
    }

    val timelineScrollState = rememberScrollState()
    val exoPlayer = remember(context) { ExoPlayer.Builder(context).build() }
    val audioPlayer = remember(context) { ExoPlayer.Builder(context).build() }
    // Media3 requires the effects pipeline to be initialized before the first prepare().
    fun currentColorEffects(): List<GlEffect> = makeColorAdjustEffect(
        colorBrightness, colorContrast, saturation, temperature, tint, exposure, shadows,
        highlights, sharpness, fade, vignette, hue, monochromeEnabled
    )
    val extraAudioPlayers = remember { mutableStateMapOf<Int, ExoPlayer>() }
    DisposableEffect(exoPlayer, audioPlayer) {
        onDispose { exoPlayer.release(); audioPlayer.release(); extraAudioPlayers.values.forEach { it.release() }; extraAudioPlayers.clear() }
    }
    LaunchedEffect(selectedAudio, audioPlayer.audioSessionId) {
        try { audioEqualizer?.release() } catch (_: Exception) { }
        try { audioNoiseSuppressor?.release() } catch (_: Exception) { }
        audioEqualizer = null; audioNoiseSuppressor = null
        if (selectedAudio != null && audioPlayer.audioSessionId != 0) {
            try { audioEqualizer = android.media.audiofx.Equalizer(0, audioPlayer.audioSessionId).apply { enabled = true } } catch (_: Exception) { }
            try { audioNoiseSuppressor = android.media.audiofx.NoiseSuppressor.create(audioPlayer.audioSessionId) } catch (_: Exception) { }
        }
    }
    LaunchedEffect(bassLevel, midLevel, trebleLevel, noiseSuppressionEnabled) {
        try {
            val eq = audioEqualizer
            if (eq != null && eq.numberOfBands > 0) {
                val range = eq.bandLevelRange
                val maxLevel = range[1].toFloat()
                val minLevel = range[0].toFloat()
                val bands = eq.numberOfBands.toInt()
                val targets = listOf(bassLevel, midLevel, trebleLevel)
                for (slot in 0..2) {
                    val band = when (slot) { 0 -> 0; 1 -> bands / 2; else -> bands - 1 }.toShort()
                    val value = (minLevel + (targets[slot] + 1f) * 0.5f * (maxLevel - minLevel)).toInt().toShort()
                    eq.setBandLevel(band, value)
                }
            }
            audioNoiseSuppressor?.enabled = noiseSuppressionEnabled
        } catch (_: Exception) { }
    }

    fun mediaItems(source: Uri, sourceClips: List<VideoClip>): List<MediaItem> =
        sourceClips.map { clip ->
            MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build()
                )
                .build()
        }

    fun loadPlaylist(sourceClips: List<VideoClip>, index: Int, positionInClip: Long = 0L) {
        val uri = selectedVideo ?: return
        if (sourceClips.isEmpty()) return
        val safeIndex = index.coerceIn(sourceClips.indices)
        exoPlayer.setVideoEffects(currentColorEffects())
        exoPlayer.setMediaItems(mediaItems(uri, sourceClips), safeIndex, positionInClip.coerceAtLeast(0L))
        exoPlayer.prepare()
        selectedClipIndex = safeIndex
        exoPlayer.pause()
    }

    // Release preview decoders and their buffered frames before starting Transformer.
    // Keeping the preview player decoding while exporting can exhaust the app's heap.
    fun releasePreviewForExport() {
        exoPlayer.pause()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        audioPlayer.pause()
        audioPlayer.stop()
        audioPlayer.clearMediaItems()
        extraAudioPlayers.values.forEach { it.pause(); it.stop(); it.clearMediaItems() }
    }

    fun restorePreviewAfterExport(source: Uri) {
        exoPlayer.setVideoEffects(currentColorEffects())
        if (clips.isNotEmpty()) {
            val safeIndex = selectedClipIndex.coerceIn(clips.indices)
            val selected = clips[safeIndex]
            val offset = (currentPosition - selected.startMs).coerceIn(0L, selected.endMs - selected.startMs)
            exoPlayer.setMediaItems(mediaItems(source, clips), safeIndex, offset)
        } else {
            exoPlayer.setMediaItem(MediaItem.fromUri(source))
        }
        exoPlayer.prepare()
        exoPlayer.pause()
        val music = selectedAudio
        if (music != null) {
            audioPlayer.setMediaItem(MediaItem.fromUri(music))
            audioPlayer.prepare()
            audioPlayer.pause()
        }
        extraAudioTracks.forEach { track -> extraAudioPlayers[track.id]?.let { player -> player.setMediaItem(MediaItem.fromUri(track.uri)); player.prepare(); player.pause() } }
    }

    val extraAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor -> val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else "Audio ${nextAudioTrackId}" } ?: "Audio ${nextAudioTrackId}"
            val duration = try { val retriever = MediaMetadataRetriever(); try { retriever.setDataSource(context, uri); retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { retriever.release() } } catch (_: Exception) { 0L }
            val safeDuration = duration.coerceAtLeast(1000L)
            val track = AudioTrackClip(nextAudioTrackId, uri, name, timelinePosition, 0L, minOf(safeDuration, (timelineDuration - timelinePosition).coerceAtLeast(1000L)))
            extraAudioTracks = extraAudioTracks + track; selectedAudioTrackId = track.id; nextAudioTrackId++
            val player = ExoPlayer.Builder(context).build(); player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.pause(); extraAudioPlayers[track.id] = player
            notice = "Analizando forma de onda de ${track.name}…"
            coroutineScope.launch(Dispatchers.IO) {
                val waveform = decodeAudioWaveform(context, uri)
                withContext(Dispatchers.Main) {
                    extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(waveform = waveform) else it }
                    notice = if (waveform.isNotEmpty()) "Forma de onda lista." else "Pista añadida; no se pudo generar su forma de onda."
                }
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            selectedAudio = uri
            audioName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else "Audio importado"
            } ?: "Audio importado"
            audioPlayer.setMediaItem(MediaItem.fromUri(uri))
            audioPlayer.prepare()
            audioPlayer.pause()
            notice = "Audio añadido. Pulsa reproducir para escucharlo sincronizado."
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else "Imagen"
            } ?: "Imagen"
            val layer = OverlayLayer(nextLayerId, name, uri = uri, endMs = videoDuration.takeIf { it > 0L } ?: 5000L)
            overlayLayers = overlayLayers + layer
            selectedLayerId = layer.id
            nextLayerId++
            selectedTool = "Capas"
            notice = "Imagen añadida como nueva capa. Puedes moverla sobre el video."
        }
    }

    val videoOverlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            val duration = try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                val value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
                retriever.release()
                value
            } catch (_: Exception) { 5000L }
            val layer = OverlayLayer(
                id = nextLayerId,
                label = "Video superpuesto",
                uri = uri,
                endMs = minOf(videoDuration.takeIf { it > 0L } ?: duration, duration),
                isVideo = true,
                sourceDurationMs = duration
            )
            overlayLayers = overlayLayers + layer
            selectedLayerId = layer.id
            nextLayerId++
            selectedTool = "Capas"
            notice = "Video añadido como capa superpuesta. Ajusta su tamaño, posición y duración."
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) { }
            selectedVideo = uri
            projectId = ""
            projectName = "Mi proyecto"
            clips = emptyList()
            undoClips = null
            undoHistory = emptyList()
            redoHistory = emptyList()
            undoSelectedClipIndex = 0
            selectedClipIndex = 0
            nextClipId = 2
            notice = "Video importado. Ya puedes dividirlo y recortarlo."
        }
    }

    // Apply color effects independently. Changing a slider must never reload the
    // source media or clear the user's edit state.
    // Rebuilding Media3's GL shader on every Slider drag event can stall the
    // decoder (especially with high-resolution portrait footage). Wait until the
    // user pauses interaction, then apply one preview update.
    LaunchedEffect(exoPlayer, selectedVideo, colorBrightness, colorContrast, saturation, temperature, tint, exposure, shadows, highlights, sharpness, fade, vignette, hue, monochromeEnabled) {
        if (selectedVideo != null && exoPlayer.currentMediaItem != null) {
            delay(500L)
            exoPlayer.setVideoEffects(makeColorAdjustEffect(colorBrightness, colorContrast, saturation, temperature, tint, exposure, shadows, highlights, sharpness, fade, vignette, hue, monochromeEnabled))
        }
    }

    // Load/reset the project only when the selected source video actually changes.
    LaunchedEffect(exoPlayer, selectedVideo) {
        if (selectedVideo != null) {
            exoPlayer.setVideoEffects(currentColorEffects())
            exoPlayer.setMediaItem(MediaItem.fromUri(selectedVideo!!))
            exoPlayer.prepare()
            exoPlayer.pause()
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        if (restoringProject) {
            if (clips.isNotEmpty() && selectedVideo != null) {
                val restoreIndex = selectedClipIndex.coerceIn(0, clips.lastIndex)
                val clip = clips[restoreIndex]
                exoPlayer.setVideoEffects(currentColorEffects())
                exoPlayer.setMediaItems(mediaItems(selectedVideo!!, clips), restoreIndex, (currentPosition - clip.startMs).coerceAtLeast(0L))
                exoPlayer.prepare()
            }
            restoringProject = false
        } else {
            currentPosition = 0L
            videoDuration = 0L
            clips = emptyList()
            clipTransitions = emptyList()
            selectedClipIndex = 0
            overlayLayers = emptyList()
            selectedAudio = null
            audioName = ""
        }
        isPlaying = false
    }

    // Keep the original source duration stable. Once the playlist is split into
    // clipped segments, ExoPlayer.duration reports only the active segment length.
    LaunchedEffect(exoPlayer, audioPlayer, selectedAudio, clips) {
        while (true) {
            val duration = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            if (clips.isEmpty() && duration > 0L) {
                videoDuration = duration
            }
            val activeIndex = exoPlayer.currentMediaItemIndex
            if (clips.isNotEmpty()) {
                if (activeIndex !in clips.indices) {
                    // The player can briefly retain an old playlist index after a
                    // clip is deleted/reordered. Snap it back to the current edit list.
                    exoPlayer.seekTo(0, 0L)
                    exoPlayer.pause()
                    selectedClipIndex = 0
                    currentPosition = clips.first().startMs
                } else {
                    val activeClip = clips[activeIndex]
                    val clipLength = (activeClip.endMs - activeClip.startMs).coerceAtLeast(0L)
                    val localPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
                    if (clipLength > 0L && localPosition >= clipLength) {
                        if (activeIndex < clips.lastIndex) {
                            // Advance only to a segment that still exists in the edit list.
                            exoPlayer.seekTo(activeIndex + 1, 0L)
                            exoPlayer.pause()
                            selectedClipIndex = activeIndex + 1
                            currentPosition = clips[activeIndex + 1].startMs
                        } else {
                            // Never let playback run beyond the final retained segment.
                            exoPlayer.pause()
                            exoPlayer.seekTo(activeIndex, clipLength)
                            selectedClipIndex = activeIndex
                            currentPosition = activeClip.endMs
                        }
                    } else {
                        selectedClipIndex = activeIndex
                        currentPosition = activeClip.startMs + localPosition
                    }
                }
            } else {
                currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            isPlaying = exoPlayer.isPlaying
            val activeSpeed = clips.getOrNull(selectedClipIndex)?.speed ?: 1f
            if (exoPlayer.playbackParameters.speed != activeSpeed) exoPlayer.playbackParameters = PlaybackParameters(activeSpeed)
            if (selectedAudio != null && selectedVideo != null) {
                val target = currentPosition.coerceAtLeast(0L)
                val audioPosition = audioPlayer.currentPosition.coerceAtLeast(0L)
                if (kotlin.math.abs(audioPosition - target) > 450L) {
                    val limit = audioPlayer.duration.takeIf { it > 0L } ?: target
                    audioPlayer.seekTo(target.coerceAtMost(limit))
                }
                audioPlayer.volume = audioVolume
                audioPlayer.playbackParameters = PlaybackParameters(musicSpeed, musicPitch)
                if (exoPlayer.isPlaying && !audioPlayer.isPlaying && audioPlayer.playbackState != Player.STATE_ENDED) audioPlayer.play()
                else if (!exoPlayer.isPlaying && audioPlayer.isPlaying) audioPlayer.pause()
                audioDuration = audioPlayer.duration.takeIf { it > 0L } ?: 0L
            } else audioPlayer.pause()
            extraAudioTracks.forEach { track ->
                val player = extraAudioPlayers[track.id]
                val active = latestTimelinePosition >= track.timelineStartMs && latestTimelinePosition < track.timelineStartMs + track.durationMs
                if (player != null && active) {
                    val expected = (track.sourceStartMs + latestTimelinePosition - track.timelineStartMs).coerceAtLeast(0L)
                    if (kotlin.math.abs(player.currentPosition - expected) > 350L) player.seekTo(expected)
                    val elapsed = latestTimelinePosition - track.timelineStartMs
                    val remaining = track.timelineStartMs + track.durationMs - latestTimelinePosition
                    val fadeInGain = if (track.fadeInMs > 0L) (elapsed.toFloat() / track.fadeInMs).coerceIn(0f, 1f) else 1f
                    val fadeOutGain = if (track.fadeOutMs > 0L) (remaining.toFloat() / track.fadeOutMs).coerceIn(0f, 1f) else 1f
                    player.volume = track.volumeAt(elapsed) * minOf(fadeInGain, fadeOutGain)
                    if (exoPlayer.isPlaying && !player.isPlaying) player.play() else if (!exoPlayer.isPlaying && player.isPlaying) player.pause()
                } else if (player?.isPlaying == true) player.pause()
            }
            delay(250)
        }
    }

    LaunchedEffect(videoDuration, selectedVideo) {
        if (videoDuration > 0L && selectedVideo != null && clips.isEmpty()) {
            clips = listOf(VideoClip(1, 0L, videoDuration))
            selectedClipIndex = 0
        }
    }



    fun buildProjectJson(): org.json.JSONObject {
        val json = org.json.JSONObject()
        json.put("videoUri", selectedVideo?.toString() ?: "").put("audioUri", selectedAudio?.toString() ?: "")
            .put("audioName", audioName).put("audioVolume", audioVolume.toDouble()).put("audioDuration", audioDuration)
            .put("musicSpeed", musicSpeed.toDouble()).put("musicPitch", musicPitch.toDouble())
            .put("nextAudioTrackId", nextAudioTrackId).put("selectedAudioTrackId", selectedAudioTrackId)
            .put("videoDuration", videoDuration).put("currentPosition", currentPosition).put("selectedClipIndex", selectedClipIndex)
            .put("originalAudioMuted", originalAudioMuted).put("overlayText", overlayText).put("textSize", textSize.toDouble())
            .put("textColor", textColor.value.toLong()).put("textShadow", textShadow).put("textStartMs", textStartMs)
            .put("textEndMs", textEndMs).put("textOffsetX", textOffsetX.toDouble()).put("textOffsetY", textOffsetY.toDouble())
            .put("nextClipId", nextClipId).put("nextLayerId", nextLayerId).put("selectedLayerId", selectedLayerId)
        val clipArray = org.json.JSONArray()
        for (videoClip in clips) {
            val clipJson = org.json.JSONObject()
            clipJson.put("id", videoClip.id)
            clipJson.put("startMs", videoClip.startMs)
            clipJson.put("endMs", videoClip.endMs)
            clipJson.put("speed", videoClip.speed.toDouble())
            clipArray.put(clipJson)
        }
        json.put("clips", clipArray)
        val transitionArray = org.json.JSONArray()
        clipTransitions.forEach { transitionArray.put(org.json.JSONObject().put("leftClipId", it.leftClipId).put("rightClipId", it.rightClipId).put("type", it.type).put("durationMs", it.durationMs)) }
        json.put("clipTransitions", transitionArray)
        val audioTrackArray = org.json.JSONArray()
        extraAudioTracks.forEach { track ->
            val item = org.json.JSONObject().put("id", track.id).put("uri", track.uri.toString()).put("name", track.name).put("timelineStartMs", track.timelineStartMs).put("sourceStartMs", track.sourceStartMs).put("durationMs", track.durationMs).put("volume", track.volume.toDouble()).put("fadeInMs", track.fadeInMs).put("fadeOutMs", track.fadeOutMs)
            val automation = org.json.JSONArray()
            track.volumeKeyframes.forEach { frame -> automation.put(org.json.JSONObject().put("offsetMs", frame.offsetMs).put("volume", frame.volume.toDouble())) }
            item.put("volumeKeyframes", automation)
            audioTrackArray.put(item)
        }
        json.put("extraAudioTracks", audioTrackArray)
        val layerArray = org.json.JSONArray()
        overlayLayers.forEach { layer ->
            val item = org.json.JSONObject().put("id", layer.id).put("label", layer.label).put("uri", layer.uri?.toString() ?: "")
                .put("emoji", layer.emoji ?: "").put("x", layer.x.toDouble()).put("y", layer.y.toDouble()).put("size", layer.size.toDouble())
                .put("rotation", layer.rotation.toDouble()).put("startMs", layer.startMs).put("endMs", layer.endMs).put("isVideo", layer.isVideo)
                .put("sourceDurationMs", layer.sourceDurationMs).put("chromaEnabled", layer.chromaEnabled).put("chromaColor", layer.chromaColor)
                .put("chromaTolerance", layer.chromaTolerance.toDouble()).put("chromaSoftness", layer.chromaSoftness.toDouble()).put("opacity", layer.opacity.toDouble())
            val frames = org.json.JSONArray()
            layer.keyframes.forEach { frame -> frames.put(org.json.JSONObject().put("timeMs", frame.timeMs).put("x", frame.x.toDouble()).put("y", frame.y.toDouble()).put("size", frame.size.toDouble()).put("rotation", frame.rotation.toDouble()).put("opacity", frame.opacity.toDouble())) }
            item.put("keyframes", frames); layerArray.put(item)
        }
        json.put("overlayLayers", layerArray)
        return json
    }

    fun saveCurrentProject(id: String = projectId, name: String = projectName) {
        if (selectedVideo == null || id.isBlank()) return
        try {
            NexaCutProjectStore.save(context, id, name, buildProjectJson())
            projectId = id; projectName = name; savedProjects = NexaCutProjectStore.list(context); autoSaveLabel = "Guardado"
        } catch (_: Exception) { autoSaveLabel = "Error al guardar" }
    }

    fun openSavedProject(id: String) {
        val json = NexaCutProjectStore.read(context, id) ?: run { notice = "No se pudo abrir este proyecto."; return }
        try {
            val videoString = json.optString("videoUri", "")
            if (videoString.isBlank()) throw IllegalStateException("El proyecto no contiene video.")
            val videoUri = Uri.parse(videoString); val audioString = json.optString("audioUri", "")
            val mediaToCheck = mutableListOf<Pair<String, Uri>>()
            mediaToCheck.add("video principal" to videoUri)
            if (audioString.isNotBlank()) mediaToCheck.add("audio" to Uri.parse(audioString))
            val savedAudioTracks = json.optJSONArray("extraAudioTracks") ?: org.json.JSONArray()
            for (i in 0 until savedAudioTracks.length()) { val item = savedAudioTracks.optJSONObject(i) ?: continue; val uriText = item.optString("uri", ""); if (uriText.isNotBlank()) mediaToCheck.add(item.optString("name", "pista de audio") to Uri.parse(uriText)) }
            val storedLayers = json.optJSONArray("overlayLayers") ?: org.json.JSONArray()
            for (i in 0 until storedLayers.length()) {
                val item = storedLayers.optJSONObject(i) ?: continue
                val uriText = item.optString("uri", "")
                if (uriText.isNotBlank()) mediaToCheck.add(item.optString("label", "capa multimedia") to Uri.parse(uriText))
            }
            val unavailable = mediaToCheck.firstOrNull { (_, uri) ->
                try { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false }
                catch (_: Exception) { false }
            }
            if (unavailable != null) throw IllegalStateException("No se encuentra el archivo de ${unavailable.first}. Vuelve a importarlo desde el dispositivo.")
            restoringProject = true; projectId = id; projectName = json.optString("name", "Proyecto")
            videoDuration = json.optLong("videoDuration", 0L); currentPosition = json.optLong("currentPosition", 0L)
            selectedClipIndex = json.optInt("selectedClipIndex", 0); audioName = json.optString("audioName", "")
            audioVolume = json.optDouble("audioVolume", 0.8).toFloat(); audioDuration = json.optLong("audioDuration", 0L)
            musicSpeed = json.optDouble("musicSpeed", 1.0).toFloat().coerceIn(0.5f, 2f)
            musicPitch = json.optDouble("musicPitch", 1.0).toFloat().coerceIn(0.5f, 2f)
            nextAudioTrackId = json.optInt("nextAudioTrackId", 1); selectedAudioTrackId = json.optInt("selectedAudioTrackId", -1)
            val savedTracks = json.optJSONArray("extraAudioTracks") ?: org.json.JSONArray()
            extraAudioTracks = (0 until savedTracks.length()).mapNotNull { i -> savedTracks.optJSONObject(i)?.let { item ->
                val uriText = item.optString("uri", "")
                if (uriText.isBlank()) null else {
                    val automation = item.optJSONArray("volumeKeyframes") ?: org.json.JSONArray()
                    val frames = (0 until automation.length()).mapNotNull { j -> automation.optJSONObject(j)?.let { AudioVolumeKeyframe(it.optLong("offsetMs").coerceIn(0L, item.optLong("durationMs")), it.optDouble("volume", 0.8).toFloat().coerceIn(0f, 1f)) } }
                    AudioTrackClip(item.optInt("id"), Uri.parse(uriText), item.optString("name", "Audio"), item.optLong("timelineStartMs"), item.optLong("sourceStartMs"), item.optLong("durationMs").coerceAtLeast(1L), item.optDouble("volume", 0.8).toFloat().coerceIn(0f, 1f), item.optLong("fadeInMs"), item.optLong("fadeOutMs"), volumeKeyframes = frames)
                }
            } }
            extraAudioPlayers.values.forEach { it.release() }; extraAudioPlayers.clear()
            extraAudioTracks.forEach { track -> val player = ExoPlayer.Builder(context).build(); player.setMediaItem(MediaItem.fromUri(track.uri)); player.prepare(); player.pause(); extraAudioPlayers[track.id] = player }
            originalAudioMuted = json.optBoolean("originalAudioMuted", false); overlayText = json.optString("overlayText", "")
            textSize = json.optDouble("textSize", 30.0).toFloat(); textColor = Color(json.optLong("textColor", Color.White.value.toLong()).toULong())
            textShadow = json.optBoolean("textShadow", true); textStartMs = json.optLong("textStartMs", 0L); textEndMs = json.optLong("textEndMs", 5000L)
            textOffsetX = json.optDouble("textOffsetX", 24.0).toFloat(); textOffsetY = json.optDouble("textOffsetY", 24.0).toFloat()
            nextClipId = json.optInt("nextClipId", 2); nextLayerId = json.optInt("nextLayerId", 1); selectedLayerId = json.optInt("selectedLayerId", -1)
            val clipArray = json.optJSONArray("clips") ?: org.json.JSONArray()
            clips = (0 until clipArray.length()).mapNotNull { i -> clipArray.optJSONObject(i)?.let { VideoClip(it.optInt("id"), it.optLong("startMs"), it.optLong("endMs"), it.optDouble("speed", 1.0).toFloat().coerceIn(0.125f, 16f)) } }
            val savedTransitions = json.optJSONArray("clipTransitions") ?: org.json.JSONArray()
            clipTransitions = (0 until savedTransitions.length()).mapNotNull { i -> savedTransitions.optJSONObject(i)?.let { ClipTransition(it.optInt("leftClipId"), it.optInt("rightClipId"), it.optString("type", "Fundido a negro"), it.optLong("durationMs", 600L).coerceIn(200L, 2000L)) } }.filter { t -> clips.zipWithNext().any { (left, right) -> left.id == t.leftClipId && right.id == t.rightClipId } }
            val layerArray = json.optJSONArray("overlayLayers") ?: org.json.JSONArray()
            overlayLayers = (0 until layerArray.length()).mapNotNull { i ->
                val item = layerArray.optJSONObject(i) ?: return@mapNotNull null
                val frameArray = item.optJSONArray("keyframes") ?: org.json.JSONArray()
                val frames = (0 until frameArray.length()).mapNotNull { j -> frameArray.optJSONObject(j)?.let { frame ->
                    LayerKeyframe(frame.optLong("timeMs"), frame.optDouble("x").toFloat(), frame.optDouble("y").toFloat(), frame.optDouble("size", 64.0).toFloat(), frame.optDouble("rotation").toFloat(), frame.optDouble("opacity", 1.0).toFloat())
                } }
                val uriString = item.optString("uri", ""); val emojiString = item.optString("emoji", "")
                OverlayLayer(item.optInt("id"), item.optString("label", "Capa"), uri = uriString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
                    emoji = emojiString.takeIf { it.isNotBlank() }, x = item.optDouble("x", 90.0).toFloat(), y = item.optDouble("y", 70.0).toFloat(),
                    size = item.optDouble("size", 64.0).toFloat(), rotation = item.optDouble("rotation").toFloat(), startMs = item.optLong("startMs"),
                    endMs = item.optLong("endMs"), isVideo = item.optBoolean("isVideo"), sourceDurationMs = item.optLong("sourceDurationMs"),
                    chromaEnabled = item.optBoolean("chromaEnabled"), chromaColor = item.optInt("chromaColor", android.graphics.Color.GREEN),
                    chromaTolerance = item.optDouble("chromaTolerance", 0.22).toFloat(), chromaSoftness = item.optDouble("chromaSoftness", 0.08).toFloat(),
                    opacity = item.optDouble("opacity", 1.0).toFloat(), keyframes = frames)
            }
            selectedVideo = videoUri
            selectedAudio = audioString.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            if (selectedAudio != null) { audioPlayer.setMediaItem(MediaItem.fromUri(selectedAudio!!)); audioPlayer.prepare(); audioPlayer.pause() }
            else { audioPlayer.stop(); audioPlayer.clearMediaItems() }
            showProjectsDialog = false; selectedTool = "Capas"; notice = "Proyecto «$projectName» abierto correctamente."
        } catch (error: Exception) {
            restoringProject = false; notice = "No se pudo restaurar el proyecto: ${error.localizedMessage ?: "archivo dañado"}"
        }
    }

    LaunchedEffect(selectedVideo, clips, overlayLayers, selectedAudio, audioName, audioVolume, audioDuration, videoDuration,
        currentPosition, selectedClipIndex, clipTransitions, originalAudioMuted, musicSpeed, musicPitch, extraAudioTracks, nextAudioTrackId, selectedAudioTrackId, overlayText, textSize, textColor, textShadow, textStartMs,
        textEndMs, textOffsetX, textOffsetY, nextClipId, nextLayerId, selectedLayerId) {
        if (selectedVideo != null && projectId.isNotBlank() && !restoringProject) {
            autoSaveLabel = "Guardando…"; delay(850); saveCurrentProject()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = CanvasColor,
        surface = PanelColor,
        primary = AccentColor,
        secondary = Color(0xFFE8D5A6),
        tertiary = Color(0xFF8E877B),
        surfaceVariant = Color(0xFF242428),
        onBackground = Color(0xFFF5F1E8),
        onSurface = Color(0xFFF5F1E8)
    )) {
        Column(Modifier.fillMaxSize().background(CanvasColor).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("NexaCut", color = Color(0xFFF5F1E8), fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
                        Box(Modifier.size(6.dp).background(AccentColor, RoundedCornerShape(50)))
                    }
                    Text("DARK PREMIUM · VIDEO STUDIO", color = MutedColor, fontSize = 9.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(if (projectId.isBlank()) autoSaveLabel else "$projectName · $autoSaveLabel", color = MutedColor, fontSize = 9.sp, maxLines = 1)
                }
                Box {
                    IconButton(onClick = { showHeaderMenu = true }, enabled = true) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Más opciones", tint = AccentColor, modifier = Modifier.size(27.dp))
                    }
                    DropdownMenu(expanded = showHeaderMenu, onDismissRequest = { showHeaderMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Proyectos") },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                            onClick = { showHeaderMenu = false; savedProjects = NexaCutProjectStore.list(context); showProjectsDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Guardar") },
                            leadingIcon = { Icon(Icons.Default.Save, null) },
                            enabled = selectedVideo != null && !isExporting,
                            onClick = { showHeaderMenu = false; projectNameInput = if (projectId.isBlank()) "Mi proyecto" else projectName; showSaveProjectDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Exportar") },
                            leadingIcon = { Icon(Icons.Default.FileUpload, null) },
                            enabled = selectedVideo != null && !isExporting,
                            onClick = { showHeaderMenu = false; showExportDialog = true }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF343035)))

            if (showSaveProjectDialog) {
                AlertDialog(onDismissRequest = { showSaveProjectDialog = false }, title = { Text("Guardar proyecto") },
                    text = { OutlinedTextField(value = projectNameInput, onValueChange = { projectNameInput = it }, singleLine = true, label = { Text("Nombre del proyecto") }) },
                    confirmButton = { TextButton(onClick = {
                        val cleanName = projectNameInput.trim().ifBlank { "Mi proyecto" }
                        val id = projectId.ifBlank { "project_${System.currentTimeMillis()}" }
                        saveCurrentProject(id, cleanName); showSaveProjectDialog = false
                        notice = "Proyecto «$cleanName» guardado. El guardado automático está activado."
                    }) { Text("Guardar") } },
                    dismissButton = { TextButton(onClick = { showSaveProjectDialog = false }) { Text("Cancelar") } })
            }

            if (showProjectsDialog) {
                AlertDialog(onDismissRequest = { showProjectsDialog = false }, title = { Text("Mis proyectos") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (savedProjects.isEmpty()) Text("Todavía no hay proyectos guardados.", color = MutedColor)
                            savedProjects.forEach { project ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text("Actualizado: " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(project.updatedAt)), color = MutedColor, fontSize = 10.sp)
                                    }
                                    TextButton(onClick = { openSavedProject(project.id) }) { Text("Abrir") }
                                    IconButton(onClick = { NexaCutProjectStore.delete(context, project.id); savedProjects = NexaCutProjectStore.list(context) }) {
                                        Icon(Icons.Default.DeleteOutline, "Eliminar proyecto", tint = Color(0xFFFF7777))
                                    }
                                }
                                Divider(color = Color(0xFF303949))
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showProjectsDialog = false }) { Text("Cerrar") } },
                    dismissButton = { TextButton(onClick = { showProjectsDialog = false; selectedVideo = null; projectId = ""; projectName = "Mi proyecto"; overlayLayers = emptyList(); clips = emptyList(); selectedAudio = null; extraAudioPlayers.values.forEach { it.release() }; extraAudioPlayers.clear(); extraAudioTracks = emptyList(); selectedAudioTrackId = -1; nextAudioTrackId = 1 }) { Text("Nuevo proyecto") } })
            }

            if (showExportDialog) {
                AlertDialog(
                    onDismissRequest = { if (!isExporting) showExportDialog = false },
                    title = { Text(if (isExporting) "Exportando video" else "Exportar proyecto") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (isExporting) {
                                LinearProgressIndicator(progress = { exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
                                val elapsedSeconds = ((System.currentTimeMillis() - exportStartedAtMs) / 1000L).coerceAtLeast(0L)
                                val remainingSeconds = if (exportProgress >= 5) (elapsedSeconds * (100 - exportProgress) / exportProgress).coerceAtLeast(0L) else null
                                Text("$exportProgress% · Transcurrido: ${formatTime(elapsedSeconds * 1000L)}", color = MutedColor, fontSize = 12.sp)
                                Text(if (remainingSeconds != null) "Tiempo restante aproximado: ${formatTime(remainingSeconds * 1000L)}" else "Calculando tiempo restante…", color = MutedColor, fontSize = 11.sp)
                                Text("Mantén NexaCut abierto mientras se procesa.", color = MutedColor, fontSize = 11.sp)
                            } else {
                                Text("Elige la resolución del archivo MP4.", color = MutedColor)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = exportQuality == 720, onClick = { exportQuality = 720; exportBitrateMbps = 5 })
                                    Text("HD · 720p")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = exportQuality == 1080, onClick = { exportQuality = 1080; exportBitrateMbps = 12 })
                                    Text("Full HD · 1080p")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = exportQuality == 2160, onClick = { exportQuality = 2160; exportBitrateMbps = 35 })
                                    Text("Ultra HD · 4K (requiere un dispositivo compatible)")
                                }
                                Text("Tasa de bits", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = exportBitrateMbps == 5, onClick = { exportBitrateMbps = 5 })
                                    Text("5 Mbps", fontSize = 12.sp)
                                    RadioButton(selected = exportBitrateMbps == 8, onClick = { exportBitrateMbps = 8 })
                                    Text("8 Mbps", fontSize = 12.sp)
                                    RadioButton(selected = exportBitrateMbps == 12, onClick = { exportBitrateMbps = 12 })
                                    Text("12 Mbps", fontSize = 12.sp)
                                    RadioButton(selected = exportBitrateMbps == 35, onClick = { exportBitrateMbps = 35 })
                                    Text("35 Mbps", fontSize = 12.sp)
                                }
                                Text("Se exportarán los segmentos en su orden actual. La música añadida se incorporará como pista de fondo y puedes silenciar el audio original. Los textos e imágenes/stickers aún no se incrustan en esta primera fase.", color = MutedColor, fontSize = 11.sp)
                            }
                        }
                    },
                    confirmButton = {
                        if (!isExporting) TextButton(onClick = {
                            val source = selectedVideo
                            if (source != null) {
                                isExporting = true
                                exportProgress = 0
                                exportStartedAtMs = System.currentTimeMillis()
                                notice = "Preparando exportación MP4…"
                                context.getSharedPreferences("nexacut_diagnostics", android.content.Context.MODE_PRIVATE)
                                    .edit().putLong("export_started_at", System.currentTimeMillis()).commit()
                                isPlaying = false
                                releasePreviewForExport()
                                // Let Android reclaim preview/thumbnail objects before encoder allocation.
                                System.gc()
                                NexaCutExport.start(
                                    context = context,
                                    videoUri = source,
                                    clips = clips,
                                    overlayLayers = overlayLayers,
                                    audioUri = selectedAudio,
                                     extraAudioTracks = extraAudioTracks,
                                     musicSpeed = musicSpeed,
                                     musicPitch = musicPitch,
                                    muteOriginalAudio = originalAudioMuted,
                                    quality = exportQuality,
                                    bitrateMbps = exportBitrateMbps,
                                    brightness = colorBrightness,
                                    contrast = colorContrast,
                                    saturation = saturation,
                                    temperature = temperature,
                                    tint = tint,
                                    exposure = exposure,
                                    shadows = shadows,
                                    highlights = highlights,
                                    sharpness = sharpness,
                                    fade = fade,
                                    vignette = vignette,
                                    hue = hue,
                                    monochrome = monochromeEnabled,
                                    transitions = clipTransitions,
                                    onProgress = { exportProgress = it },
                                    onSuccess = { savedUri ->
                                        context.getSharedPreferences("nexacut_diagnostics", android.content.Context.MODE_PRIVATE)
                                            .edit().remove("export_started_at").apply()
                                        isExporting = false
                                        showExportDialog = false
                                        restorePreviewAfterExport(source)
                                        exportProgress = 100
                                        notice = "Video exportado correctamente a la galería."
                                        Toast.makeText(context, "MP4 guardado en Movies/NexaCut", Toast.LENGTH_LONG).show()
                                    },
                                    onFailure = { message ->
                                        context.getSharedPreferences("nexacut_diagnostics", android.content.Context.MODE_PRIVATE)
                                            .edit().remove("export_started_at").apply()
                                        isExporting = false
                                        showExportDialog = false
                                        restorePreviewAfterExport(source)
                                        notice = "Error al exportar: $message"
                                        Toast.makeText(context, "No se pudo exportar el video.", Toast.LENGTH_LONG).show()
                                    }
                                )
                            }
                        }) { Text("Comenzar exportación") }
                    },
                    dismissButton = {
                        if (!isExporting) TextButton(onClick = { showExportDialog = false }) { Text("Cancelar") }
                    }
                )
            }

            Spacer(Modifier.height(12.dp))
            // La vista previa conserva una proporción 16:9 y no se encoge
            // cuando se añaden pistas o paneles de edición.
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (selectedVideo == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Movie, null, tint = AccentColor, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Tu proyecto empieza aquí", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Importa un video para comenzar", color = MutedColor, fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { picker.launch(arrayOf("video/*")) }) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Añadir video")
                        }
                    }
                } else {
                    val transitionWindow = clipTransitions.mapNotNull { transition ->
                        val boundaryIndex = clips.indexOfFirst { it.id == transition.leftClipId }
                        if (boundaryIndex < 0 || clips.getOrNull(boundaryIndex + 1)?.id != transition.rightClipId) null else {
                            val boundary = clips.take(boundaryIndex + 1).sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }
                            val half = (transition.durationMs / 2L).coerceAtMost(minOf((clips[boundaryIndex].endMs - clips[boundaryIndex].startMs).coerceAtLeast(0L), (clips[boundaryIndex + 1].endMs - clips[boundaryIndex + 1].startMs).coerceAtLeast(0L)))
                            Triple(boundary - half, boundary + half, transition.type)
                        }
                    }.firstOrNull { timelinePosition in it.first..it.second }
                    val transitionProgress = transitionWindow?.let { window ->
                        ((timelinePosition - window.first).toFloat() / (window.second - window.first).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    } ?: 0f
                    AndroidView(
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            when (transitionWindow?.third) {
                                "Deslizar izquierda" -> translationX = size.width * (1f - transitionProgress) * 0.28f
                                "Deslizar derecha" -> translationX = -size.width * (1f - transitionProgress) * 0.28f
                                "Deslizar arriba" -> translationY = size.height * (1f - transitionProgress) * 0.28f
                                "Deslizar abajo" -> translationY = -size.height * (1f - transitionProgress) * 0.28f
                                "Zoom entrada" -> { scaleX = 0.82f + 0.18f * transitionProgress; scaleY = 0.82f + 0.18f * transitionProgress }
                                "Zoom salida" -> { scaleX = 1.18f - 0.18f * transitionProgress; scaleY = 1.18f - 0.18f * transitionProgress }
                                "Fundido cruzado" -> alpha = 0.45f + 0.55f * transitionProgress
                            }
                        },
                        factory = { viewContext ->
                            android.widget.FrameLayout(viewContext).apply {
                                clipChildren = true
                                clipToPadding = true
                                setBackgroundColor(android.graphics.Color.BLACK)
                                val texture = android.view.TextureView(viewContext)
                                addView(texture, android.widget.FrameLayout.LayoutParams(
                                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                                ))
                                // Attach once. Reattaching on every Compose update can recreate
                                // the output surface while the editor is being recomposed.
                                exoPlayer.setVideoTextureView(texture)
                            }
                        },
                        onRelease = { frame ->
                            (frame.getChildAt(0) as? android.view.TextureView)?.let {
                                exoPlayer.clearVideoTextureView(it)
                            }
                        }
                    )
                    if (transitionWindow != null && transitionWindow.second > transitionWindow.first) {
                        val midpoint = (transitionWindow.first + transitionWindow.second) / 2f
                        val alpha = if (timelinePosition <= midpoint) ((timelinePosition - transitionWindow.first) / (midpoint - transitionWindow.first).coerceAtLeast(1f)).coerceIn(0f, 1f) else ((transitionWindow.second - timelinePosition) / (transitionWindow.second - midpoint).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val overlayColor = when (transitionWindow.third) {
                            "Flash blanco" -> Color.White
                            "Fundido a negro" -> Color.Black
                            else -> Color.Transparent
                        }
                        if (overlayColor != Color.Transparent) Box(Modifier.fillMaxSize().background(overlayColor.copy(alpha = alpha)))
                    }
                    overlayLayers.forEach { layer ->
                        val previewLayer = layer.atKeyframeTime(timelinePosition)
                        if (currentPosition in layer.startMs..layer.endMs) {
                            if (previewLayer.isVideo && previewLayer.uri != null) {
                                OverlayVideoPreview(
                                    layer = previewLayer,
                                    currentPosition = currentPosition,
                                    isPlaying = isPlaying,
                                    modifier = Modifier.align(Alignment.TopStart)
                                        .offset(x = previewLayer.x.dp, y = previewLayer.y.dp)
                                        .size(previewLayer.size.dp)
                                        .graphicsLayer(rotationZ = previewLayer.rotation, alpha = previewLayer.opacity)
                                        .pointerInput(layer.id) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                overlayLayers = overlayLayers.map { item ->
                                                    if (item.id == layer.id) item.editAtKeyframeTime(timelinePosition, { frame -> frame.copy(x = (frame.x + dragAmount.x / density).coerceIn(0f, 320f), y = (frame.y + dragAmount.y / density).coerceIn(0f, 190f)) }, { base -> base.copy(x = (base.x + dragAmount.x / density).coerceIn(0f, 320f), y = (base.y + dragAmount.y / density).coerceIn(0f, 190f)) }) else item
                                                }
                                            }
                                        }
                                )
                            } else if (previewLayer.emoji != null) {
                                Text(previewLayer.emoji, fontSize = previewLayer.size.sp, modifier = Modifier.align(Alignment.TopStart).offset(x = previewLayer.x.dp, y = previewLayer.y.dp).graphicsLayer(rotationZ = previewLayer.rotation, alpha = previewLayer.opacity).pointerInput(layer.id) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        overlayLayers = overlayLayers.map { item -> if (item.id == layer.id) item.editAtKeyframeTime(timelinePosition, { frame -> frame.copy(x = (frame.x + dragAmount.x / density).coerceIn(0f, 320f), y = (frame.y + dragAmount.y / density).coerceIn(0f, 190f)) }, { base -> base.copy(x = (base.x + dragAmount.x / density).coerceIn(0f, 320f), y = (base.y + dragAmount.y / density).coerceIn(0f, 190f)) }) else item }
                                    }
                                })
                            } else if (previewLayer.uri != null) {
                                val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, previewLayer.uri) {
                                    value = withContext(Dispatchers.IO) {
                                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                        context.contentResolver.openInputStream(previewLayer.uri!!)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                                        var sample = 1
                                        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                                        val options = BitmapFactory.Options().apply {
                                            inSampleSize = sample
                                            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                                        }
                                        context.contentResolver.openInputStream(previewLayer.uri!!)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
                                    }
                                }
                                bitmap?.let { image ->
                                    Image(bitmap = image, contentDescription = previewLayer.label, contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.TopStart).offset(x = previewLayer.x.dp, y = previewLayer.y.dp).size(previewLayer.size.dp).graphicsLayer(rotationZ = previewLayer.rotation, alpha = previewLayer.opacity).pointerInput(layer.id) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            overlayLayers = overlayLayers.map { item -> if (item.id == layer.id) item.editAtKeyframeTime(timelinePosition, { frame -> frame.copy(x = (frame.x + dragAmount.x / density).coerceIn(0f, 320f), y = (frame.y + dragAmount.y / density).coerceIn(0f, 190f)) }, { base -> base.copy(x = (base.x + dragAmount.x / density).coerceIn(0f, 320f), y = (base.y + dragAmount.y / density).coerceIn(0f, 190f)) }) else item }
                                        }
                                    })
                                }
                            }
                        }
                    }
                    if (overlayText.isNotBlank() && currentPosition in textStartMs..textEndMs) {
                        Text(
                            text = overlayText,
                            color = textColor,
                            fontSize = textSize.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                shadow = if (textShadow) Shadow(Color.Black, Offset(2f, 3f), 6f) else null
                            ),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = textOffsetX.dp, y = textOffsetY.dp)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        textOffsetX = (textOffsetX + dragAmount.x / density).coerceIn(0f, 300f)
                                        textOffsetY = (textOffsetY + dragAmount.y / density).coerceIn(0f, 180f)
                                    }
                                }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = {
                        if (exoPlayer.isPlaying) { exoPlayer.pause(); audioPlayer.pause() }
                        else {
                            if (exoPlayer.playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                            exoPlayer.play()
                            if (selectedAudio != null) {
                                val target = currentPosition.coerceAtLeast(0L)
                                val limit = audioPlayer.duration.takeIf { it > 0L } ?: target
                                audioPlayer.seekTo(target.coerceAtMost(limit))
                                audioPlayer.play()
                            }
                        }
                        isPlaying = exoPlayer.isPlaying
                    },
                    enabled = selectedVideo != null,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Reproducir o pausar",
                        tint = if (selectedVideo != null) AccentColor else MutedColor,
                        modifier = Modifier.size(30.dp))
                }
                Text(formatTime(timelinePosition), color = Color.White, fontSize = 11.sp)
                Slider(
                    value = if (timelineDuration > 0L) (timelinePosition.toFloat() / timelineDuration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { fraction ->
                        if (timelineDuration > 0L) {
                            val target = (fraction * timelineDuration).toLong().coerceIn(0L, timelineDuration)
                            if (clips.isNotEmpty()) {
                                var remaining = target
                                var targetIndex = clips.lastIndex
                                var localPosition = 0L
                                for (i in clips.indices) {
                                    val length = (clips[i].endMs - clips[i].startMs).coerceAtLeast(0L)
                                    if (remaining < length || i == clips.lastIndex) {
                                        targetIndex = i
                                        localPosition = remaining.coerceIn(0L, length)
                                        break
                                    }
                                    remaining -= length
                                }
                                selectedClipIndex = targetIndex
                                currentPosition = clips[targetIndex].startMs + localPosition
                                exoPlayer.seekTo(targetIndex, localPosition)
                                exoPlayer.pause()
                            } else {
                                currentPosition = target
                                exoPlayer.seekTo(target)
                            }
                            if (selectedAudio != null) {
                                val limit = audioPlayer.duration.takeIf { it > 0L } ?: target
                                audioPlayer.seekTo(target.coerceAtMost(limit))
                            }
                        }
                    },
                    enabled = selectedVideo != null && timelineDuration > 0L,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(formatTime(timelineDuration), color = MutedColor, fontSize = 11.sp)
            }

            // El espacio de edición puede desplazarse sin mover ni tapar la vista previa.
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("LÍNEA DE TIEMPO", color = MutedColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${clips.size} clip(s)", color = AccentColor, fontSize = 11.sp)
            }
            Spacer(Modifier.height(7.dp))
            Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                Text("CLIPS DE VÍDEO", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val density = LocalDensity.current
                    val minWidth = maxWidth
                    val scaledWidth = with(density) { (timelineDuration / 1000f * 24f).dp }
                    val trackWidth = if (scaledWidth > minWidth) scaledWidth else minWidth
                    val playheadX = if (timelineDuration > 0L) trackWidth * (timelinePosition.toFloat() / timelineDuration.toFloat()).coerceIn(0f, 1f) else 0.dp
                    Box(Modifier.fillMaxWidth().horizontalScroll(timelineScrollState)) {
                        Box(Modifier.width(trackWidth).height(78.dp)) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                                clips.forEachIndexed { index, clip ->
                                    val clipLength = (clip.endMs - clip.startMs).coerceAtLeast(0L)
                                    val isSelected = selectedClipIndex == index
                                    val clipWidth = if (timelineDuration > 0L) trackWidth * (clipLength.toFloat() / timelineDuration.toFloat()) else 1.dp
                                    Box(
                                        Modifier.width(clipWidth.coerceAtLeast(1.dp)).fillMaxHeight()
                                            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) Color(0xFFD6B779) else Color(0xFF555158))
                                            .background(Color(0xFF101620))
                                    ) {
                                        selectedVideo?.let { uri ->
                                            ClipFilmstrip(uri = uri, startMs = clip.startMs, endMs = clip.endMs, modifier = Modifier.fillMaxSize())
                                        }
                                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                                            Text("Clip ${index + 1} · ${formatTime(clipLength)}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                        if (isSelected) {
                                            Box(Modifier.align(Alignment.TopStart).padding(3.dp).background(Color(0xFFD6B779), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                                                Text("SELECCIONADO", color = Color(0xFF171512), fontSize = 7.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Box(Modifier.matchParentSize().pointerInput(index, clips, multiSelectMode, selectedClipIndices) {
                                            detectTapGestures(
                                                onTap = {
                                                    if (multiSelectMode) {
                                                        selectedClipIndices = if (index in selectedClipIndices) selectedClipIndices - index else selectedClipIndices + index
                                                    } else {
                                                        selectedClipIndex = index
                                                        exoPlayer.seekTo(index, 0L)
                                                        exoPlayer.pause()
                                                        currentPosition = clip.startMs
                                                    }
                                                },
                                                onLongPress = {
                                                    multiSelectMode = true
                                                    selectedClipIndices = selectedClipIndices + index
                                                    selectedClipIndex = index
                                                }
                                            )
                                        })
                                    }
                                }
                            }
                            if (clips.isNotEmpty()) {
                                Box(Modifier.offset(x = (playheadX - 1.dp).coerceAtLeast(0.dp)).width(2.dp).fillMaxHeight().background(Color(0xFFFF4055)))
                            }
                        }
                    }
                }
                if (clips.size > 1) {
                    Spacer(Modifier.height(5.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        clips.zipWithNext().forEachIndexed { index, pair ->
                            val active = clipTransitions.firstOrNull { it.leftClipId == pair.first.id && it.rightClipId == pair.second.id }
                            AssistChip(
                                onClick = { selectedTransitionIndex = index; selectedTool = "Efectos"; notice = "Unión ${index + 1} seleccionada para editar." },
                                label = { Text(if (active == null) "＋ Unión ${index + 1}" else "✦ ${index + 1}: ${active.type}", fontSize = 9.sp) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (selectedTransitionIndex == index && selectedTool == "Efectos") Color(0xFF51442C) else Color(0xFF29272A),
                                    labelColor = Color(0xFFF5F1E8)
                                )
                            )
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("00:00", color = MutedColor, fontSize = 9.sp)
                    Text(formatTime(timelineDuration), color = MutedColor, fontSize = 9.sp)
                }
                Spacer(Modifier.height(4.dp))

                // Each overlay is displayed on its own aligned lane, like a multitrack editor.
                overlayLayers.forEach { layer ->
                    TimelineLayerTrack(
                        label = layer.label,
                        color = when {
                            layer.isVideo -> Color(0xFF673AB7)
                            layer.emoji != null -> Color(0xFFB7791F)
                            else -> Color(0xFF247C83)
                        },
                        ranges = mapToTimelineRanges(layer.startMs, minOf(layer.endMs, if (layer.isVideo) layer.startMs + layer.sourceDurationMs else layer.endMs)),
                        durationMs = timelineDuration,
                        scrollState = timelineScrollState,
                        selected = selectedLayerId == layer.id,
                        onClick = { selectedLayerId = layer.id; selectedTool = "Capas"; notice = "Capa seleccionada: ${layer.label}. Puedes recortarla, dividirla o eliminarla." }
                    )
                }
                if (overlayText.isNotBlank()) {
                    TimelineLayerTrack(
                        label = overlayText,
                        color = Color(0xFFE3AD16),
                        ranges = mapToTimelineRanges(textStartMs, textEndMs),
                        durationMs = timelineDuration,
                        scrollState = timelineScrollState,
                        selected = selectedTool == "Texto",
                        onClick = { selectedTool = "Texto" }
                    )
                }
                if (selectedAudio != null) {
                    TimelineLayerTrack(
                        label = audioName.ifBlank { "Audio" },
                        color = Color(0xFF287C58),
                        ranges = listOf(0L to timelineDuration),
                        durationMs = timelineDuration,
                        scrollState = timelineScrollState,
                        selected = false,
                        onClick = { selectedTool = "Audio" }
                    )
                }

                val timelineSelectedLayer = overlayLayers.firstOrNull { it.id == selectedLayerId }
                if (timelineSelectedLayer != null) {
                    Divider(color = Color(0xFF394252), thickness = 1.dp)
                    Text("EDICIÓN DE CAPA · ${timelineSelectedLayer.label}", color = Color(0xFFB58BFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("RECORTE DE LA CAPA", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    RangeSlider(
                        value = (timelineSelectedLayer.startMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()) / videoDuration.coerceAtLeast(1L))..
                            (timelineSelectedLayer.endMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()) / videoDuration.coerceAtLeast(1L)),
                        onValueChange = { range ->
                            val start = (range.start * videoDuration).toLong()
                            val end = (range.endInclusive * videoDuration).toLong()
                            overlayLayers = overlayLayers.map { if (it.id == timelineSelectedLayer.id) it.copy(startMs = start, endMs = end) else it }
                        },
                        valueRange = 0f..1f,
                        enabled = videoDuration > 0L
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(timelineSelectedLayer.startMs), color = MutedColor, fontSize = 9.sp)
                        Text(formatTime(timelineSelectedLayer.endMs), color = MutedColor, fontSize = 9.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            val cutAt = sourceTimeAtTimelinePosition(timelinePosition)
                            val active = overlayLayers.firstOrNull { it.id == selectedLayerId }
                            if (active != null && cutAt > active.startMs + 250L && cutAt < active.endMs - 250L) {
                                undoOverlayLayers = overlayLayers.toList()
                                val first = active.copy(endMs = cutAt)
                                val second = active.copy(id = nextLayerId, label = active.label + " (2)", startMs = cutAt)
                                overlayLayers = overlayLayers.map { if (it.id == active.id) first else it } + second
                                selectedLayerId = second.id
                                nextLayerId++
                                notice = "Capa dividida en dos partes independientes."
                            } else notice = "Coloca el cabezal dentro de la capa para dividirla."
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Icon(Icons.Default.ContentCut, null, modifier = Modifier.size(14.dp)); Text("Dividir", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = {
                            val active = overlayLayers.firstOrNull { it.id == selectedLayerId }
                            if (active != null) {
                                undoOverlayLayers = overlayLayers.toList()
                                overlayLayers = overlayLayers.filterNot { it.id == active.id }
                                selectedLayerId = -1
                                notice = "Capa eliminada. Puedes recuperarla con Deshacer."
                            }
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Icon(Icons.Default.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(14.dp)); Text("Eliminar", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = {
                            undoOverlayLayers?.let { previous ->
                                overlayLayers = previous
                                selectedLayerId = previous.lastOrNull()?.id ?: -1
                                undoOverlayLayers = null
                                notice = "Se restauró la capa eliminada o dividida."
                            }
                        }, enabled = undoOverlayLayers != null, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Icon(Icons.Default.Undo, null, modifier = Modifier.size(14.dp)); Text("Deshacer", fontSize = 10.sp)
                        }
                    }
                }
                if (selectedTool == "Cortar") {
                    Column(Modifier.fillMaxWidth().background(Color(0xFF121214), RoundedCornerShape(12.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("HERRAMIENTAS DE CORTE", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                multiSelectMode = !multiSelectMode
                                if (!multiSelectMode) selectedClipIndices = emptySet()
                                notice = if (multiSelectMode) "Selección múltiple activada. Toca o mantén pulsados clips para seleccionarlos." else "Selección múltiple desactivada."
                            }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text(if (multiSelectMode) "Terminar selección" else "Selección múltiple", fontSize = 10.sp)
                            }
                            OutlinedButton(onClick = {
                                val target = clips.getOrNull(selectedClipIndex)
                                if (target != null) {
                                    undoHistory = (undoHistory + listOf(clips.toList())).takeLast(100)
                                    redoHistory = emptyList()
                                    undoClips = clips.toList()
                                    undoSelectedClipIndex = selectedClipIndex
                                    val updated = clips.toMutableList()
                                    updated.add(selectedClipIndex + 1, target.copy(id = nextClipId))
                                    nextClipId++
                                    clips = updated
                                    loadPlaylist(updated, selectedClipIndex + 1, 0L)
                                    notice = "Clip duplicado."
                                }
                            }, enabled = clips.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text("Duplicar", fontSize = 10.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                val i = selectedClipIndex
                                val clip = clips.getOrNull(i)
                                if (clip != null && currentPosition > clip.startMs + 250L && currentPosition < clip.endMs - 250L) {
                                    undoClips = clips.toList()
                                    undoSelectedClipIndex = i
                                    val updated = clips.toMutableList()
                                    updated[i] = clip.copy(endMs = currentPosition)
                                    clips = updated
                                    loadPlaylist(updated, i, (currentPosition - clip.startMs).coerceAtLeast(0L))
                                    notice = "Se recortó el final del clip hasta el cabezal."
                                } else notice = "Coloca el cabezal dentro del clip para recortar su final."
                            }, enabled = clips.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text("Cortar final aquí", fontSize = 9.sp)
                            }
                            OutlinedButton(onClick = {
                                val i = selectedClipIndex
                                val clip = clips.getOrNull(i)
                                if (clip != null && currentPosition > clip.startMs + 250L && currentPosition < clip.endMs - 250L) {
                                    undoClips = clips.toList()
                                    undoSelectedClipIndex = i
                                    val updated = clips.toMutableList()
                                    updated[i] = clip.copy(startMs = currentPosition)
                                    clips = updated
                                    loadPlaylist(updated, i, 0L)
                                    notice = "Se recortó el inicio del clip desde el cabezal."
                                } else notice = "Coloca el cabezal dentro del clip para recortar su inicio."
                            }, enabled = clips.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text("Cortar inicio aquí", fontSize = 9.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                val i = selectedClipIndex
                                if (i in 0 until clips.lastIndex) {
                                    val left = clips[i]
                                    val right = clips[i + 1]
                                    if (left.endMs == right.startMs) {
                                        undoClips = clips.toList()
                                        undoSelectedClipIndex = i
                                        val updated = clips.toMutableList()
                                        updated[i] = left.copy(endMs = right.endMs)
                                        updated.removeAt(i + 1)
                                        clips = updated
                                        clipTransitions = clipTransitions.filterNot { it.leftClipId == left.id && it.rightClipId == right.id }
                                        loadPlaylist(updated, i, (currentPosition - left.startMs).coerceIn(0L, left.endMs - left.startMs))
                                        notice = "Los dos segmentos contiguos se combinaron."
                                    } else notice = "Solo se pueden combinar clips consecutivos contiguos en el vídeo original."
                                } else notice = "Selecciona un clip que tenga otro a su derecha."
                            }, enabled = selectedClipIndex in 0 until clips.lastIndex, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text("Combinar siguiente", fontSize = 9.sp)
                            }
                            OutlinedButton(onClick = {
                                val indices = selectedClipIndices.filter { it in clips.indices }.sorted()
                                if (indices.isNotEmpty() && indices.size < clips.size) {
                                    undoClips = clips.toList()
                                    undoSelectedClipIndex = selectedClipIndex
                                    val updated = clips.filterIndexed { index, _ -> index !in indices }
                                    clips = updated
                                    selectedClipIndex = selectedClipIndex.coerceAtMost(updated.lastIndex)
                                    selectedClipIndices = emptySet()
                                    multiSelectMode = false
                                    loadPlaylist(updated, selectedClipIndex, 0L)
                                    notice = "${indices.size} clip(s) eliminados."
                                } else notice = "Selecciona varios clips; debe quedar al menos uno."
                            }, enabled = selectedClipIndices.isNotEmpty() && selectedClipIndices.size < clips.size, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                                Text("Eliminar selección", fontSize = 9.sp)
                            }
                        }
                        if (multiSelectMode) Text("${selectedClipIndices.size} clip(s) seleccionados · toca otros clips para añadirlos.", color = AccentColor, fontSize = 9.sp)
                        OutlinedButton(onClick = {
                            val clip = clips.getOrNull(selectedClipIndex)
                            if (clip != null && clip.endMs - clip.startMs >= 900L) {
                                undoClips = clips.toList()
                                undoSelectedClipIndex = selectedClipIndex
                                val duration = clip.endMs - clip.startMs
                                val a = clip.startMs + duration / 3L
                                val b = clip.startMs + duration * 2L / 3L
                                val updated = clips.toMutableList()
                                updated.removeAt(selectedClipIndex)
                                updated.add(selectedClipIndex, clip.copy(id = nextClipId + 2, startMs = b, speed = 2f))
                                updated.add(selectedClipIndex, clip.copy(id = nextClipId + 1, startMs = a, endMs = b, speed = 0.5f))
                                updated.add(selectedClipIndex, clip.copy(endMs = a, speed = 1f))
                                nextClipId += 3
                                clips = updated
                                loadPlaylist(updated, selectedClipIndex, 0L)
                                notice = "Curva de velocidad aplicada: normal, lenta y rápida. Ajusta cada tramo por separado."
                            } else notice = "El clip debe durar al menos 0.9 segundos para crear una curva."
                        }, enabled = clips.getOrNull(selectedClipIndex)?.let { it.endMs - it.startMs >= 900L } == true, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 5.dp)) {
                            Text("Curva de velocidad · normal → lenta → rápida", fontSize = 10.sp)
                        }
                val speedClip = clips.getOrNull(selectedClipIndex)
                if (speedClip != null) {
                    Text("VELOCIDAD DEL CLIP · ${String.format(Locale.US, "%.2f", speedClip.speed)}×", color = AccentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Slider(value = speedClip.speed, onValueChange = { value ->
                        val updated = clips.toMutableList()
                        updated[selectedClipIndex] = speedClip.copy(speed = value)
                        clips = updated
                        exoPlayer.playbackParameters = PlaybackParameters(value)
                    }, valueRange = 0.125f..16f)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("0.125× cámara lenta", color = MutedColor, fontSize = 9.sp)
                        Text("16× rápido", color = MutedColor, fontSize = 9.sp)
                    }
                }
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val clip = clips.getOrNull(selectedClipIndex)
                            if (clip != null) {
                                val cut = currentPosition
                                if (cut > clip.startMs + 300L && cut < clip.endMs - 300L) {
                                    val updated = clips.toMutableList()
                                    updated.removeAt(selectedClipIndex)
                                    updated.add(selectedClipIndex, VideoClip(nextClipId, cut, clip.endMs))
                                    updated.add(selectedClipIndex, VideoClip(clip.id, clip.startMs, cut))
                                    clips = updated
                                    nextClipId += 1
                                    loadPlaylist(updated, selectedClipIndex, cut - clip.startMs)
                                    notice = "Clip dividido en dos segmentos."
                                } else notice = "Coloca el cabezal dentro del clip, no en los extremos."
                            }
                        },
                        enabled = clips.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Icon(Icons.Default.ContentCut, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Dividir", fontSize = 11.sp)
                    }

                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (clips.size > 1 && selectedClipIndex in clips.indices) {
                                undoClips = clips.toList()
                                undoSelectedClipIndex = selectedClipIndex
                                val updated = clips.toMutableList()
                                updated.removeAt(selectedClipIndex)
                                val newIndex = selectedClipIndex.coerceAtMost(updated.lastIndex)
                                clips = updated
                                loadPlaylist(updated, newIndex, 0L)
                                notice = "Segmento eliminado. Puedes recuperarlo con Deshacer."
                            } else {
                                notice = "Debe quedar al menos un segmento en la línea de tiempo."
                            }
                        },
                        enabled = clips.size > 1,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Eliminar", fontSize = 11.sp, color = Color(0xFFFF8A80))
                    }
                    OutlinedButton(
                        onClick = {
                            val previous = undoHistory.lastOrNull()
                            if (previous != null) {
                                redoHistory = (redoHistory + listOf(clips.toList())).takeLast(100)
                                undoHistory = undoHistory.dropLast(1)
                                val restoreIndex = selectedClipIndex.coerceIn(0, (previous.size - 1).coerceAtLeast(0))
                                clips = previous
                                loadPlaylist(previous, restoreIndex, 0L)
                                selectedClipIndex = restoreIndex
                                undoClips = undoHistory.lastOrNull()
                                notice = "Cambio deshecho."
                            }
                        },
                        enabled = undoHistory.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Default.Undo, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Deshacer", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val next = redoHistory.lastOrNull()
                            if (next != null) {
                                undoHistory = (undoHistory + listOf(clips.toList())).takeLast(100)
                                redoHistory = redoHistory.dropLast(1)
                                val restoreIndex = selectedClipIndex.coerceIn(0, (next.size - 1).coerceAtLeast(0))
                                clips = next
                                loadPlaylist(next, restoreIndex, 0L)
                                selectedClipIndex = restoreIndex
                                undoClips = undoHistory.lastOrNull()
                                notice = "Cambio rehecho."
                            }
                        },
                        enabled = redoHistory.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Default.Redo, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rehacer", fontSize = 11.sp)
                    }
                }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (selectedClipIndex > 0) {
                                val updated = clips.toMutableList()
                                val item = updated.removeAt(selectedClipIndex)
                                val newIndex = selectedClipIndex - 1
                                clips = updated
                                loadPlaylist(updated, newIndex)
                                notice = "Clip movido hacia la izquierda."
                            }
                        },
                        enabled = selectedClipIndex > 0,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Icon(Icons.Default.ArrowBack, null); Text("Mover", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            if (selectedClipIndex < clips.lastIndex) {
                                val updated = clips.toMutableList()
                                val item = updated.removeAt(selectedClipIndex)
                                val newIndex = selectedClipIndex + 1
                                clips = updated
                                loadPlaylist(updated, newIndex)
                                notice = "Clip movido hacia la derecha."
                            }
                        },
                        enabled = selectedClipIndex < clips.lastIndex,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Icon(Icons.Default.ArrowForward, null); Text("Mover", fontSize = 11.sp) }
                }
            }

            Spacer(Modifier.height(9.dp))
            Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("PISTA DE AUDIO", color = MutedColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                        Icon(Icons.Default.LibraryMusic, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (selectedAudio == null) "Añadir música" else "Cambiar")
                    }
                }
                if (selectedAudio == null) {
                    Text("Añade música o una grabación para acompañar tu video.", color = MutedColor, fontSize = 11.sp)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AudioFile, null, tint = AccentColor)
                        Spacer(Modifier.width(7.dp))
                        Text(audioName, color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            audioPlayer.pause()
                            audioPlayer.clearMediaItems()
                            selectedAudio = null
                            audioName = ""
                            audioDuration = 0L
                            notice = "Pista de audio eliminada."
                        }) { Icon(Icons.Default.DeleteOutline, "Quitar audio", tint = MutedColor) }
                    }
                    Text("VOLUMEN DE MÚSICA", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VolumeDown, null, tint = MutedColor)
                        Slider(value = audioVolume, onValueChange = { audioVolume = it }, modifier = Modifier.weight(1f))
                        Text("${(audioVolume * 100).toInt()}%", color = Color.White, fontSize = 10.sp)
                    }
                    Text("VELOCIDAD DE MÚSICA · ${String.format(Locale.US, "%.2f", musicSpeed)}×", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Slider(value = musicSpeed, onValueChange = { musicSpeed = it }, valueRange = 0.5f..2f)
                    Text("TONO · ${String.format(Locale.US, "%.2f", musicPitch)}×", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Slider(value = musicPitch, onValueChange = { musicPitch = it }, valueRange = 0.5f..2f)
                    Text("La velocidad y el tono se aplican a la previsualización y al MP4 exportado.", color = MutedColor, fontSize = 9.sp)
                    Text("MEZCLA DE SONIDO · MONITORIZACIÓN", color = AccentColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("Graves · ${(bassLevel * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                    Slider(value = bassLevel, onValueChange = { bassLevel = it }, valueRange = -1f..1f)
                    Text("Medios · ${(midLevel * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                    Slider(value = midLevel, onValueChange = { midLevel = it }, valueRange = -1f..1f)
                    Text("Agudos · ${(trebleLevel * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                    Slider(value = trebleLevel, onValueChange = { trebleLevel = it }, valueRange = -1f..1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = noiseSuppressionEnabled, onCheckedChange = { noiseSuppressionEnabled = it })
                        Text("Reducción de ruido (vista previa)", color = MutedColor, fontSize = 10.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { extraAudioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Add, null); Text("Otra pista", fontSize = 10.sp) }
                        OutlinedButton(onClick = {
                            val videoUri = selectedVideo
                            if (videoUri != null && videoDuration > 0L && extraAudioTracks.none { it.name == "Audio separado del video" }) {
                                val track = AudioTrackClip(nextAudioTrackId, videoUri, "Audio separado del video", 0L, 0L, videoDuration)
                                extraAudioTracks = extraAudioTracks + track; selectedAudioTrackId = track.id; nextAudioTrackId++
                                val player = ExoPlayer.Builder(context).build(); player.setMediaItem(MediaItem.fromUri(videoUri)); player.prepare(); player.pause(); extraAudioPlayers[track.id] = player
                                originalAudioMuted = true; exoPlayer.volume = 0f
                                coroutineScope.launch(Dispatchers.IO) {
                                    val waveform = decodeAudioWaveform(context, videoUri)
                                    withContext(Dispatchers.Main) { extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(waveform = waveform) else it }; notice = "Audio del video separado en una pista independiente." }
                                }
                            } else notice = "Importa un video primero o ya separaste su audio."
                        }, modifier = Modifier.weight(1f), enabled = selectedVideo != null) { Icon(Icons.Default.ContentCut, null); Text("Separar audio", fontSize = 10.sp) }
                    }
                    Text("${extraAudioTracks.size} pistas extra", color = MutedColor, fontSize = 10.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = originalAudioMuted, onCheckedChange = {
                            originalAudioMuted = it
                            exoPlayer.volume = if (it) 0f else 1f
                            notice = if (it) "Sonido original silenciado." else "Sonido original activado."
                        })
                        Text("Silenciar audio original del video", color = MutedColor, fontSize = 10.sp)
                    }
                    Text("Audio: ${formatTime(audioPlayer.currentPosition.coerceAtLeast(0L))} / ${formatTime(audioDuration)}", color = MutedColor, fontSize = 9.sp)
                }
            }

            if (extraAudioTracks.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("PISTAS DE AUDIO ADICIONALES", color = AccentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text("${extraAudioTracks.size} pistas", color = MutedColor, fontSize = 9.sp) }
                    extraAudioTracks.forEach { track ->
                        val selected = selectedAudioTrackId == track.id
                        Column(Modifier.fillMaxWidth().border(if (selected) 1.dp else 0.dp, if (selected) AccentColor else Color.Transparent, RoundedCornerShape(9.dp)).background(Color(0xFF202B3B), RoundedCornerShape(9.dp)).padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.GraphicEq, null, tint = AccentColor, modifier = Modifier.size(18.dp))
                                Text(track.name, color = Color.White, fontSize = 10.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 6.dp).clickable { selectedAudioTrackId = track.id })
                                Text("${formatTime(track.timelineStartMs)} · ${formatTime(track.durationMs)}", color = MutedColor, fontSize = 9.sp)
                                IconButton(onClick = { extraAudioPlayers.remove(track.id)?.release(); extraAudioTracks = extraAudioTracks.filterNot { it.id == track.id }; if (selectedAudioTrackId == track.id) selectedAudioTrackId = -1 }) { Icon(Icons.Default.DeleteOutline, "Eliminar pista", tint = MutedColor) }
                            }
                            Canvas(Modifier.fillMaxWidth().height(42.dp).background(Color(0xFF111925), RoundedCornerShape(6.dp)) .clickable { selectedAudioTrackId = track.id }
                                .pointerInput(track.id, track.durationMs) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val delta = (dragAmount.x / size.width.coerceAtLeast(1) * track.durationMs).toLong()
                                        val proposed = (track.timelineStartMs + delta).coerceIn(0L, timelineDuration)
                                        val nearestBeat = audioBeatMarkers.minByOrNull { kotlin.math.abs(it - proposed) }
                                        val snapped = if (nearestBeat != null && kotlin.math.abs(nearestBeat - proposed) <= 140L) nearestBeat else proposed
                                        extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(timelineStartMs = snapped) else it }
                                    }
                                }) {
                                val values = track.waveform
                                if (values.isNotEmpty()) {
                                    val step = size.width / values.size
                                    values.forEachIndexed { index, value ->
                                        val barHeight = value.coerceIn(0.04f, 1f) * size.height * 0.88f
                                        drawLine(Color(0xFF35C7A0), Offset(index * step + step / 2f, (size.height - barHeight) / 2f), Offset(index * step + step / 2f, (size.height + barHeight) / 2f), strokeWidth = maxOf(1.5f, step * 0.55f))
                                    }
                                } else {
                                    repeat(48) { index ->
                                        val barHeight = (0.15f + ((index * 37 % 23) / 30f)) * size.height
                                        drawLine(Color(0xFF365D68), Offset(index * size.width / 48f, (size.height - barHeight) / 2f), Offset(index * size.width / 48f, (size.height + barHeight) / 2f), strokeWidth = 2f)
                                    }
                                }
                                audioBeatMarkers.filter { it >= track.timelineStartMs && it <= track.timelineStartMs + track.durationMs }.forEach { marker ->
                                    val x = ((marker - track.timelineStartMs).toFloat() / track.durationMs.coerceAtLeast(1L)) * size.width
                                    drawLine(Color(0xFFFFC857), Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                TextButton(onClick = {
                                    selectedAudioTrackId = track.id
                                    val wave = track.waveform
                                    val avg = wave.average().toFloat()
                                    val threshold = maxOf(0.16f, avg * 1.65f)
                                    val peaks = wave.indices.filter { i ->
                                        wave[i] >= threshold && wave[i] >= (wave.getOrNull(i - 1) ?: 0f) && wave[i] >= (wave.getOrNull(i + 1) ?: 0f)
                                    }.fold(mutableListOf<Int>()) { acc, i ->
                                        if (acc.isEmpty() || (i - acc.last()) * track.durationMs / wave.size >= 250L) acc.add(i)
                                        acc
                                    }
                                    audioBeatMarkers = peaks.map { track.timelineStartMs + it * track.durationMs / wave.size }
                                    notice = "Detectados ${peaks.size} picos rítmicos aproximados. Úsalos como guía de corte."
                                }) { Text("Detectar ritmo", fontSize = 9.sp) }
                                TextButton(onClick = { extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(timelineStartMs = (it.timelineStartMs - 500L).coerceAtLeast(0L)) else it } }) { Text("−0.5s", fontSize = 9.sp) }
                                TextButton(onClick = { extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(timelineStartMs = (it.timelineStartMs + 500L).coerceAtMost(timelineDuration)) else it } }) { Text("+0.5s", fontSize = 9.sp) }
                                TextButton(onClick = { extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(timelineStartMs = currentPosition.coerceAtMost(timelineDuration)) else it } }) { Text("Al cabezal", fontSize = 9.sp) }
                                TextButton(onClick = {
                                    if (timelinePosition > track.timelineStartMs && timelinePosition < track.timelineStartMs + track.durationMs) {
                                        val left = timelinePosition - track.timelineStartMs; val right = track.durationMs - left
                                        val first = track.copy(durationMs = left, fadeOutMs = minOf(track.fadeOutMs, left))
                                        val second = track.copy(id = nextAudioTrackId, timelineStartMs = timelinePosition, sourceStartMs = track.sourceStartMs + left, durationMs = right, fadeInMs = 0L)
                                        extraAudioTracks = extraAudioTracks.flatMap { if (it.id == track.id) listOf(first, second) else listOf(it) }; nextAudioTrackId++; selectedAudioTrackId = second.id
                                        val player = ExoPlayer.Builder(context).build(); player.setMediaItem(MediaItem.fromUri(track.uri)); player.prepare(); player.pause(); extraAudioPlayers[second.id] = player
                                    } else notice = "Coloca el cabezal dentro del fragmento para dividirlo."
                                }) { Text("Dividir", fontSize = 9.sp) }
                            }
                            if (selected) {
                                val trackElapsed = (timelinePosition - track.timelineStartMs).coerceIn(0L, track.durationMs)
                                val hasVolumeKeyframe = track.volumeKeyframes.any { kotlin.math.abs(it.offsetMs - trackElapsed) <= 80L }
                                Text("VOLUMEN · ${(track.volumeAt(trackElapsed) * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                                Slider(value = track.volumeAt(trackElapsed), onValueChange = { value -> extraAudioTracks = extraAudioTracks.map { item -> if (item.id == track.id) { if (item.volumeKeyframes.isEmpty()) item.copy(volume = value) else item.copy(volumeKeyframes = (item.volumeKeyframes.filterNot { kotlin.math.abs(it.offsetMs - trackElapsed) <= 80L } + AudioVolumeKeyframe(trackElapsed, value)).sortedBy { it.offsetMs }) } else item } }, valueRange = 0f..1f)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = {
                                        val frame = AudioVolumeKeyframe(trackElapsed, track.volumeAt(trackElapsed))
                                        extraAudioTracks = extraAudioTracks.map { item -> if (item.id == track.id) item.copy(volumeKeyframes = (item.volumeKeyframes.filterNot { kotlin.math.abs(it.offsetMs - trackElapsed) <= 80L } + frame).sortedBy { it.offsetMs }) else item }
                                        notice = "Punto de volumen guardado en ${formatTime(timelinePosition)}."
                                    }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Añadir punto", fontSize = 9.sp) }
                                    OutlinedButton(onClick = {
                                        extraAudioTracks = extraAudioTracks.map { item -> if (item.id == track.id) item.copy(volumeKeyframes = item.volumeKeyframes.filterNot { kotlin.math.abs(it.offsetMs - trackElapsed) <= 80L }) else item }
                                    }, enabled = hasVolumeKeyframe, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Quitar punto", fontSize = 9.sp) }
                                }
                                Text("AUTOMATIZACIÓN · ${track.volumeKeyframes.size} puntos · interpolación suave en vista previa", color = Color(0xFFB58BFF), fontSize = 9.sp)
                                Text("FUNDIDO ENTRADA · ${formatTime(track.fadeInMs)}", color = MutedColor, fontSize = 9.sp)
                                Slider(value = track.fadeInMs.toFloat(), onValueChange = { value -> extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(fadeInMs = value.toLong().coerceAtMost(it.durationMs / 2)) else it } }, valueRange = 0f..minOf(track.durationMs / 2, 5000L).toFloat())
                                Text("FUNDIDO SALIDA · ${formatTime(track.fadeOutMs)}", color = MutedColor, fontSize = 9.sp)
                                Slider(value = track.fadeOutMs.toFloat(), onValueChange = { value -> extraAudioTracks = extraAudioTracks.map { if (it.id == track.id) it.copy(fadeOutMs = value.toLong().coerceAtMost(it.durationMs / 2)) else it } }, valueRange = 0f..minOf(track.durationMs / 2, 5000L).toFloat())
                            }
                        }
                    }
                }
            }

            if (selectedTool == "Ajustar") {
                Spacer(Modifier.height(9.dp))
                Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("CORRECCIÓN DE COLOR", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Brillo · ${(colorBrightness * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = colorBrightness, onValueChange = { colorBrightness = it }, valueRange = -0.5f..0.5f, enabled = selectedVideo != null)
                    Text("Contraste · ${(colorContrast * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = colorContrast, onValueChange = { colorContrast = it }, valueRange = -0.5f..0.5f, enabled = selectedVideo != null)
                    Text("Saturación · ${((saturation) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = saturation, onValueChange = { saturation = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Temperatura · ${((temperature) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = temperature, onValueChange = { temperature = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Tinte · ${((tint) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = tint, onValueChange = { tint = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Exposición · ${((exposure) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = exposure, onValueChange = { exposure = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Sombras · ${((shadows) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = shadows, onValueChange = { shadows = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Iluminaciones · ${((highlights) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = highlights, onValueChange = { highlights = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Nitidez · ${((sharpness) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = sharpness, onValueChange = { sharpness = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Desvanecer · ${((fade) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = fade, onValueChange = { fade = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Viñeta · ${((vignette) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = vignette, onValueChange = { vignette = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Text("Matiz · ${((hue) * 100).toInt()}", color = MutedColor, fontSize = 10.sp)
                    Slider(value = hue, onValueChange = { hue = it }, valueRange = -1f..1f, enabled = selectedVideo != null)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = monochromeEnabled, onCheckedChange = { monochromeEnabled = it }, enabled = selectedVideo != null)
                        Text("Blanco y negro", color = Color.White, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            colorBrightness = 0f; colorContrast = 0f; monochromeEnabled = false
                            saturation = 0f; temperature = 0f; tint = 0f; exposure = 0f; shadows = 0f; highlights = 0f; sharpness = 0f; fade = 0f; vignette = 0f; hue = 0f
                        }) { Text("Restablecer") }
                    }
                    Text("Los ajustes se aplican en tiempo real a la vista previa y se conservan al exportar el MP4.", color = MutedColor, fontSize = 10.sp)
                }
            }

            if (selectedTool == "Efectos") {
                Spacer(Modifier.height(9.dp))
                Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TRANSICIONES ENTRE CLIPS", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (clips.size < 2) Text("Divide el vídeo o añade segmentos para crear una unión entre clips.", color = MutedColor, fontSize = 11.sp)
                    else {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            clips.zipWithNext().forEachIndexed { index, pair ->
                                FilterChip(selected = selectedTransitionIndex == index, onClick = { selectedTransitionIndex = index }, label = { Text("${index + 1} → ${index + 2}") })
                            }
                        }
                        Text("EFECTO", color = MutedColor, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Fundido cruzado", "Fundido a negro", "Flash blanco", "Deslizar izquierda", "Deslizar derecha", "Deslizar arriba", "Deslizar abajo", "Zoom entrada", "Zoom salida").forEach { type -> FilterChip(selected = transitionType == type, onClick = { transitionType = type }, label = { Text(type, fontSize = 10.sp) }) }
                        }
                        Text("DURACIÓN · ${(transitionDurationMs / 1000f).formatTransitionSeconds()} s", color = MutedColor, fontSize = 10.sp)
                        Slider(value = transitionDurationMs, onValueChange = { transitionDurationMs = it }, valueRange = 200f..2000f)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val left = clips.getOrNull(selectedTransitionIndex); val right = clips.getOrNull(selectedTransitionIndex + 1)
                                if (left != null && right != null) {
                                    val maxDuration = (minOf(left.endMs - left.startMs, right.endMs - right.startMs).coerceAtLeast(100L) * 2L).coerceAtMost(2000L)
                                    val item = ClipTransition(left.id, right.id, transitionType, transitionDurationMs.toLong().coerceAtMost(maxDuration).coerceAtLeast(200L))
                                    clipTransitions = clipTransitions.filterNot { it.leftClipId == left.id && it.rightClipId == right.id } + item
                                    notice = "Transición aplicada entre clips ${selectedTransitionIndex + 1} y ${selectedTransitionIndex + 2}."
                                }
                            }, enabled = clips.size >= 2, modifier = Modifier.weight(1f)) { Text("Aplicar transición", fontSize = 11.sp) }
                            OutlinedButton(onClick = {
                                val left = clips.getOrNull(selectedTransitionIndex); val right = clips.getOrNull(selectedTransitionIndex + 1)
                                if (left != null && right != null) clipTransitions = clipTransitions.filterNot { it.leftClipId == left.id && it.rightClipId == right.id }
                                notice = "Transición eliminada."
                            }, enabled = clips.size >= 2 && clipTransitions.any { it.leftClipId == clips.getOrNull(selectedTransitionIndex)?.id && it.rightClipId == clips.getOrNull(selectedTransitionIndex + 1)?.id }) { Text("Quitar", fontSize = 11.sp) }
                        }
                        val activeTransition = clips.getOrNull(selectedTransitionIndex)?.let { left -> clips.getOrNull(selectedTransitionIndex + 1)?.let { right -> clipTransitions.firstOrNull { it.leftClipId == left.id && it.rightClipId == right.id } } }
                        Text(activeTransition?.let { "Activa: ${it.type} · ${it.durationMs} ms" } ?: "Sin transición en esta unión", color = MutedColor, fontSize = 10.sp)
                    }
                    Text("Selecciona una unión para editarla. Deslizamientos y zoom se animan en la vista previa; comprueba siempre el MP4 exportado antes de usarlo.", color = MutedColor, fontSize = 10.sp)
                }
            }

            if (selectedTool == "Capas") {
                Spacer(Modifier.height(9.dp))
                Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                    Text("CAPAS Y STICKERS", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { imagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.AddPhotoAlternate, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Imagen", fontSize = 11.sp) }
                        OutlinedButton(onClick = { videoOverlayPicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.VideoLibrary, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("Video", fontSize = 11.sp) }
                        OutlinedButton(onClick = { val layer = OverlayLayer(nextLayerId, "Estrella", emoji = "⭐", endMs = videoDuration.takeIf { it > 0L } ?: 5000L); overlayLayers = overlayLayers + layer; selectedLayerId = layer.id; nextLayerId++ }, modifier = Modifier.weight(1f)) { Text("+ Sticker ⭐", fontSize = 11.sp) }
                    }
                    Text("STICKERS RÁPIDOS", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("🔥", "❤️", "😂", "✨", "💯", "🎯", "😎", "🎉", "💎", "👑").forEach { emoji ->
                            FilledTonalButton(onClick = { val layer = OverlayLayer(nextLayerId, "Sticker " + emoji, emoji = emoji, endMs = videoDuration.takeIf { it > 0L } ?: 5000L); overlayLayers = overlayLayers + layer; selectedLayerId = layer.id; nextLayerId++ }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(emoji, fontSize = 20.sp) }
                        }
                    }
                    Text("ORDEN DE CAPAS", color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    if (overlayLayers.isEmpty()) Text("Aún no hay capas. Añade una imagen o sticker.", color = MutedColor, fontSize = 11.sp)
                    overlayLayers.forEach { layer ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            RadioButton(selected = selectedLayerId == layer.id, onClick = { selectedLayerId = layer.id })
                            Text(if (layer.isVideo) "▶" else layer.emoji ?: "▧", color = AccentColor, fontSize = 18.sp)
                            Text(layer.label + if (layer.isVideo) " · VIDEO" else if (layer.emoji != null) " · STICKER" else " · IMAGEN", color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            IconButton(onClick = { val list = overlayLayers.toMutableList(); val i = list.indexOfFirst { it.id == layer.id }; if (i > 0) { val item = list.removeAt(i); list.add(i - 1, item); overlayLayers = list } }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.ArrowUpward, "Subir capa", tint = MutedColor) }
                            IconButton(onClick = { val list = overlayLayers.toMutableList(); val i = list.indexOfFirst { it.id == layer.id }; if (i >= 0 && i < list.lastIndex) { val item = list.removeAt(i); list.add(i + 1, item); overlayLayers = list } }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.ArrowDownward, "Bajar capa", tint = MutedColor) }
                            IconButton(onClick = { overlayLayers = overlayLayers.filterNot { it.id == layer.id }; if (selectedLayerId == layer.id) selectedLayerId = -1 }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.DeleteOutline, "Eliminar capa", tint = Color(0xFFFF6B6B)) }
                        }
                    }
                    val activeLayer = overlayLayers.firstOrNull { it.id == selectedLayerId }?.atKeyframeTime(timelinePosition)
                    if (activeLayer != null) {
                        Divider(color = Color(0xFF303949))
                        Text("TAMAÑO · " + activeLayer.size.toInt() + " dp", color = MutedColor, fontSize = 10.sp)
                        Slider(value = activeLayer.size, onValueChange = { v -> overlayLayers = overlayLayers.map { item -> if (item.id == activeLayer.id) item.editAtKeyframeTime(timelinePosition, { it.copy(size = v) }, { it.copy(size = v) }) else item } }, valueRange = 24f..180f)
                        Text("ROTACIÓN · " + activeLayer.rotation.toInt() + "°", color = MutedColor, fontSize = 10.sp)
                        Slider(value = activeLayer.rotation, onValueChange = { v -> overlayLayers = overlayLayers.map { item -> if (item.id == activeLayer.id) item.editAtKeyframeTime(timelinePosition, { it.copy(rotation = v) }, { it.copy(rotation = v) }) else item } }, valueRange = -180f..180f)
                        Text("OPACIDAD · ${(activeLayer.opacity * 100).toInt()}%", color = MutedColor, fontSize = 10.sp)
                        Slider(value = activeLayer.opacity, onValueChange = { v -> overlayLayers = overlayLayers.map { item -> if (item.id == activeLayer.id) item.editAtKeyframeTime(timelinePosition, { it.copy(opacity = v) }, { it.copy(opacity = v) }) else item } }, valueRange = 0f..1f)
                        val hasKeyframeHere = activeLayer.keyframes.any { kotlin.math.abs(it.timeMs - timelinePosition) <= 80L }
                        Divider(color = Color(0xFF303949))
                        Text("ANIMACIÓN · ${activeLayer.keyframes.size} fotograma(s) clave", color = Color(0xFFB58BFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("Coloca el cabezal, ajusta posición/tamaño/rotación/opacidad y guarda un fotograma. NexaCut interpolará el movimiento entre ellos.", color = MutedColor, fontSize = 9.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                val frame = LayerKeyframe(timelinePosition, activeLayer.x, activeLayer.y, activeLayer.size, activeLayer.rotation, activeLayer.opacity)
                                overlayLayers = overlayLayers.map { item ->
                                    if (item.id == activeLayer.id) item.copy(keyframes = (item.keyframes.filterNot { kotlin.math.abs(it.timeMs - timelinePosition) <= 80L } + frame).sortedBy { it.timeMs }) else item
                                }
                                notice = "Fotograma clave guardado en ${formatTime(timelinePosition)}."
                            }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp)); Text("Añadir keyframe", fontSize = 9.sp)
                            }
                            OutlinedButton(onClick = {
                                overlayLayers = overlayLayers.map { item ->
                                    if (item.id == activeLayer.id) item.copy(keyframes = item.keyframes.filterNot { kotlin.math.abs(it.timeMs - timelinePosition) <= 80L }) else item
                                }
                                notice = "Fotograma clave eliminado."
                            }, enabled = hasKeyframeHere, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Icon(Icons.Default.DeleteOutline, null, modifier = Modifier.size(14.dp)); Text("Quitar", fontSize = 9.sp)
                            }
                        }
                        Text("DURACIÓN · " + formatTime(activeLayer.startMs) + " – " + formatTime(activeLayer.endMs), color = MutedColor, fontSize = 10.sp)
                        Slider(value = activeLayer.startMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()), onValueChange = { v -> overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(startMs = v.toLong().coerceAtMost(it.endMs)) else it } }, valueRange = 0f..videoDuration.coerceAtLeast(1L).toFloat(), enabled = videoDuration > 0L)
                        Slider(value = activeLayer.endMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()), onValueChange = { v -> overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(endMs = v.toLong().coerceAtLeast(it.startMs)) else it } }, valueRange = 0f..videoDuration.coerceAtLeast(1L).toFloat(), enabled = videoDuration > 0L)

                        if (activeLayer.isVideo) {
                            Divider(color = Color(0xFF303949))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("CHROMA KEY", color = AccentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Switch(checked = activeLayer.chromaEnabled, onCheckedChange = { enabled ->
                                    overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(chromaEnabled = enabled) else it }
                                })
                            }
                            Text("Quita el fondo de color del video superpuesto.", color = MutedColor, fontSize = 9.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf(android.graphics.Color.GREEN, android.graphics.Color.BLUE, android.graphics.Color.RED).forEach { color ->
                                    OutlinedButton(onClick = { overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(chromaColor = color) else it } }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)) {
                                        Box(Modifier.size(15.dp).background(Color(color), RoundedCornerShape(50)))
                                        Spacer(Modifier.width(4.dp))
                                        Text(when (color) { android.graphics.Color.GREEN -> "Verde"; android.graphics.Color.BLUE -> "Azul"; else -> "Rojo" }, fontSize = 9.sp)
                                    }
                                }
                            }
                            Text("TOLERANCIA · ${(activeLayer.chromaTolerance * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                            Slider(value = activeLayer.chromaTolerance, onValueChange = { v -> overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(chromaTolerance = v) else it } }, valueRange = 0.05f..0.65f)
                            Text("SUAVIZADO · ${(activeLayer.chromaSoftness * 100).toInt()}%", color = MutedColor, fontSize = 9.sp)
                            Slider(value = activeLayer.chromaSoftness, onValueChange = { v -> overlayLayers = overlayLayers.map { if (it.id == activeLayer.id) it.copy(chromaSoftness = v) else it } }, valueRange = 0.01f..0.3f)
                        }
                        Text("Arrastra el elemento en la vista previa para cambiar su posición.", color = MutedColor, fontSize = 10.sp)
                    }
                }
            }

            if (selectedTool == "Texto") {
                Spacer(Modifier.height(9.dp))
                Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                    Text("EDITOR DE TEXTO", color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = overlayText,
                        onValueChange = { overlayText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Escribe tu título o subtítulo…") },
                        singleLine = false,
                        minLines = 1,
                        maxLines = 3
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("TAMAÑO · ${textSize.toInt()} sp", color = MutedColor, fontSize = 10.sp)
                    Slider(value = textSize, onValueChange = { textSize = it }, valueRange = 14f..56f)
                    Text("COLOR", color = MutedColor, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(Color.White, Color(0xFFFFD54F), Color(0xFFFF5252), Color(0xFF69F0AE), Color(0xFF40C4FF)).forEach { color ->
                            IconButton(onClick = { textColor = color }, modifier = Modifier.size(34.dp)) {
                                Box(Modifier.size(23.dp).background(color, RoundedCornerShape(50)))
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = textShadow, onCheckedChange = { textShadow = it })
                        Text("Sombra para mejorar la lectura", color = MutedColor, fontSize = 10.sp)
                    }
                    Text("APARICIÓN · ${formatTime(textStartMs)} – ${formatTime(textEndMs)}", color = MutedColor, fontSize = 10.sp)
                    Slider(
                        value = textStartMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()),
                        onValueChange = { textStartMs = it.toLong().coerceAtMost(textEndMs) },
                        valueRange = 0f..videoDuration.coerceAtLeast(1L).toFloat(),
                        enabled = videoDuration > 0L
                    )
                    Slider(
                        value = textEndMs.toFloat().coerceIn(0f, videoDuration.coerceAtLeast(1L).toFloat()),
                        onValueChange = { textEndMs = it.toLong().coerceAtLeast(textStartMs) },
                        valueRange = 0f..videoDuration.coerceAtLeast(1L).toFloat(),
                        enabled = videoDuration > 0L
                    )
                    Text("Arrastra el texto directamente sobre el video para cambiar su posición.", color = MutedColor, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { textOffsetX = 24f; textOffsetY = 24f }) { Text("Restablecer posición") }
                        OutlinedButton(onClick = { overlayText = ""; notice = "Capa de texto eliminada." }) { Text("Eliminar texto") }
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            if (notice.isNotBlank()) Text(notice, color = MutedColor, fontSize = 10.sp, maxLines = 2)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Medios", "Audio", "Texto", "Capas", "Efectos", "Ajustar", "Cortar").forEach { tool ->
                    val toolIcon = when (tool) {
                        "Medios" -> Icons.Default.VideoLibrary
                        "Audio" -> Icons.Default.GraphicEq
                        "Texto" -> Icons.Default.TextFields
                        "Capas" -> Icons.Default.Layers
                        "Efectos" -> Icons.Default.AutoAwesome
                        "Ajustar" -> Icons.Default.Tune
                        else -> Icons.Default.ContentCut
                    }
                    FilterChip(
                        selected = selectedTool == tool,
                        onClick = {
                            selectedTool = tool
                            notice = ""
                            if (tool == "Medios") picker.launch(arrayOf("video/*"))
                            else if (tool == "Audio") audioPicker.launch(arrayOf("audio/*"))
                        },
                        label = { Text(tool, fontSize = 10.sp, fontWeight = if (selectedTool == tool) FontWeight.Bold else FontWeight.Medium) },
                        leadingIcon = { Icon(toolIcon, null, modifier = Modifier.size(15.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentColor,
                            selectedLabelColor = Color(0xFF171512),
                            selectedLeadingIconColor = Color(0xFF171512),
                            containerColor = Color(0xFF202024),
                            labelColor = Color(0xFFD5D0C7),
                            iconColor = MutedColor
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selectedTool == tool,
                            borderColor = Color(0xFF39363A),
                            selectedBorderColor = AccentColor
                        )
                    )
                }
            }
        }
    }
}


@Composable
private fun TimelineLayerTrack(
    label: String,
    color: Color,
    ranges: List<Pair<Long, Long>>,
    durationMs: Long,
    scrollState: androidx.compose.foundation.ScrollState,
    selected: Boolean,
    onClick: () -> Unit
) {
    if (durationMs <= 0L || ranges.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val minimumWidth = maxWidth
        val scaledWidth = with(density) { (durationMs / 1000f * 24f).dp }
        val trackWidth = if (scaledWidth > minimumWidth) scaledWidth else minimumWidth
        Box(Modifier.fillMaxWidth().horizontalScroll(scrollState)) {
            Box(Modifier.width(trackWidth).height(48.dp).padding(vertical = 3.dp)) {
                ranges.forEach { range ->
                    val start = range.first.coerceIn(0L, durationMs)
                    val end = range.second.coerceIn(start, durationMs)
                    if (end > start) {
                        val left = trackWidth * (start.toFloat() / durationMs.toFloat())
                        val width = (trackWidth * ((end - start).toFloat() / durationMs.toFloat())).coerceAtLeast(8.dp)
                        Box(
                            Modifier.offset(x = left).width(width).fillMaxHeight()
                                .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else color.copy(alpha = 0.9f), RoundedCornerShape(5.dp))
                                .background(color.copy(alpha = 0.88f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
                Box(Modifier.fillMaxSize().pointerInput(label, ranges, selected) {
                    detectTapGestures { onClick() }
                })
            }
        }
    }
}

@Composable
private fun ClipFilmstrip(
    uri: Uri,
    startMs: Long,
    endMs: Long,
    modifier: Modifier = Modifier,
    frameCount: Int = 8
) {
    val context = LocalContext.current
    var frames by remember(uri, startMs, endMs) { mutableStateOf<List<Bitmap>>(emptyList()) }

    LaunchedEffect(uri, startMs, endMs, frameCount) {
        val extracted = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            val result = mutableListOf<Bitmap>()
            try {
                retriever.setDataSource(context, uri)
                val duration = (endMs - startMs).coerceAtLeast(1L)
                repeat(frameCount) { index ->
                    val sampleMs = startMs + ((index + 0.5f) / frameCount * duration).toLong()
                    val frame = retriever.getFrameAtTime(
                        sampleMs.coerceAtLeast(0L) * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST
                    )
                    if (frame != null) {
                        val scaled = Bitmap.createScaledBitmap(frame, 180, 100, true)
                        if (scaled !== frame) frame.recycle()
                        result.add(scaled)
                    }
                }
            } catch (_: Exception) {
                // Mantener el marcador vacío si el archivo no permite extraer fotogramas.
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
            result
        }
        frames = extracted
    }

    if (frames.isNotEmpty()) {
        Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            frames.forEach { frame ->
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = "Fotograma del clip",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentScale = ContentScale.Crop
                )
            }
        }
    } else {
        Box(modifier.background(Color(0xFF263242)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Movie, contentDescription = null, tint = MutedColor, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ClipThumbnail(uri: Uri, timeMs: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var thumbnail by remember(uri, timeMs) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(uri, timeMs) {
        val bitmap = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime(timeMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                frame?.let { android.graphics.Bitmap.createScaledBitmap(it, 180, 100, true) }
            } catch (_: Exception) {
                null
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
        }
        thumbnail = bitmap
    }
    if (thumbnail != null) {
        Image(bitmap = thumbnail!!.asImageBitmap(), contentDescription = "Miniatura del fragmento", modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(Color(0xFF263242)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Movie, contentDescription = null, tint = MutedColor, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun OverlayVideoPreview(
    layer: OverlayLayer,
    currentPosition: Long,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(layer.id, layer.uri) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, layer.uri) {
        player.setMediaItem(MediaItem.fromUri(layer.uri!!))
        player.prepare()
        player.pause()
    }
    LaunchedEffect(player, currentPosition, isPlaying, layer.startMs, layer.endMs) {
        if (currentPosition in layer.startMs..layer.endMs) {
            val target = (currentPosition - layer.startMs).coerceAtLeast(0L)
            if (kotlin.math.abs(player.currentPosition - target) > 300L) player.seekTo(target)
            if (isPlaying) player.play() else player.pause()
        } else player.pause()
    }
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            android.widget.FrameLayout(viewContext).apply {
                clipChildren = true
                clipToPadding = true
                val texture = android.view.TextureView(viewContext)
                addView(texture, android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                ))
                player.setVideoTextureView(texture)
            }
        },
        onRelease = { frame ->
            (frame.getChildAt(0) as? android.view.TextureView)?.let {
                player.clearVideoTextureView(it)
            }
        }
    )
}


@OptIn(UnstableApi::class)
private class ColorAdjustEffect(
    private val brightness: Float, private val contrast: Float, private val saturation: Float,
    private val temperature: Float, private val tint: Float, private val exposure: Float,
    private val shadows: Float, private val highlights: Float, private val sharpness: Float,
    private val fade: Float, private val vignette: Float, private val hue: Float,
    private val monochrome: Boolean
) : GlEffect {
    override fun toGlShaderProgram(context: android.content.Context, useHdr: Boolean): androidx.media3.effect.GlShaderProgram =
        ColorAdjustShaderProgram(useHdr, brightness, contrast, saturation, temperature, tint, exposure,
            shadows, highlights, sharpness, fade, vignette, hue, monochrome)
}

@OptIn(UnstableApi::class)
private class ColorAdjustShaderProgram(
    useHdr: Boolean, brightness: Float, contrast: Float, saturation: Float,
    temperature: Float, tint: Float, exposure: Float, shadows: Float, highlights: Float,
    sharpness: Float, fade: Float, vignette: Float, hue: Float, monochrome: Boolean
) : BaseGlShaderProgram(useHdr, 1) {
    private val program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    init {
        program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        val identity = GlUtil.create4x4IdentityMatrix()
        program.setFloatsUniform("uTransformationMatrix", identity)
        program.setFloatsUniform("uTexTransformationMatrix", identity)
        program.setFloatUniform("uBrightness", brightness.coerceIn(-0.5f, 0.5f))
        program.setFloatUniform("uContrast", contrast.coerceIn(-0.5f, 0.5f))
        program.setFloatUniform("uSaturation", saturation.coerceIn(-1f, 1f))
        program.setFloatUniform("uTemperature", temperature.coerceIn(-1f, 1f))
        program.setFloatUniform("uTint", tint.coerceIn(-1f, 1f))
        program.setFloatUniform("uExposure", exposure.coerceIn(-1f, 1f))
        program.setFloatUniform("uShadows", shadows.coerceIn(-1f, 1f))
        program.setFloatUniform("uHighlights", highlights.coerceIn(-1f, 1f))
        program.setFloatUniform("uSharpness", sharpness.coerceIn(-1f, 1f))
        program.setFloatUniform("uFade", fade.coerceIn(-1f, 1f))
        program.setFloatUniform("uVignette", vignette.coerceIn(-1f, 1f))
        program.setFloatUniform("uHue", hue.coerceIn(-1f, 1f))
        program.setFloatUniform("uMonochrome", if (monochrome) 1f else 0f)
    }
    override fun configure(inputWidth: Int, inputHeight: Int) = androidx.media3.common.util.Size(inputWidth, inputHeight)
    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (error: GlUtil.GlException) {
            throw androidx.media3.common.VideoFrameProcessingException(error, presentationTimeUs)
        }
    }
    override fun release() { super.release(); program.delete() }
    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            uniform mat4 uTransformationMatrix;
            uniform mat4 uTexTransformationMatrix;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = uTransformationMatrix * aFramePosition;
                vTexSamplingCoord = (uTexTransformationMatrix * aFramePosition).xy;
            }
        """
        private const val FRAGMENT_SHADER = """
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform float uBrightness, uContrast, uSaturation, uTemperature, uTint;
            uniform float uExposure, uShadows, uHighlights, uSharpness, uFade, uVignette, uHue, uMonochrome;
            varying vec2 vTexSamplingCoord;
            void main() {
                vec2 uv = vTexSamplingCoord;
                vec3 c = texture2D(uTexSampler, uv).rgb;
                vec2 px = vec2(1.0/720.0, 1.0/720.0);
                vec3 blur = (texture2D(uTexSampler, uv+vec2(px.x,0.0)).rgb +
                             texture2D(uTexSampler, uv-vec2(px.x,0.0)).rgb +
                             texture2D(uTexSampler, uv+vec2(0.0,px.y)).rgb +
                             texture2D(uTexSampler, uv-vec2(0.0,px.y)).rgb) * 0.25;
                c += (c-blur) * uSharpness * 1.8;
                c *= pow(2.0, uExposure * 1.5);
                c += uBrightness;
                c = (c-0.5) * (1.0 + uContrast) + 0.5;
                c += vec3(uTemperature*0.12 + uTint*0.025, -uTint*0.09, -uTemperature*0.12 + uTint*0.025);
                float lum = dot(c, vec3(0.2126,0.7152,0.0722));
                c += vec3(uShadows * (1.0-lum) * 0.28);
                c += vec3(uHighlights * lum * 0.22);
                float gray = dot(c, vec3(0.2126,0.7152,0.0722));
                c = mix(vec3(gray), c, 1.0+uSaturation);
                float angle = uHue * 3.14159265;
                float co = cos(angle), si = sin(angle);
                vec3 axis = vec3(0.57735);
                c = c*co + cross(axis,c)*si + axis*dot(axis,c)*(1.0-co);
                c = mix(c, vec3(gray), uMonochrome);
                c = mix(c, c*0.78 + vec3(0.11), uFade);
                float edge = smoothstep(0.95,0.25,distance(uv,vec2(0.5)));
                c *= 1.0 - uVignette * (1.0-edge) * 0.75;
                gl_FragColor = vec4(clamp(c,0.0,1.0),1.0);
            }
        """
    }
}

private fun makeColorAdjustEffect(
    brightness: Float, contrast: Float, saturation: Float, temperature: Float, tint: Float,
    exposure: Float, shadows: Float, highlights: Float, sharpness: Float, fade: Float,
    vignette: Float, hue: Float, monochrome: Boolean
): List<GlEffect> {
    val changed = brightness != 0f || contrast != 0f || saturation != 0f || temperature != 0f ||
        tint != 0f || exposure != 0f || shadows != 0f || highlights != 0f || sharpness != 0f ||
        fade != 0f || vignette != 0f || hue != 0f || monochrome
    return if (changed) listOf(ColorAdjustEffect(brightness, contrast, saturation, temperature, tint,
        exposure, shadows, highlights, sharpness, fade, vignette, hue, monochrome)) else emptyList()
}

@OptIn(UnstableApi::class)
private class ChromaKeyEffect(private val keyColor: Int, private val tolerance: Float, private val softness: Float) : GlEffect {
    override fun toGlShaderProgram(context: android.content.Context, useHdr: Boolean): androidx.media3.effect.GlShaderProgram =
        ChromaKeyShaderProgram(useHdr, keyColor, tolerance, softness)
}

@OptIn(UnstableApi::class)
private class ChromaKeyShaderProgram(
    useHdr: Boolean, keyColor: Int, tolerance: Float, softness: Float
) : BaseGlShaderProgram(useHdr, 1) {
    private val program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    init {
        program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        val identity = GlUtil.create4x4IdentityMatrix()
        program.setFloatsUniform("uTransformationMatrix", identity)
        program.setFloatsUniform("uTexTransformationMatrix", identity)
        program.setFloatsUniform("uKeyColor", floatArrayOf(android.graphics.Color.red(keyColor)/255f, android.graphics.Color.green(keyColor)/255f, android.graphics.Color.blue(keyColor)/255f))
        program.setFloatUniform("uTolerance", tolerance)
        program.setFloatUniform("uSoftness", softness.coerceAtLeast(0.001f))
    }
    override fun configure(inputWidth: Int, inputHeight: Int) = androidx.media3.common.util.Size(inputWidth, inputHeight)
    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (error: GlUtil.GlException) {
            throw androidx.media3.common.VideoFrameProcessingException(error, presentationTimeUs)
        }
    }
    override fun release() {
        super.release()
        program.delete()
    }
    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            uniform mat4 uTransformationMatrix;
            uniform mat4 uTexTransformationMatrix;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = uTransformationMatrix * aFramePosition;
                vTexSamplingCoord = (uTexTransformationMatrix * aFramePosition).xy;
            }
        """
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec3 uKeyColor;
            uniform float uTolerance;
            uniform float uSoftness;
            varying vec2 vTexSamplingCoord;
            void main() {
                vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
                float distanceToKey = distance(color.rgb, uKeyColor);
                float alpha = smoothstep(uTolerance, uTolerance + uSoftness, distanceToKey);
                gl_FragColor = vec4(color.rgb, color.a * alpha);
            }
        """
    }
}

private class TimedBitmapOverlay(
    private val bitmap: Bitmap,
    private val startUs: Long,
    private val endUs: Long,
    private val settingsAt: (Long) -> OverlaySettings
) : BitmapOverlay() {
    private val hiddenSettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (presentationTimeUs in startUs..endUs) settingsAt(presentationTimeUs) else hiddenSettings
}

private fun Float.formatTransitionSeconds(): String = String.format(Locale.US, "%.1f", this)

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}


@OptIn(UnstableApi::class)
private object NexaCutExport {
    fun start(
        context: android.content.Context,
        videoUri: Uri,
        clips: List<VideoClip>,
        overlayLayers: List<OverlayLayer>,
        audioUri: Uri?,
        musicSpeed: Float,
        musicPitch: Float,
        extraAudioTracks: List<AudioTrackClip>,
        muteOriginalAudio: Boolean,
        quality: Int,
        bitrateMbps: Int,
        brightness: Float,
        contrast: Float,
        saturation: Float,
        temperature: Float,
        tint: Float,
        exposure: Float,
        shadows: Float,
        highlights: Float,
        sharpness: Float,
        fade: Float,
        vignette: Float,
        hue: Float,
        monochrome: Boolean,
        transitions: List<ClipTransition>,
        onProgress: (Int) -> Unit,
        onSuccess: (Uri) -> Unit,
        onFailure: (String) -> Unit
    ) {
        // Protect export preparation too: sequence/composition validation can throw
        // before Transformer.start and must never crash the editor.
        try {
        val validClips = clips.filter { it.endMs > it.startMs }
        val sourceClips = if (validClips.isEmpty()) listOf(VideoClip(0, 0L, 0L)) else validClips
        val width = when { quality >= 2160 -> 3840; quality >= 1080 -> 1920; else -> 1280 }
        val height = when { quality >= 2160 -> 2160; quality >= 1080 -> 1080; else -> 720 }
        val colorEffects = makeColorAdjustEffect(brightness, contrast, saturation, temperature, tint,
            exposure, shadows, highlights, sharpness, fade, vignette, hue, monochrome)
        val videoItems = sourceClips.map { clip ->
            val mediaBuilder = MediaItem.Builder().setUri(videoUri)
            if (clip.endMs > clip.startMs) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build()
                )
            }
            val presentation = Presentation.createForWidthAndHeight(
                width, height, Presentation.LAYOUT_SCALE_TO_FIT
            )
            val speed = clip.speed.coerceIn(0.125f, 16f)
            val audioProcessors = if (speed != 1f) listOf(SonicAudioProcessor().apply { setSpeed(speed) }) else emptyList()
            val videoEffects = buildList<GlEffect> {
                addAll(colorEffects)
                if (speed != 1f) add(SpeedChangeEffect(speed))
                add(presentation)
            }
            EditedMediaItem.Builder(mediaBuilder.build())
                .setRemoveAudio(muteOriginalAudio)
                .setEffects(Effects(audioProcessors, videoEffects))
                .build()
        }
        val tempFile = File(context.cacheDir, "nexacut_export_${System.currentTimeMillis()}.mp4")
        val totalDurationMs = sourceClips.sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }

        // Map each layer's source-time interval onto the edited timeline so cuts/deletions
        // do not leave overlays floating over removed footage.
        fun mappedRanges(startMs: Long, endMs: Long): List<Triple<Long, Long, Long>> {
            val result = mutableListOf<Triple<Long, Long, Long>>()
            var outputCursor = 0L
            sourceClips.forEach { clip ->
                val overlapStart = maxOf(startMs, clip.startMs)
                val overlapEnd = minOf(endMs, clip.endMs)
                if (overlapEnd > overlapStart) {
                    result.add(
                        Triple(
                            outputCursor + overlapStart - clip.startMs,
                            outputCursor + overlapEnd - clip.startMs,
                            overlapStart - startMs
                        )
                    )
                }
                outputCursor += (clip.endMs - clip.startMs).coerceAtLeast(0L)
            }
            return result
        }

        // Still images and emoji stickers are composited into the exported frames.
        val stillOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        overlayLayers.filter { !it.isVideo }.forEach { layer ->
            val bitmap = if (layer.emoji != null) {
                Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { output ->
                    val canvas = Canvas(output)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = Paint.Align.CENTER
                        textSize = 390f
                        typeface = Typeface.DEFAULT
                    }
                    canvas.drawText(layer.emoji, 256f, 365f, paint)
                }
            } else {
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(layer.uri!!)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 1200) sample *= 2
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    context.contentResolver.openInputStream(layer.uri)?.use {
                        BitmapFactory.decodeStream(it, null, options)
                    }
                } catch (_: Exception) { null }
            }
            if (bitmap != null) {
                val centerX = (((layer.x + layer.size / 2f) / 360f) * 2f - 1f).coerceIn(-1f, 1f)
                val centerY = (1f - ((layer.y + layer.size / 2f) / 202f) * 2f).coerceIn(-1f, 1f)
                val scale = (layer.size / 360f).coerceIn(0.03f, 0.9f)
                mappedRanges(layer.startMs, layer.endMs).forEach { range ->
                    stillOverlays.add(
                        TimedBitmapOverlay(bitmap, range.first * 1000L, range.second * 1000L) { presentationTimeUs ->
                            val animated = layer.atKeyframeTime(presentationTimeUs / 1000L)
                            val animatedCenterX = (((animated.x + animated.size / 2f) / 360f) * 2f - 1f).coerceIn(-1f, 1f)
                            val animatedCenterY = (1f - ((animated.y + animated.size / 2f) / 202f) * 2f).coerceIn(-1f, 1f)
                            val animatedScale = (animated.size / 360f).coerceIn(0.03f, 0.9f)
                            StaticOverlaySettings.Builder()
                                .setScale(animatedScale, animatedScale)
                                .setOverlayFrameAnchor(0f, 0f)
                                .setBackgroundFrameAnchor(animatedCenterX, animatedCenterY)
                                .setRotationDegrees(animated.rotation)
                                .setAlphaScale(animated.opacity)
                                .build()
                        }
                    )
                }
            }
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence.Builder(videoItems).build())

        // Every video overlay becomes its own synchronized video sequence (track).
        val videoLayers = overlayLayers.filter { it.isVideo && it.uri != null }
        videoLayers.forEach { layer ->
            val effectiveEnd = minOf(layer.endMs, layer.startMs + layer.sourceDurationMs)
            val ranges = mappedRanges(layer.startMs, effectiveEnd)
            if (ranges.isNotEmpty()) {
                val sequenceBuilder = EditedMediaItemSequence.Builder(emptyList())
                var cursor = 0L
                ranges.forEach { range ->
                    val duration = (range.second - range.first).coerceAtLeast(0L)
                    if (duration > 0L) {
                        if (range.first > cursor) sequenceBuilder.addGap((range.first - cursor) * 1000L)
                        val overlayMedia = MediaItem.Builder()
                            .setUri(layer.uri!!)
                            .setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionMs(range.third)
                                    .setEndPositionMs(range.third + duration)
                                    .build()
                            )
                            .build()
                        val chromaEffects = if (layer.chromaEnabled) listOf(ChromaKeyEffect(layer.chromaColor, layer.chromaTolerance, layer.chromaSoftness)) else emptyList()
                        sequenceBuilder.addItem(
                            EditedMediaItem.Builder(overlayMedia).setRemoveAudio(true)
                                .setEffects(Effects(emptyList(), chromaEffects)).build()
                        )
                        cursor = range.second
                    }
                }
                if (cursor < totalDurationMs) sequenceBuilder.addGap((totalDurationMs - cursor) * 1000L)
                sequences.add(sequenceBuilder.build())
            }
        }

        if (audioUri != null) {
            val sonicProcessor = SonicAudioProcessor().apply {
                setSpeed(musicSpeed)
                setPitch(musicPitch)
            }
            val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(audioUri))
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(sonicProcessor), emptyList()))
                .build()
            sequences.add(
                EditedMediaItemSequence.Builder(emptyList())
                    .addItem(musicItem)
                    .setIsLooping(true)
                    .build()
            )
        }

        extraAudioTracks.forEach { track ->
            val sequenceBuilder = EditedMediaItemSequence.Builder(emptyList())
            if (track.timelineStartMs > 0L) sequenceBuilder.addGap(track.timelineStartMs * 1000L)
            val automationPoints = track.volumeKeyframes.map { it.offsetMs.coerceIn(0L, track.durationMs) }
            val boundaries = (listOf(0L, track.durationMs) + automationPoints).distinct().sorted()
            boundaries.zipWithNext().forEachIndexed { index, bounds ->
                val segmentStart = bounds.first
                val segmentEnd = bounds.second
                val segmentDuration = (segmentEnd - segmentStart).coerceAtLeast(0L)
                if (segmentDuration > 0L) {
                    val segmentGain = track.volumeAt((segmentStart + segmentEnd) / 2L).coerceIn(0f, 1f)
                    val gainBuilder = DefaultGainProvider.Builder(segmentGain)
                    if (index == 0 && track.fadeInMs > 0L) gainBuilder.addFadeAt(0L, minOf(track.fadeInMs, segmentDuration) * 1000L, DefaultGainProvider.FADE_IN_LINEAR)
                    if (index == boundaries.size - 2 && track.fadeOutMs > 0L) gainBuilder.addFadeAt((segmentDuration - minOf(track.fadeOutMs, segmentDuration)).coerceAtLeast(0L) * 1000L, minOf(track.fadeOutMs, segmentDuration) * 1000L, DefaultGainProvider.FADE_OUT_LINEAR)
                    val clipStart = track.sourceStartMs + segmentStart
                    val clipMedia = MediaItem.Builder().setUri(track.uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clipStart).setEndPositionMs(clipStart + segmentDuration).build()).build()
                    val editedAudio = EditedMediaItem.Builder(clipMedia).setRemoveVideo(true).setEffects(Effects(listOf(GainProcessor(gainBuilder.build())), emptyList())).build()
                    sequenceBuilder.addItem(editedAudio)
                }
            }
            val trackEnd = track.timelineStartMs + track.durationMs
            if (trackEnd < totalDurationMs) sequenceBuilder.addGap((totalDurationMs - trackEnd) * 1000L)
            sequences.add(sequenceBuilder.build())
        }

        val transitionOverlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        val blackTransitionBitmap = if (transitions.any { it.type == "Fundido a negro" }) Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.BLACK) } else null
        val whiteTransitionBitmap = if (transitions.any { it.type == "Flash blanco" }) Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE) } else null
        var transitionCursor = 0L
        sourceClips.zipWithNext().forEach { pair ->
            val transition = transitions.firstOrNull { it.leftClipId == pair.first.id && it.rightClipId == pair.second.id }
            val leftDuration = (pair.first.endMs - pair.first.startMs).coerceAtLeast(0L)
            val rightDuration = (pair.second.endMs - pair.second.startMs).coerceAtLeast(0L)
            if (transition != null && leftDuration > 0L && rightDuration > 0L) {
                val half = (transition.durationMs / 2L).coerceAtMost(minOf(leftDuration, rightDuration))
                val centerUs = (transitionCursor + leftDuration) * 1000L
                val startUs = centerUs - half * 1000L
                val endUs = centerUs + half * 1000L
                val bitmap = if (transition.type == "Flash blanco") whiteTransitionBitmap else blackTransitionBitmap
                if (bitmap != null) transitionOverlays.add(TimedBitmapOverlay(bitmap, startUs, endUs) { timeUs ->
                    val mid = (startUs + endUs) / 2L
                    val alpha = if (timeUs <= mid) ((timeUs - startUs).toFloat() / (mid - startUs).coerceAtLeast(1L)).coerceIn(0f, 1f) else ((endUs - timeUs).toFloat() / (endUs - mid).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    StaticOverlaySettings.Builder().setScale(1f, 1f).setOverlayFrameAnchor(0f, 0f).setBackgroundFrameAnchor(0f, 0f).setAlphaScale(alpha).build()
                })
            }
            transitionCursor += leftDuration
        }
        val hasVisualOverlays = stillOverlays.isNotEmpty() || transitionOverlays.isNotEmpty()
        val hasVideoOverlays = videoLayers.isNotEmpty()
        val needsComposition = audioUri != null || extraAudioTracks.isNotEmpty() || videoItems.size > 1 || hasVisualOverlays || hasVideoOverlays
        val composition = if (needsComposition) {
            val builder = Composition.Builder(sequences)
            if (hasVisualOverlays) {
                builder.setEffects(Effects(emptyList(), listOf(OverlayEffect(stillOverlays + transitionOverlays))))
            }
            if (hasVideoOverlays) {
                builder.setVideoCompositorSettings(object : VideoCompositorSettings {
                    override fun getOutputSize(inputSizes: MutableList<Size>): Size = inputSizes[0]
                    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                        val layer = videoLayers.getOrNull(inputId - 1)
                            ?: return StaticOverlaySettings.Builder().build()
                        val animated = layer.atKeyframeTime(presentationTimeUs / 1000L)
                        val centerX = (((animated.x + animated.size / 2f) / 360f) * 2f - 1f).coerceIn(-1f, 1f)
                        val centerY = (1f - ((animated.y + animated.size / 2f) / 202f) * 2f).coerceIn(-1f, 1f)
                        val scale = (animated.size / 360f).coerceIn(0.03f, 0.9f)
                        return StaticOverlaySettings.Builder()
                            .setScale(scale, scale)
                            .setOverlayFrameAnchor(0f, 0f)
                            .setBackgroundFrameAnchor(centerX, centerY)
                            .setRotationDegrees(animated.rotation)
                            .setAlphaScale(animated.opacity)
                            .build()
                    }
                })
            }
            builder.build()
        } else null
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        lateinit var transformer: Transformer
        val progressHolder = ProgressHolder()
        val progressTask = object : Runnable {
            override fun run() {
                if (finished) return
                if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((progressHolder.progress * 0.95f).toInt().coerceIn(0, 94))
                }
                handler.postDelayed(this, 450L)
            }
        }
        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                finished = true
                handler.removeCallbacks(progressTask)
                try {
                    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "NexaCut_$timestamp.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        if (android.os.Build.VERSION.SDK_INT >= 29) {
                            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/NexaCut")
                            put(MediaStore.Video.Media.IS_PENDING, 1)
                        }
                    }
                    val outputUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Android no permitió crear el archivo de video.")
                    try {
                        context.contentResolver.openOutputStream(outputUri)?.use { output ->
                            tempFile.inputStream().buffered().use { input ->
                                val buffer = ByteArray(256 * 1024)
                                val totalBytes = tempFile.length().coerceAtLeast(1L)
                                var copiedBytes = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    copiedBytes += count
                                    onProgress(95 + ((copiedBytes * 4L / totalBytes).toInt().coerceIn(0, 4)))
                                }
                                output.flush()
                            }
                        } ?: throw IllegalStateException("No se pudo escribir el archivo MP4.")
                        if (android.os.Build.VERSION.SDK_INT >= 29) {
                            val publish = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                            context.contentResolver.update(outputUri, publish, null, null)
                        }
                        tempFile.delete()
                        onProgress(100)
                        onSuccess(outputUri)
                    } catch (error: Exception) {
                        context.contentResolver.delete(outputUri, null, null)
                        throw error
                    }
                } catch (error: Exception) {
                    tempFile.delete()
                    onFailure(error.localizedMessage ?: "No se pudo guardar el MP4.")
                }
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                finished = true
                handler.removeCallbacks(progressTask)
                tempFile.delete()
                onFailure(exportException.localizedMessage ?: "Falló el procesamiento multimedia.")
            }
        }
        try {
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate((bitrateMbps.coerceIn(4, 50)) * 1_000_000)
                        .build()
                )
                .build()
            transformer = Transformer.Builder(context)
                .setEncoderFactory(encoderFactory)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(listener)
                .build()
            if (composition == null) {
                transformer.start(videoItems.first(), tempFile.absolutePath)
            } else {
                transformer.start(composition, tempFile.absolutePath)
            }
            handler.post(progressTask)
        } catch (error: Exception) {
            finished = true
            tempFile.delete()
            onFailure(error.localizedMessage ?: "No se pudo iniciar la exportación.")
        }
        } catch (error: Exception) {
            onFailure(error.localizedMessage ?: "No se pudo preparar la exportación.")
        }
    }
}
