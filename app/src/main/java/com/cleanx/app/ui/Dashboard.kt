package com.cleanx.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanx.app.MainViewModel
import com.cleanx.app.core.Category
import com.cleanx.app.core.formatBytes

@Composable
fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = Surface1)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Donut(fraction: Float, label: String) {
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(fraction) { target = fraction }
    val animated by animateFloatAsState(target, tween(900), label = "donut")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(180.dp).padding(10.dp)) {
            val stroke = Stroke(18.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Surface2, 0f, 360f, false, style = stroke)
            drawArc(
                Brush.sweepGradient(listOf(ElectricBlue, Purple, ElectricBlue)),
                -90f, 360f * animated, false, style = stroke
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(fraction * 100).toInt()}%", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Bar(label: String, bytes: Long, total: Long, color: Color) {
    val fraction = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    val animated by animateFloatAsState(fraction, tween(700), label = "bar")
    Column {
        Row {
            Text(label, Modifier.weight(1f))
            Text(formatBytes(bytes))
        }
        Box(Modifier.fillMaxWidth().height(8.dp).background(Surface2, CircleShape)) {
            Box(Modifier.fillMaxWidth(animated).height(8.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DashboardScreen(vm: MainViewModel, actions: SystemActions, goTo: (Int) -> Unit) {
    val storage = vm.storage
    val results = vm.results
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Panel("Almacenamiento") {
                Donut(if (storage.total > 0) storage.used.toFloat() / storage.total else 0f, "utilizado")
                Stat("Total", formatBytes(storage.total))
                Stat("Utilizado", formatBytes(storage.used))
                Stat("Disponible", formatBytes(storage.free))
                Button(
                    onClick = vm::scan,
                    enabled = vm.scanStatus == null && !vm.deleting,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (results == null) "Analizar dispositivo" else "Analizar de nuevo") }
            }
        }

        if (!vm.usageAccess || !vm.fullAccess) item {
            Panel("Permisos (tú decides)") {
                if (!vm.usageAccess) {
                    Text("Acceso de uso: fecha de último uso y tamaño real de cada app.")
                    OutlinedButton(onClick = actions.usageAccess) { Text("Conceder acceso de uso") }
                }
                if (!vm.fullAccess) {
                    Text("Fotos, vídeos y audio: basta el permiso multimedia.")
                    OutlinedButton(onClick = actions.mediaAccess) {
                        Text(if (vm.mediaAccess) "Cambiar acceso multimedia" else "Permitir multimedia")
                    }
                    Text("Documentos y descargas: elige carpetas, o concede acceso a todos los archivos para un análisis completo.")
                    OutlinedButton(onClick = actions.addFolder) { Text("Elegir carpeta (${vm.folders.size})") }
                    OutlinedButton(onClick = actions.fullAccess) { Text("Acceso a todos los archivos") }
                }
            }
        }

        if (results != null) {
            item {
                Panel("Resultados") {
                    Stat("Recuperable en archivos", formatBytes(results.junk.sumOf { it.size }))
                    Stat("Archivos innecesarios", results.junk.size.toString())
                    Stat(
                        "Apps que podrías desinstalar",
                        if (vm.usageAccess) "${results.unusedApps.size} · ${formatBytes(results.unusedApps.sumOf { it.size })}"
                        else "Falta acceso de uso"
                    )
                    vm.lastRecovered?.let { Stat("Recuperado en la última limpieza", formatBytes(it)) }
                    Stat("Recuperado en total", formatBytes(vm.recoveredTotal))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { goTo(1) }) { Text("Revisar archivos") }
                        OutlinedButton(onClick = { goTo(2) }) { Text("Ver apps") }
                    }
                }
            }
            item {
                Panel("En qué se usa el espacio") {
                    val c = results.categories
                    val apps = results.apps.sumOf { it.size }
                    val rows = listOf(
                        Triple("Aplicaciones", apps, ElectricBlue),
                        Triple("Imágenes", c[Category.IMAGE] ?: 0L, Purple),
                        Triple("Vídeos", c[Category.VIDEO] ?: 0L, Pink),
                        Triple("Audio", c[Category.AUDIO] ?: 0L, Cyan),
                        Triple("Documentos", c[Category.DOCUMENT] ?: 0L, Amber),
                        Triple("Descargas", c[Category.DOWNLOAD] ?: 0L, ElectricBlue),
                        Triple("Otros archivos", c[Category.OTHER] ?: 0L, Purple)
                    )
                    rows.forEach { (label, bytes, color) -> Bar(label, bytes, storage.used, color) }
                    val rest = storage.used - rows.sumOf { it.second }
                    Bar("Sistema y no analizado", rest.coerceAtLeast(0L), storage.used, Gray)
                }
            }
            item {
                Panel("Cachés de aplicaciones") {
                    if (vm.usageAccess) Stat("Caché detectada", formatBytes(results.apps.sumOf { it.cache }))
                    Text("Android no deja que una app borre en silencio la caché de otras. Puedes hacerlo desde la pantalla del sistema o desde cada app en la pestaña Apps.")
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = actions.clearCaches) { Text("Abrir limpieza del sistema") }
                }
            }
        }
    }
}
