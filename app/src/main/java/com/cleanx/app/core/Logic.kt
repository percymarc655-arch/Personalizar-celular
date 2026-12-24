package com.cleanx.app.core

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/* Lógica pura (sin dependencias de Android) para poder probarla con tests unitarios. */

const val DAY_MS = 24L * 60 * 60 * 1000
const val LARGE_FILE_BYTES = 50L * 1024 * 1024
const val OLD_DOWNLOAD_DAYS = 90
const val UNUSED_APP_DAYS = 30
const val MIN_DUPLICATE_BYTES = 10L * 1024

enum class Source { FILE, MEDIA, DOCUMENT }

enum class Category { IMAGE, VIDEO, AUDIO, DOCUMENT, DOWNLOAD, OTHER }

/**
 * @param key ruta canónica: identifica el archivo físico aunque llegue por dos orígenes distintos.
 * @param relativePath ruta relativa a la raíz del volumen.
 */
data class FileItem(
    val key: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val relativePath: String,
    val source: Source,
    val uri: String
)

data class DuplicateGroup(val files: List<FileItem>) {
    /** Se conserva la copia más antigua que no sea temporal. */
    val keeper: FileItem = files.minWith(
        compareBy<FileItem>({ isTemporary(it, Long.MAX_VALUE) }, { it.modified }, { it.key.length }, { it.key })
    )
    val extras: List<FileItem> = files.filter { it.key != keeper.key }
    val wasted: Long get() = extras.sumOf { it.size }
}

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng")
private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "m4v")
private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr")
private val DOC_EXT = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "odt", "ods", "odp", "csv", "epub", "rtf")
private val TEMP_EXT = setOf("tmp", "temp")
private val PARTIAL_EXT = setOf("crdownload", "part", "partial")

private fun ext(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

fun isDownload(item: FileItem): Boolean {
    val p = item.relativePath.lowercase(Locale.ROOT)
    return p.startsWith("download/") || p.startsWith("downloads/")
}

/** Categorías excluyentes: lo que está en Descargas cuenta solo como descarga. */
fun categoryOf(item: FileItem): Category = when {
    isDownload(item) -> Category.DOWNLOAD
    ext(item.name) in IMAGE_EXT -> Category.IMAGE
    ext(item.name) in VIDEO_EXT -> Category.VIDEO
    ext(item.name) in AUDIO_EXT -> Category.AUDIO
    ext(item.name) in DOC_EXT -> Category.DOCUMENT
    else -> Category.OTHER
}

/** Criterio conservador. Las descargas a medias deben llevar un día sin cambios. */
fun isTemporary(item: FileItem, now: Long): Boolean {
    val e = ext(item.name)
    if (e in TEMP_EXT) return now - item.modified > DAY_MS
    if (e in PARTIAL_EXT) return now - item.modified > DAY_MS
    return item.relativePath.split('/').dropLast(1).any { it.equals(".thumbnails", ignoreCase = true) }
}

fun isOldDownload(item: FileItem, now: Long): Boolean =
    isDownload(item) && item.modified > 0 && now - item.modified > OLD_DOWNLOAD_DAYS * DAY_MS

fun interface Opener {
    fun open(item: FileItem): InputStream?
}

/** Duplicados en tres pasos: tamaño, hash de los primeros 64 KB y SHA-256 completo. */
fun findDuplicates(
    files: List<FileItem>,
    opener: Opener,
    checkCancelled: () -> Unit = {},
    onProgress: (Int, Int) -> Unit = { _, _ -> }
): List<DuplicateGroup> {
    val bySize = files.distinctBy { it.key }
        .filter { it.size >= MIN_DUPLICATE_BYTES }
        .groupBy { it.size }
        .values.filter { it.size > 1 }
    val total = bySize.sumOf { it.size }
    var done = 0
    val buffer = ByteArray(64 * 1024)

    fun hash(item: FileItem, limit: Long): String? = try {
        opener.open(item)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            while (read < limit) {
                checkCancelled()
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - read).toInt())
                if (n < 0) break
                digest.update(buffer, 0, n)
                read += n
            }
            // Un archivo que cambió o se leyó a medias nunca se marca como duplicado.
            if (read < minOf(limit, item.size)) null
            else digest.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }

    val result = mutableListOf<DuplicateGroup>()
    for (sameSize in bySize) {
        val partial = sameSize.groupBy { item ->
            onProgress(++done, total)
            hash(item, buffer.size.toLong())
        }
        for ((head, candidates) in partial) {
            if (head == null || candidates.size < 2) continue
            candidates.groupBy { hash(it, Long.MAX_VALUE) }
                .filter { (h, g) -> h != null && g.size > 1 }
                .values.forEach { result += DuplicateGroup(it) }
        }
    }
    return result.sortedByDescending { it.wasted }
}

/** Si la selección incluye todas las copias de un grupo, quita la que debe conservarse. */
fun protectOneCopy(selected: Set<String>, groups: List<DuplicateGroup>): Set<String> {
    val result = selected.toMutableSet()
    for (g in groups) if (g.files.all { it.key in result }) result -= g.keeper.key
    return result
}

/** Espacio recuperable sin contar dos veces un archivo que cumple varios criterios. */
fun junkFiles(files: List<FileItem>, groups: List<DuplicateGroup>, now: Long): List<FileItem> =
    (groups.flatMap { it.extras } +
        files.filter { isTemporary(it, now) || isOldDownload(it, now) })
        .distinctBy { it.key }
        .let { list ->
            val safe = protectOneCopy(list.map { it.key }.toSet(), groups)
            list.filter { it.key in safe }
        }

/** Sin registro de uso, cuenta desde la instalación: una app recién instalada no es "sin uso". */
fun isUnused(lastUsed: Long?, installed: Long, now: Long): Boolean =
    now - maxOf(lastUsed ?: 0L, installed) > UNUSED_APP_DAYS * DAY_MS

fun formatBytes(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes / 1000.0
    var i = 0
    while (v >= 999.95 && i < units.lastIndex) {
        v /= 1000.0
        i++
    }
    return String.format(Locale.US, "%.1f %s", v, units[i])
}
