package com.cleanx.app.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.cleanx.app.core.FileItem
import com.cleanx.app.core.Source
import java.io.File
import java.io.InputStream
import java.nio.file.Files

const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

class FileRepository(private val context: Context) {
    private val resolver = context.contentResolver

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Acceso completo: Android 11+ "Acceso a todos los archivos"; antes, permisos clásicos. */
    fun hasFullAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else granted(Manifest.permission.READ_EXTERNAL_STORAGE) &&
            granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)

    fun hasMediaAccess(): Boolean = hasFullAccess() || when {
        Build.VERSION.SDK_INT >= 34 &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> true
        Build.VERSION.SDK_INT >= 33 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) ||
                granted(Manifest.permission.READ_MEDIA_VIDEO) ||
                granted(Manifest.permission.READ_MEDIA_AUDIO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        )
        Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }

    fun savedFolders(): List<Uri> =
        resolver.persistedUriPermissions.filter { it.isWritePermission }.map { it.uri }

    /** Los distintos orígenes se unen por ruta: un archivo nunca aparece dos veces. */
    fun scan(checkCancelled: () -> Unit, onCount: (Int) -> Unit): List<FileItem> {
        val found = LinkedHashMap<String, FileItem>()
        fun add(item: FileItem) {
            if (found.putIfAbsent(item.key, item) == null && found.size % 200 == 0) onCount(found.size)
        }
        if (hasFullAccess()) walk(checkCancelled, ::add)
        else if (hasMediaAccess()) queryMedia(checkCancelled, ::add)
        savedFolders().forEach { queryTree(it, checkCancelled, ::add) }
        onCount(found.size)
        return found.values.toList()
    }

    private val primaryRoot: String
        get() = Environment.getExternalStorageDirectory().absolutePath

    private fun walk(checkCancelled: () -> Unit, add: (FileItem) -> Unit) {
        val root = File(primaryRoot)
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            checkCancelled()
            val children = pending.removeLast().listFiles() ?: continue
            for (f in children) {
                // Ignora enlaces simbólicos y los datos privados de otras apps.
                if (Files.isSymbolicLink(f.toPath())) continue
                val relative = f.absolutePath.removePrefix("$primaryRoot/")
                if (f.isDirectory) {
                    if (relative != "Android/data" && relative != "Android/obb") pending.add(f)
                } else {
                    add(
                        FileItem(
                            f.absolutePath, f.name, f.length(), f.lastModified(),
                            relative, Source.FILE, Uri.fromFile(f).toString()
                        )
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMedia(checkCancelled: () -> Unit, add: (FileItem) -> Unit) {
        val collections = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        )
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATA
        )
        for (collection in collections) {
            try {
                resolver.query(collection, projection, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        checkCancelled()
                        val path = c.getString(4) ?: continue
                        val relative =
                            if (path.startsWith("$primaryRoot/")) path.removePrefix("$primaryRoot/")
                            else path.removePrefix("/storage/").substringAfter('/')
                        add(
                            FileItem(
                                path, c.getString(1) ?: path.substringAfterLast('/'),
                                c.getLong(2), c.getLong(3) * 1000, relative, Source.MEDIA,
                                ContentUris.withAppendedId(collection, c.getLong(0)).toString()
                            )
                        )
                    }
                }
            } catch (e: SecurityException) {
                // Permiso concedido solo para algunos tipos de contenido.
            }
        }
    }

    private val documentColumns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    /** Storage Access Framework: consulta directa, mucho más rápida que DocumentFile. */
    private fun queryTree(tree: Uri, checkCancelled: () -> Unit, add: (FileItem) -> Unit) {
        if (tree.authority != EXTERNAL_STORAGE_AUTHORITY) return
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val visited = HashSet<String>()
        while (pending.isNotEmpty()) {
            checkCancelled()
            val parent = pending.removeLast()
            if (!visited.add(parent)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            try {
                resolver.query(children, documentColumns, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0)
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                            pending.add(id)
                            continue
                        }
                        val volume = id.substringBefore(':')
                        val relative = id.substringAfter(':')
                        val base = when (volume) {
                            "primary" -> primaryRoot
                            "home" -> "$primaryRoot/Documents"
                            else -> "/storage/$volume"
                        }
                        val fullRelative = if (volume == "home") "Documents/$relative" else relative
                        add(
                            FileItem(
                                "$base/$relative", c.getString(1) ?: relative.substringAfterLast('/'),
                                c.getLong(3), c.getLong(4), fullRelative, Source.DOCUMENT,
                                DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                // Carpeta movida, borrada o permiso revocado: se omite.
            }
        }
    }

    fun open(item: FileItem): InputStream? = try {
        if (item.source == Source.FILE) File(item.key).inputStream()
        else resolver.openInputStream(Uri.parse(item.uri))
    } catch (e: Exception) {
        null
    }

    fun exists(item: FileItem): Boolean = currentStat(item) != null

    /** Comprueba justo antes de borrar que el archivo es el mismo que se analizó. */
    fun isUnchanged(item: FileItem): Boolean = currentStat(item) == (item.size to item.modified)

    private fun currentStat(item: FileItem): Pair<Long, Long>? = try {
        when (item.source) {
            Source.FILE -> File(item.key).takeIf { it.isFile }?.let { it.length() to it.lastModified() }
            Source.MEDIA -> stat(
                Uri.parse(item.uri), MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED, 1000
            )
            Source.DOCUMENT -> stat(
                Uri.parse(item.uri), DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED, 1
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun stat(uri: Uri, size: String, date: String, factor: Long): Pair<Long, Long>? =
        resolver.query(uri, arrayOf(size, date), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) to c.getLong(1) * factor else null
        }

    /** Borrado directo (archivos propios del acceso completo y documentos SAF). */
    fun deleteDirect(item: FileItem) {
        try {
            when (item.source) {
                Source.FILE -> if (File(item.key).delete()) {
                    MediaScannerConnection.scanFile(context, arrayOf(item.key), null, null)
                }
                Source.DOCUMENT -> DocumentsContract.deleteDocument(resolver, Uri.parse(item.uri))
                Source.MEDIA -> if (Build.VERSION.SDK_INT < 30) {
                    resolver.delete(Uri.parse(item.uri), null, null)
                }
            }
        } catch (e: Exception) {
            // El resultado real se verifica después con exists().
        }
    }

    /** Fotos, vídeos y audio en Android 11+: el sistema pide su propia confirmación. */
    fun systemDeleteRequest(items: List<FileItem>): IntentSender? =
        if (Build.VERSION.SDK_INT >= 30) {
            MediaStore.createDeleteRequest(resolver, items.map { Uri.parse(it.uri) }).intentSender
        } else null
}
