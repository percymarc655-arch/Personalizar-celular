@file:OptIn(ExperimentalMaterial3Api::class)

package com.cleanx.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cleanx.app.MainViewModel

class SystemActions(
    val usageAccess: () -> Unit,
    val fullAccess: () -> Unit,
    val mediaAccess: () -> Unit,
    val addFolder: () -> Unit,
    val appSettings: (String) -> Unit,
    val clearCaches: () -> Unit
)

private val tabs = listOf(
    "Panel" to Icons.Filled.Home,
    "Limpieza" to Icons.Filled.Delete,
    "Apps" to Icons.Filled.List
)

@Composable
fun CleanXApp(vm: MainViewModel, actions: SystemActions) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
            topBar = { TopAppBar(title = { Text("CleanX", fontWeight = FontWeight.Bold) }) },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!wide) NavigationBar {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(icon, null) }, label = { Text(label) }
                        )
                    }
                }
            }
        ) { padding ->
            Row(Modifier.padding(padding).fillMaxSize()) {
                if (wide) NavigationRail(Modifier.fillMaxHeight()) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationRailItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(icon, null) }, label = { Text(label) }
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (vm.scanStatus != null || vm.deleting) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Row(
                            Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(vm.scanStatus ?: "Eliminando…", Modifier.weight(1f))
                            if (vm.scanStatus != null) TextButton(onClick = vm::cancelScan) { Text("Cancelar") }
                        }
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Crossfade(targetState = tab, label = "tab") { current ->
                            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                                when (current) {
                                    0 -> DashboardScreen(vm, actions) { tab = it }
                                    1 -> CleanScreen(vm, actions)
                                    else -> AppsScreen(vm, actions)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (vm.askContinueUninstall) {
        AlertDialog(
            onDismissRequest = { vm.continueUninstall(false) },
            title = { Text("Aplicación no desinstalada") },
            text = { Text("¿Quieres continuar con las demás seleccionadas?") },
            confirmButton = { TextButton(onClick = { vm.continueUninstall(true) }) { Text("Continuar") } },
            dismissButton = { TextButton(onClick = { vm.continueUninstall(false) }) { Text("Detener") } }
        )
    }
}
