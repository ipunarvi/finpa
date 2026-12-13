package com.example.finpa.worker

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
import com.example.finpa.FinpaApplication
import java.util.concurrent.TimeUnit

class FinanceSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FinpaApplication ?: return Result.failure()
        val repo = app.container.repository
        val gmailAuth = app.container.gmailAuthManager
        val cloudSync = app.container.cloudSyncManager
        val prefs = app.container.userPreferences

        return try {
            repo.ensureSeeded()
            if (repo.hasSmsPermission()) {
                repo.syncSmsInbox(fullRescan = false)
            }
            val token = gmailAuth.getAccessTokenSilently()
            if (!token.isNullOrBlank()) {
                repo.syncGmailStatements(accessToken = token, fullRescan = false)
            }
            if (prefs.getSettings().cloudSyncEnabled) {
                val driveToken = gmailAuth.getDriveAccessTokenSilently()
                if (!driveToken.isNullOrBlank()) {
                    cloudSync.syncWithGoogleDrive(driveToken)
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "finpa_daily_finance_sync"
        private const val ONE_TIME_SMS_WORK_NAME = "finpa_sms_triggered_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<FinanceSyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancelPeriodicSync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }

        fun enqueueImmediateSmsSync(context: Context) {
            val request = OneTimeWorkRequestBuilder<FinanceSyncWorker>()
                .setInitialDelay(3, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_SMS_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
