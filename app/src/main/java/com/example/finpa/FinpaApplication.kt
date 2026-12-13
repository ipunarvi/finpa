package com.example.finpa

import android.app.Application
import android.content.Context
import com.example.finpa.data.ai.GeminiNanoStatementHelper
import com.example.finpa.data.gmail.GmailAuthManager
import com.example.finpa.data.gmail.GmailRestClient
import com.example.finpa.data.local.FinpaDatabase
import com.example.finpa.data.local.UserPreferences
import com.example.finpa.data.pdf.PdfUnlockManager
import com.example.finpa.data.security.CardPasswordVault
import com.example.finpa.data.sms.SmsReader
import com.example.finpa.data.sync.GoogleDriveSyncClient
import com.example.finpa.domain.CloudSyncManager
import com.example.finpa.domain.FinpaRepository
import com.example.finpa.worker.FinanceSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(context: Context) {
    val database: FinpaDatabase = FinpaDatabase.create(context)
    val passwordVault: CardPasswordVault = CardPasswordVault(context)
    val userPreferences: UserPreferences = UserPreferences(context)
    val smsReader: SmsReader = SmsReader(context)
    val pdfUnlockManager: PdfUnlockManager = PdfUnlockManager(context)
    val gmailAuthManager: GmailAuthManager = GmailAuthManager(context)
    val gmailRestClient: GmailRestClient = GmailRestClient()
    val driveSyncClient: GoogleDriveSyncClient = GoogleDriveSyncClient()
    val geminiNanoHelper: GeminiNanoStatementHelper = GeminiNanoStatementHelper(
        templateCacheFile = File(context.filesDir, "sms_ai_template_cache_v2.json")
    )

    val cloudSyncManager: CloudSyncManager = CloudSyncManager(
        context = context,
        db = database,
        passwordVault = passwordVault,
        userPreferences = userPreferences,
        driveClient = driveSyncClient
    )

    val repository: FinpaRepository = FinpaRepository(
        context = context,
        db = database,
        passwordVault = passwordVault,
        userPreferences = userPreferences,
        smsReader = smsReader,
        pdfUnlockManager = pdfUnlockManager,
        gmailRestClient = gmailRestClient,
        geminiNanoHelper = geminiNanoHelper
    )
}

class FinpaApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        appScope.launch {
            container.repository.ensureSeeded()
            val settings = container.userPreferences.getSettings()
            if (settings.autoBackgroundSync) {
                FinanceSyncWorker.schedulePeriodicSync(applicationContext)
            }
        }
    }

    override fun onTerminate() {
        container.geminiNanoHelper.close()
        super.onTerminate()
    }
}
