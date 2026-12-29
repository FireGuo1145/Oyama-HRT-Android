package uk.mahiro.hrt.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.mahiro.hrt.data.BackupCodec
import uk.mahiro.hrt.data.HrtAppData
import java.io.File
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val file = File(applicationContext.filesDir, "oyama_hrt_local_v1.json")
        if (!file.exists()) return@withContext Result.success()

        var data = runCatching {
            BackupCodec.json.decodeFromString(HrtAppData.serializer(), file.readText())
        }.getOrNull() ?: return@withContext Result.success()

        val enabledTargets = data.backupTargets.filter { it.enabled }
        if (enabledTargets.isEmpty()) return@withContext Result.success()

        var anyHardFailure = false
        for (target in enabledTargets) {
            val outcome = SyncEngine.syncTarget(data, target)
            data = outcome.updatedData
            if (outcome.status == "ERROR") anyHardFailure = true
        }

        runCatching {
            val tmp = File(applicationContext.filesDir, "oyama_hrt_local_v1.json.tmp")
            tmp.writeText(BackupCodec.json.encodeToString(HrtAppData.serializer(), data))
            tmp.renameTo(file)
        }

        if (anyHardFailure && runAttemptCount < 2) Result.retry() else Result.success()
    }
}

object AutoBackupScheduler {

    private const val PERIODIC_WORK_NAME = "oyama_hrt_auto_backup_periodic"
    private const val DEBOUNCED_WORK_NAME = "oyama_hrt_auto_backup_debounced"

    private fun constraintsFor(settings: AutoBackupSettings): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

    fun applySchedule(context: Context, settings: AutoBackupSettings, hasEnabledTargets: Boolean) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            if (!settings.enabled || !hasEnabledTargets) {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                return
            }
            val interval = settings.intervalMinutes.coerceAtLeast(15).toLong()
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(interval, TimeUnit.MINUTES)
                .setConstraints(constraintsFor(settings))
                .build()
            wm.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    fun scheduleDebouncedSync(context: Context, settings: AutoBackupSettings, hasEnabledTargets: Boolean) {
        if (!settings.enabled || !settings.syncOnChange || !hasEnabledTargets) return
        runCatching {
            val wm = WorkManager.getInstance(context)
            val req = OneTimeWorkRequestBuilder<AutoBackupWorker>()
                .setInitialDelay(15, TimeUnit.SECONDS)
                .setConstraints(constraintsFor(settings))
                .build()
            wm.enqueueUniqueWork(DEBOUNCED_WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
