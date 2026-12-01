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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    var selectedVideo by remember { mutableStateOf<Uri?>(null) }
    var selectedTool by remember { mutableStateOf("Medios") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectedVideo = uri
    }
    MaterialTheme(colorScheme = darkColorScheme(
        background = CanvasColor, surface = PanelColor, primary = AccentColor,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(Modifier.fillMaxSize().background(CanvasColor).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("NEXACUT", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("Tu creatividad. Sin límites.", color = MutedColor, fontSize = 11.sp)
                }
                FilledTonalButton(onClick = { }) {
                    Icon(Icons.Default.FileUpload, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp)); Text("Exportar")
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().weight(1.05f).background(Color(0xFF05070B), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                if (selectedVideo == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Movie, null, tint = AccentColor, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Tu proyecto empieza aquí", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Importa un video para comenzar", color = MutedColor, fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { picker.launch(arrayOf("video/*")) }) { Text("Añadir video") }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.CheckCircle, null, tint = AccentColor, modifier = Modifier.size(42.dp))
                        Text("Video importado", color = Color.White)
                        Text(selectedVideo?.lastPathSegment ?: "Archivo seleccionado", color = MutedColor, fontSize = 11.sp)
                        TextButton(onClick = { picker.launch(arrayOf("video/*")) }) { Text("Cambiar video") }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("LÍNEA DE TIEMPO", color = MutedColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("00:00 / 00:00", color = Color.White, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().background(PanelColor, RoundedCornerShape(14.dp)).padding(10.dp)) {
                TimelineLane("VIDEO", selectedVideo != null)
                Spacer(Modifier.height(8.dp)); TimelineLane("AUDIO", false)
                Spacer(Modifier.height(8.dp)); TimelineLane("TEXTO", false)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Medios", "Audio", "Texto", "Capas", "Efectos", "Ajustar", "Cortar").forEach { tool ->
                    FilterChip(selected = selectedTool == tool, onClick = {
                        selectedTool = tool
                        if (tool == "Medios") picker.launch(arrayOf("video/*"))
                    }, label = { Text(tool) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Herramienta: $selectedTool", color = MutedColor, fontSize = 11.sp)
        }
    }
}

@Composable
private fun TimelineLane(label: String, hasClip: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = MutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
        Box(Modifier.weight(1f).height(36.dp).background(if (hasClip) Color(0xFF123B5B) else Color(0xFF202938), RoundedCornerShape(7.dp)).padding(horizontal = 9.dp), contentAlignment = Alignment.CenterStart) {
            Text(if (hasClip) "Clip importado · listo para editar" else "Añade $label", color = if (hasClip) Color(0xFF8BD0FF) else MutedColor, fontSize = 10.sp)
        }
    }
}
