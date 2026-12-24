package com.cleanx.app

import android.app.Application
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cleanx.app.core.Category
import com.cleanx.app.core.DuplicateGroup
import com.cleanx.app.core.FileItem
import com.cleanx.app.core.LARGE_FILE_BYTES
import com.cleanx.app.core.Source
import com.cleanx.app.core.categoryOf
import com.cleanx.app.core.findDuplicates
import com.cleanx.app.core.isOldDownload
import com.cleanx.app.core.isTemporary
import com.cleanx.app.core.isUnused
import com.cleanx.app.core.junkFiles
import com.cleanx.app.core.protectOneCopy
import com.cleanx.app.data.AppItem
import com.cleanx.app.data.AppRepository
import com.cleanx.app.data.FileRepository
import com.cleanx.app.data.StorageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Results(
    val files: List<FileItem> = emptyList(),
    val duplicates: List<DuplicateGroup> = emptyList(),
    val apps: List<AppItem> = emptyList(),
    val large: List<FileItem> = emptyList(),
    val temporary: List<FileItem> = emptyList(),
    val oldDownloads: List<FileItem> = emptyList(),
    val junk: List<FileItem> = emptyList(),
    val categories: Map<Category, Long> = emptyMap(),
    val unusedApps: List<AppItem> = emptyList()
)

private fun buildResults(
    files: List<FileItem>,
    groups: List<DuplicateGroup>,
    apps: List<AppItem>,
    usageAccess: Boolean
): Results {
    val now = System.currentTimeMillis()
    return Results(
        files = files,
        duplicates = groups,
        apps = apps,
        large = files.filter { it.size >= LARGE_FILE_BYTES }.sortedByDescending { it.size },
        temporary = files.filter { isTemporary(it, now) }.sortedByDescending { it.size },
        oldDownloads = files.filter { isOldDownload(it, now) }.sortedByDescending { it.size },
        junk = junkFiles(files, groups, now),
        categories = files.groupBy { categoryOf(it) }.mapValues { e -> e.value.sumOf { it.size } },
        // Sin permiso de uso no se puede afirmar que una app esté sin usar.
        unusedApps = if (usageAccess) {
            apps.filter { isUnused(it.lastUsed, it.installed, now) }.sortedByDescending { it.size }
        } else emptyList()
    )
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val fileRepo = FileRepository(application)
    val appRepo = AppRepository(application)
    private val prefs = application.getSharedPreferences("cleanx", Context.MODE_PRIVATE)

    var storage by mutableStateOf(appRepo.storageInfo())
        private set
    var results by mutableStateOf<Results?>(null)
        private set
    var scanStatus by mutableStateOf<String?>(null)
        private set
    var deleting by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var recoveredTotal by mutableStateOf(prefs.getLong("recovered", 0L))
        private set
    var lastRecovered by mutableStateOf<Long?>(null)
        private set

    var usageAccess by mutableStateOf(false)
        private set
    var fullAccess by mutableStateOf(false)
        private set
    var mediaAccess by mutableStateOf(false)
        private set
    var folders by mutableStateOf<List<Uri>>(emptyList())
        private set

    /** Solicitudes al sistema: la Activity las consume una sola vez. */
    var deleteRequest by mutableStateOf<IntentSender?>(null)
        private set
    var uninstallRequest by mutableStateOf<String?>(null)
        private set
    var askContinueUninstall by mutableStateOf(false)
        private set

    private var scanJob: Job? = null
    private var mediaQueue: List<FileItem> = emptyList()
    private var mediaBatch: List<FileItem> = emptyList()
    private var deletedSoFar: List<FileItem> = emptyList()
    private var skippedCount = 0
    private var uninstallQueue: List<AppItem> = emptyList()
    private var uninstalling: AppItem? = null

    val mediaPermissions: Array<String> get() = fileRepo.mediaPermissions()

    fun refreshPermissions() {
        usageAccess = appRepo.hasUsageAccess()
        fullAccess = fileRepo.hasFullAccess()
        mediaAccess = fileRepo.hasMediaAccess()
        folders = fileRepo.savedFolders()
        storage = appRepo.storageInfo()
    }

    fun scan() {
        if (scanJob?.isActive == true || deleting) return
        refreshPermissions()
        val withUsage = usageAccess
        scanStatus = "Preparando análisis…"
        scanJob = viewModelScope.launch {
            try {
                results = withContext(Dispatchers.IO) {
                    val check = { ensureActive() }
                    val files = fileRepo.scan(check) { scanStatus = "$it archivos encontrados" }
                    scanStatus = "Analizando aplicaciones…"
                    val apps = appRepo.loadApps(check)
                    val groups = findDuplicates(files, { fileRepo.open(it) }, check) { done, total ->
                        if (done % 20 == 0 || done == total) scanStatus = "Buscando duplicados: $done de $total"
                    }
                    buildResults(files, groups, apps, withUsage)
                }
                lastRecovered = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "No se pudo completar el análisis: ${e.message}"
            } finally {
                scanStatus = null
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanStatus = null
    }

    /** Solo se llama después de que el usuario confirma en el diálogo de CleanX. */
    fun delete(keys: Set<String>, protectCopies: Boolean) {
        val current = results ?: return
        if (deleting || scanStatus != null) return
        val safe = if (protectCopies) protectOneCopy(keys, current.duplicates) else keys
        val targets = current.files.filter { it.key in safe }
        if (targets.isEmpty()) return
        deleting = true
        viewModelScope.launch {
            val (direct, media, skipped) = withContext(Dispatchers.IO) {
                // En la vista de duplicados, la copia conservada debe seguir existiendo intacta.
                val orphaned = if (protectCopies) {
                    current.duplicates.filter { !fileRepo.isUnchanged(it.keeper) }
                        .flatMap { it.files }.map { it.key }.toSet()
                } else emptySet()
                val valid = targets.filter { it.key !in orphaned && fileRepo.isUnchanged(it) }
                val (media, direct) = valid.partition {
                    it.source == Source.MEDIA && android.os.Build.VERSION.SDK_INT >= 30
                }
                direct.forEach { fileRepo.deleteDirect(it) }
                Triple(direct, media, targets.size - valid.size)
            }
            deletedSoFar = direct
            skippedCount = skipped
            mediaQueue = media
            nextMediaBatch()
        }
    }

    private fun nextMediaBatch() {
        if (mediaQueue.isEmpty()) return finishDeletion()
        mediaBatch = mediaQueue.take(500)
        mediaQueue = mediaQueue.drop(500)
        try {
            deleteRequest = fileRepo.systemDeleteRequest(mediaBatch)
            if (deleteRequest == null) finishDeletion()
        } catch (e: Exception) {
            message = "Android no permitió solicitar el borrado."
            finishDeletion()
        }
    }

    fun consumeDeleteRequest(): IntentSender? = deleteRequest.also { deleteRequest = null }

    fun onDeleteResult(approved: Boolean) {
        if (approved) {
            deletedSoFar = deletedSoFar + mediaBatch
            nextMediaBatch()
        } else {
            mediaQueue = emptyList()
            finishDeletion()
        }
    }

    private fun finishDeletion() {
        val attempted = deletedSoFar
        deletedSoFar = emptyList()
        mediaQueue = emptyList()
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { attempted.filter { !fileRepo.exists(it) } }
            val keys = removed.map { it.key }.toSet()
            val bytes = removed.sumOf { it.size }
            results?.let { old ->
                val groups = old.duplicates
                    .map { g -> g.files.filter { it.key !in keys } }
                    .filter { it.size > 1 }
                    .map { DuplicateGroup(it) }
                results = buildResults(old.files.filter { it.key !in keys }, groups, old.apps, usageAccess)
            }
            addRecovered(bytes)
            storage = appRepo.storageInfo()
            deleting = false
            val failed = attempted.size - removed.size + skippedCount
            message = "${removed.size} archivos eliminados" +
                if (failed > 0) " · $failed no se borraron (cambiaron, fueron cancelados o sin permiso)" else ""
        }
    }

    private fun addRecovered(bytes: Long) {
        lastRecovered = bytes
        recoveredTotal += bytes
        prefs.edit().putLong("recovered", recoveredTotal).apply()
    }

    fun uninstall(packages: Set<String>) {
        if (uninstalling != null) return
        uninstallQueue = results?.apps.orEmpty().filter { it.packageName in packages }
        nextUninstall()
    }

    private fun nextUninstall() {
        uninstalling = uninstallQueue.firstOrNull()
        uninstallQueue = uninstallQueue.drop(1)
        uninstallRequest = uninstalling?.packageName
    }

    fun consumeUninstallRequest(): String? = uninstallRequest.also { uninstallRequest = null }

    /** Se comprueba si la app sigue instalada: el usuario puede haber cancelado. */
    fun onUninstallResult() {
        val app = uninstalling ?: return
        if (!appRepo.isInstalled(app.packageName)) {
            addRecovered(app.size)
            results?.let { old ->
                results = buildResults(
                    old.files, old.duplicates,
                    old.apps.filter { it.packageName != app.packageName }, usageAccess
                )
            }
            storage = appRepo.storageInfo()
            nextUninstall()
        } else if (uninstallQueue.isNotEmpty()) {
            askContinueUninstall = true
        } else {
            uninstalling = null
        }
    }

    fun continueUninstall(proceed: Boolean) {
        askContinueUninstall = false
        if (!proceed) uninstallQueue = emptyList()
        nextUninstall()
    }
}
