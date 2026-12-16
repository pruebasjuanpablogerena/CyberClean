package com.cybercleaner.app.data.repository

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import com.cybercleaner.app.domain.model.AppInfo
import com.cybercleaner.app.domain.model.BackgroundApp
import com.cybercleaner.app.domain.model.RamInfo
import com.cybercleaner.app.domain.model.StorageInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SystemCleanerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val activityManager: ActivityManager,
    private val packageManager: PackageManager,
) {
    fun readStorage(): StorageInfo {
        return try {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            val total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT)
            val free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
            StorageInfo(total, (total - free).coerceAtLeast(0), free)
        } catch (e: Exception) {
            val stat = StatFs(Environment.getDataDirectory().path)
            val total = stat.totalBytes
            val free = stat.availableBytes
            StorageInfo(total, total - free, free)
        }
    }

    fun readRam(): RamInfo {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return RamInfo(info.totalMem, (info.totalMem - info.availMem).coerceAtLeast(0), info.availMem, info.lowMemory)
    }

    private val homePackage: String? by lazy {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }

    private fun isUserFacing(info: ApplicationInfo): Boolean {
        val isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val updatedSystem = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        return (!isSystem || updatedSystem) &&
            packageManager.getLaunchIntentForPackage(info.packageName) != null &&
            info.packageName != context.packageName &&
            info.packageName != homePackage
    }

    /**
     * Android moderno no permite ver los procesos de otras apps, así que se usa el historial de uso
     * (requiere PACKAGE_USAGE_STATS) para listar las apps abiertas en las últimas 24 h, que son
     * las candidatas a estar en segundo plano.
     */
    suspend fun listRecentBackgroundApps(): List<BackgroundApp> = withContext(Dispatchers.IO) {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - TimeUnit.HOURS.toMillis(24), now)
            ?: return@withContext emptyList()
        stats.asSequence()
            .filter { it.lastTimeUsed > 0 }
            .groupBy { it.packageName }
            .mapNotNull { (pkg, list) ->
                val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
                if (!isUserFacing(info)) return@mapNotNull null
                BackgroundApp(pkg, packageManager.getApplicationLabel(info).toString(), list.maxOf { it.lastTimeUsed })
            }
            .sortedByDescending { it.lastUsedMs }
    }

    /** Cierra procesos en segundo plano y devuelve la RAM realmente liberada (medida). */
    suspend fun killBackground(packages: Collection<String>): Long = withContext(Dispatchers.IO) {
        val before = readRam().availableBytes
        packages.forEach { runCatching { activityManager.killBackgroundProcesses(it) } }
        delay(1200)
        (readRam().availableBytes - before).coerceAtLeast(0)
    }

    suspend fun listInstalledApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val now = System.currentTimeMillis()
        val usage = runCatching { usm.queryAndAggregateUsageStats(now - TimeUnit.DAYS.toMillis(90), now) }
            .getOrNull().orEmpty()

        packageManager.getInstalledApplications(0)
            .filter { isUserFacing(it) }
            .map { info ->
                val stats = runCatching {
                    ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, info.packageName, Process.myUserHandle())
                }.getOrNull()
                val u = usage[info.packageName]
                AppInfo(
                    packageName = info.packageName,
                    label = packageManager.getApplicationLabel(info).toString(),
                    lastUsedMs = maxOf(u?.lastTimeVisible ?: 0L, u?.lastTimeUsed ?: 0L),
                    sizeBytes = stats?.let { it.appBytes + it.dataBytes } ?: 0L,
                    cacheBytes = stats?.cacheBytes ?: 0L,
                )
            }
    }

    fun isInstalled(packageName: String): Boolean =
        runCatching { packageManager.getPackageInfo(packageName, 0) }.isSuccess

    /** Limpia la caché propia de CyberClean. */
    fun clearOwnCache(): Long {
        var freed = 0L
        listOfNotNull(context.cacheDir, context.externalCacheDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                val size = if (f.isDirectory) f.walkBottomUp().filter { it.isFile }.sumOf { it.length() } else f.length()
                if (f.deleteRecursively()) freed += size
            }
        }
        return freed
    }

    fun openAppDetails(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
