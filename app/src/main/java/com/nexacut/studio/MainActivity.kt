package com.nexacut.studio

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private val CanvasColor = Color(0xFF0B0E14)
private val PanelColor = Color(0xFF151B27)
private val AccentColor = Color(0xFF28A8FF)
private val MutedColor = Color(0xFF8793A5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexaCutApp() }
    }
}

@Composable
fun NexaCutApp() {
    val context = LocalContext.current
    var selectedVideo by remember { mutableStateOf<Uri?>(null) }
    var selectedTool by remember { mutableStateOf("Medios") }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var videoDuration by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }

    val exoPlayer = remember(context) { ExoPlayer.Builder(context).build() }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some document providers do not offer persistable permissions.
            }
            selectedVideo = uri
        }
    }

    LaunchedEffect(exoPlayer, selectedVideo) {
        if (selectedVideo != null) {
            exoPlayer.setMediaItem(MediaItem.fromUri(selectedVideo!!))
            exoPlayer.prepare()
            exoPlayer.pause()
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        currentPosition = 0L
        videoDuration = 0L
        isPlaying = false
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
            videoDuration = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            isPlaying = exoPlayer.isPlaying
            delay(250)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = CanvasColor,
        surface = PanelColor,
        primary = AccentColor,
        onBackground = Color.White,
        onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(CanvasColor).padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("NEXACUT", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("Tu creatividad. Sin límites.", color = MutedColor, fontSize = 11.sp)
                }
                FilledTonalButton(onClick = { }) {
                    Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Exportar")
                }
            }

            Spacer(Modifier.height(14.dp))

            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Color.Black, RoundedCornerShape(16.dp)),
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
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                exoPlayer = this@NexaCutApp.exoPlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        update = { it.exoPlayer = exoPlayer }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = {
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        } else {
                            if (exoPlayer.playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0L)
                            exoPlayer.play()
                        }
                        isPlaying = exoPlayer.isPlaying
                    },
                    enabled = selectedVideo != null,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                        tint = if (selectedVideo != null) AccentColor else MutedColor,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(formatTime(currentPosition), color = Color.White, fontSize = 11.sp)
                Slider(
                    value = if (videoDuration > 0L) (currentPosition.toFloat() / videoDuration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { fraction ->
                        if (videoDuration > 0L) {
                            val position = (fraction * videoDuration).toLong()
                            exoPlayer.seekTo(position)
                            currentPosition = position
                        }
                    },
                    enabled = selectedVideo != null && videoDuration > 0L,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(formatTime(videoDuration), color = MutedColor, fontSize = 11.sp)
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("LÍNEA DE TIEMPO", color = MutedColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${formatTime(currentPosition)} / ${formatTime(videoDuration)}", color = Color.White, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                TimelineLane("VIDEO", selectedVideo != null)
                Spacer(Modifier.height(8.dp))
                TimelineLane("AUDIO", false)
                Spacer(Modifier.height(8.dp))
                TimelineLane("TEXTO", false)
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Medios", "Audio", "Texto", "Capas", "Efectos", "Ajustar", "Cortar").forEach { tool ->
                    FilterChip(
                        selected = selectedTool == tool,
                        onClick = {
                            selectedTool = tool
                            if (tool == "Medios") picker.launch(arrayOf("video/*"))
                        },
                        label = { Text(tool) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Herramienta: $selectedTool", color = MutedColor, fontSize = 11.sp)
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d".format(minutes, seconds)
}

@Composable
private fun TimelineLane(label: String, hasClip: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
        Box(
            Modifier.weight(1f).height(36.dp)
                .background(if (hasClip) Color(0xFF123B5B) else Color(0xFF202938), RoundedCornerShape(7.dp))
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                if (hasClip) "Video · reproducción activa" else "Añade $label",
                color = if (hasClip) Color(0xFF8BD0FF) else MutedColor,
                fontSize = 10.sp
            )
        }
    }
}
