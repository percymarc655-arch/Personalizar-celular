package com.cleanx.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import com.cleanx.app.data.EXTERNAL_STORAGE_AUTHORITY
import com.cleanx.app.ui.CleanXApp
import com.cleanx.app.ui.CleanXTheme
import com.cleanx.app.ui.SystemActions

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            vm.onDeleteResult(it.resultCode == Activity.RESULT_OK)
        }

    private val uninstallLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            vm.onUninstallResult()
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            vm.refreshPermissions()
        }

    private val folderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                if (uri.authority == EXTERNAL_STORAGE_AUTHORITY) {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    vm.refreshPermissions()
                } else {
                    vm.message = "Elige una carpeta del teléfono o de la tarjeta SD."
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val actions = SystemActions(
            usageAccess = { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            fullAccess = {
                if (Build.VERSION.SDK_INT >= 30) {
                    open(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri(packageName))
                    )
                } else {
                    permissionLauncher.launch(vm.mediaPermissions)
                }
            },
            mediaAccess = { permissionLauncher.launch(vm.mediaPermissions) },
            addFolder = { folderLauncher.launch(null) },
            appSettings = {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(it)))
            },
            clearCaches = {
                // Diálogo del sistema; requiere acceso a todos los archivos.
                if (Build.VERSION.SDK_INT >= 30 && vm.fullAccess) {
                    open(Intent(StorageManager.ACTION_CLEAR_APP_CACHE))
                } else {
                    open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                }
            }
        )

        setContent {
            CleanXTheme {
                LaunchedEffect(vm.deleteRequest) {
                    vm.consumeDeleteRequest()?.let {
                        deleteLauncher.launch(IntentSenderRequest.Builder(it).build())
                    }
                }
                LaunchedEffect(vm.uninstallRequest) {
                    vm.consumeUninstallRequest()?.let {
                        // Android muestra su propia confirmación para cada aplicación.
                        @Suppress("DEPRECATION")
                        val intent = Intent(Intent.ACTION_DELETE, packageUri(it))
                            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
                        try {
                            uninstallLauncher.launch(intent)
                        } catch (e: ActivityNotFoundException) {
                            vm.message = "Este dispositivo no permite desinstalar desde aquí."
                            vm.onUninstallResult()
                        }
                    }
                }
                CleanXApp(vm, actions)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }

    private fun packageUri(name: String) = Uri.fromParts("package", name, null)

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            vm.message = "Ajuste no disponible en este dispositivo."
        }
    }
}
