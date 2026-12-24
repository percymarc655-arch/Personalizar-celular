@file:OptIn(ExperimentalMaterial3Api::class)

package com.cleanx.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cleanx.app.MainViewModel
import com.cleanx.app.core.formatBytes
import com.cleanx.app.data.AppItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val sorts = listOf("Menos usadas", "Más usadas", "Más grandes", "Sin uso (30+ días)")

@Composable
private fun AppIcon(vm: MainViewModel, packageName: String) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) { vm.appRepo.icon(packageName) }
    }
    val icon = bitmap
    if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(40.dp))
    else Spacer(Modifier.size(40.dp))
}

@Composable
fun AppsScreen(vm: MainViewModel, actions: SystemActions) {
    val results = vm.results
    var sort by rememberSaveable { mutableStateOf(0) }
    var selected by remember(results) { mutableStateOf(emptySet<String>()) }

    if (results == null) {
        Column(Modifier.padding(16.dp)) {
            Text("Primero analiza el dispositivo.")
            Button(onClick = vm::scan, enabled = vm.scanStatus == null) { Text("Analizar") }
        }
        return
    }

    val frequency = compareBy<AppItem>({ it.opensLastWeek }, { it.foregroundMs }, { it.lastUsed ?: 0L })
    val list = remember(results, sort) {
        when (sort) {
            0 -> results.apps.sortedWith(frequency)
            1 -> results.apps.sortedWith(frequency.reversed())
            2 -> results.apps.sortedByDescending { it.size }
            else -> results.unusedApps
        }
    }
    val chosen = results.apps.filter { it.packageName in selected }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sorts.forEachIndexed { i, name ->
                FilterChip(selected = sort == i, onClick = { sort = i }, label = { Text(name) })
            }
        }
        if (!vm.usageAccess) {
            TextButton(onClick = actions.usageAccess, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Conceder acceso de uso y volver a analizar")
            }
        }

        LazyColumn(Modifier.weight(1f)) {
            if (list.isEmpty()) item { Text("No hay aplicaciones en esta vista.", Modifier.padding(16.dp)) }
            items(list, key = { it.packageName }) { app ->
                val toggle = {
                    selected = if (app.packageName in selected) selected - app.packageName
                    else selected + app.packageName
                }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = toggle).padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = app.packageName in selected, onCheckedChange = { toggle() })
                    AppIcon(vm, app.packageName)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(app.label, fontWeight = FontWeight.SemiBold)
                        val use = when {
                            !vm.usageAccess -> "Último uso: no disponible"
                            app.lastUsed == null -> "Sin registro de uso"
                            else -> "Último uso: ${formatDate(app.lastUsed)}"
                        }
                        Text(use, style = MaterialTheme.typography.bodySmall)
                        Text(
                            formatBytes(app.size) + (if (app.exactSize) "" else " (solo APK)") +
                                (if (vm.usageAccess) " · ${app.opensLastWeek} aperturas/7 días" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { actions.appSettings(app.packageName) }) { Text("Ajustes") }
                }
            }
        }

        Button(
            onClick = { vm.uninstall(selected) },
            enabled = chosen.isNotEmpty() && vm.scanStatus == null,
            modifier = Modifier.fillMaxWidth().padding(12.dp)
        ) { Text("Desinstalar ${chosen.size} (${formatBytes(chosen.sumOf { it.size })})") }
    }
}
