package com.cleanx.app.data

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.cleanx.app.core.DAY_MS
import java.io.File

data class AppItem(
    val packageName: String,
    val label: String,
    val installed: Long,
    /** null si Android no tiene registro de uso o falta el permiso. */
    val lastUsed: Long?,
    val opensLastWeek: Int,
    val foregroundMs: Long,
    val size: Long,
    val cache: Long,
    /** false: el tamaño corresponde solo al instalador (APK). */
    val exactSize: Boolean
)

data class StorageInfo(val total: Long, val free: Long) {
    val used: Long get() = total - free
}

class AppRepository(private val context: Context) {
    private val pm = context.packageManager
    private val icons = LruCache<String, Bitmap>(80)

    fun storageInfo(): StorageInfo {
        val stats = context.getSystemService(StorageStatsManager::class.java)
        return try {
            StorageInfo(
                stats.getTotalBytes(StorageManager.UUID_DEFAULT),
                stats.getFreeBytes(StorageManager.UUID_DEFAULT)
            )
        } catch (e: Exception) {
            val dir = context.filesDir
            StorageInfo(dir.totalSpace, dir.usableSpace)
        }
    }

    @Suppress("DEPRECATION")
    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Apps de usuario con icono en el lanzador (no requiere QUERY_ALL_PACKAGES). */
    @Suppress("DEPRECATION")
    fun loadApps(checkCancelled: () -> Unit): List<AppItem> {
        val usageAccess = hasUsageAccess()
        val lastUsed = HashMap<String, Long>()
        val foreground = HashMap<String, Long>()
        val opens = HashMap<String, Int>()
        if (usageAccess) readUsage(lastUsed, foreground, opens)

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val storage = context.getSystemService(StorageStatsManager::class.java)

        return pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .mapNotNull { name ->
                checkCancelled()
                try {
                    val info = pm.getPackageInfo(name, 0)
                    val app = info.applicationInfo ?: return@mapNotNull null
                    if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@mapNotNull null

                    var size = (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty())
                        .sumOf { File(it).length() }
                    var cache = 0L
                    var exact = false
                    if (usageAccess) {
                        try {
                            val s = storage.queryStatsForPackage(app.storageUuid, name, Process.myUserHandle())
                            size = s.appBytes + s.dataBytes
                            cache = s.cacheBytes
                            exact = true
                        } catch (e: Exception) {
                            // Se mantiene el tamaño del APK.
                        }
                    }
                    AppItem(
                        name, pm.getApplicationLabel(app).toString(), info.firstInstallTime,
                        lastUsed[name], opens[name] ?: 0, foreground[name] ?: 0L, size, cache, exact
                    )
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            }
    }

    private fun readUsage(
        lastUsed: MutableMap<String, Long>,
        foreground: MutableMap<String, Long>,
        opens: MutableMap<String, Int>
    ) {
        val usage = context.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()

        fun record(name: String, time: Long) {
            if (time > DAY_MS && time > (lastUsed[name] ?: 0L)) lastUsed[name] = time
        }
        // Android conserva el historial solo por un tiempo limitado.
        usage.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, now - 730 * DAY_MS, now)
            .orEmpty().forEach { record(it.packageName, it.lastTimeUsed) }
        usage.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, now - 90 * DAY_MS, now)
            .orEmpty().forEach {
                record(it.packageName, it.lastTimeUsed)
                foreground.merge(it.packageName, it.totalTimeInForeground, Long::plus)
            }

        val events = usage.queryEvents(now - 7 * DAY_MS, now) ?: return
        val event = UsageEvents.Event()
        var previous = ""
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                val name = event.packageName
                if (name != previous) opens.merge(name, 1, Int::plus)
                previous = name
                record(name, event.timeStamp)
            }
        }
    }

    fun isInstalled(packageName: String): Boolean = try {
        pm.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun icon(packageName: String): Bitmap? = icons.get(packageName) ?: try {
        pm.getApplicationIcon(packageName).toBitmap(96, 96).also { icons.put(packageName, it) }
    } catch (e: Exception) {
        null
    }
}
