@file:OptIn(ExperimentalMaterial3Api::class)

package com.cleanx.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cleanx.app.MainViewModel
import com.cleanx.app.core.FileItem
import com.cleanx.app.core.formatBytes
import java.text.DateFormat
import java.util.Date

fun formatDate(time: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))

private val filters = listOf("Duplicados", "Grandes", "Descargas antiguas", "Temporales")

@Composable
fun CleanScreen(vm: MainViewModel, actions: SystemActions) {
    val results = vm.results
    var filter by rememberSaveable { mutableStateOf(0) }
    // Nada se selecciona automáticamente. La selección se vacía al cambiar de vista o de resultados.
    var selected by remember(filter, results) { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }

    if (results == null) {
        Column(Modifier.padding(16.dp)) {
            Text("Primero analiza el dispositivo.")
            Button(onClick = vm::scan, enabled = vm.scanStatus == null) { Text("Analizar") }
        }
        return
    }

    val list: List<FileItem> = when (filter) {
        0 -> results.duplicates.flatMap { it.files }
        1 -> results.large
        2 -> results.oldDownloads
        else -> results.temporary
    }
    val keepers = remember(results) { results.duplicates.map { it.keeper.key }.toSet() }
    val chosen = list.filter { it.key in selected }
    val chosenBytes = chosen.sumOf { it.size }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filters.forEachIndexed { i, name ->
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(name) })
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${list.size} archivos", Modifier.weight(1f))
            TextButton(onClick = {
                selected = if (filter == 0) {
                    results.duplicates.flatMap { it.extras }.map { it.key }.toSet()
                } else list.map { it.key }.toSet()
            }) { Text(if (filter == 0) "Marcar copias sobrantes" else "Marcar todo") }
            TextButton(onClick = { selected = emptySet() }) { Text("Limpiar") }
        }
        if (!vm.fullAccess && vm.folders.isEmpty()) {
            TextButton(onClick = actions.addFolder, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Añadir carpeta para analizar documentos")
            }
        }

        LazyColumn(Modifier.weight(1f)) {
            if (list.isEmpty()) item { Text("No se encontró nada en esta categoría.", Modifier.padding(16.dp)) }
            items(list, key = { it.key }) { file ->
                val toggle = {
                    selected = if (file.key in selected) selected - file.key else selected + file.key
                }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = toggle).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = file.key in selected, onCheckedChange = { toggle() })
                    Column(Modifier.weight(1f)) {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            file.relativePath,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val note = if (filter == 0 && file.key in keepers) " · original sugerido" else ""
                        Text(
                            formatDate(file.modified) + note,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (note.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Cyan
                        )
                    }
                    Text(formatBytes(file.size), Modifier.padding(horizontal = 8.dp), fontWeight = FontWeight.Bold)
                }
            }
        }

        Button(
            onClick = { confirm = true },
            enabled = chosen.isNotEmpty() && !vm.deleting && vm.scanStatus == null,
            modifier = Modifier.fillMaxWidth().padding(12.dp)
        ) { Text("Eliminar ${chosen.size} (${formatBytes(chosenBytes)})") }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("¿Eliminar ${chosen.size} archivos?") },
            text = {
                Text(
                    chosen.take(5).joinToString("\n") { "• ${it.name}" } +
                        (if (chosen.size > 5) "\n… y ${chosen.size - 5} más" else "") +
                        "\n\nSe borrarán de forma permanente (${formatBytes(chosenBytes)})." +
                        (if (filter == 0) " Siempre se conserva una copia de cada archivo." else "")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    vm.delete(selected, protectCopies = filter == 0)
                    selected = emptySet()
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
        )
    }
}
