package com.example

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.cloud.CloudOrchestrator
import com.example.data.local.AppPreferencesStore
import com.example.data.local.SecurePanelStore
import com.example.data.local.StrataDatabase
import com.example.data.model.AppLanguage
import com.example.data.remote.ModSearchApiService
import com.example.data.remote.PanelSessionCoordinator
import com.example.data.repository.FileRepository
import com.example.data.repository.InstanceRepository
import com.example.data.repository.McsmApiExecutor
import com.example.data.repository.PanelRepository
import com.example.data.repository.ScheduleRepository
import com.example.data.repository.TerminalRepository
import com.example.worker.NotificationHelper
import com.example.worker.PanelMonitorWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val database = StrataDatabase.getInstance(context)
    val secureStore = SecurePanelStore(context)
    val prefsStore = AppPreferencesStore(context)
    val coordinator = PanelSessionCoordinator(secureStore)
    val apiExecutor = McsmApiExecutor(coordinator)
    val modSearchService = ModSearchApiService()

    val panelRepository = PanelRepository(
        panelDao = database.panelDao(),
        offlineCacheDao = database.offlineCacheDao(),
        secureStore = secureStore,
        prefsStore = prefsStore,
        coordinator = coordinator,
        executor = apiExecutor
    )

    val instanceRepository = InstanceRepository(
        executor = apiExecutor,
        offlineCacheDao = database.offlineCacheDao(),
        instanceTagDao = database.instanceTagDao()
    )

    val terminalRepository = TerminalRepository(
        context = context,
        executor = apiExecutor,
        coordinator = coordinator,
        commandHistoryDao = database.commandHistoryDao()
    )

    val fileRepository = FileRepository(
        context = context,
        executor = apiExecutor,
        coordinator = coordinator
    )

    val scheduleRepository = ScheduleRepository(
        executor = apiExecutor
    )

    val cloudOrchestrator = CloudOrchestrator(
        cloudBindingDao = database.cloudBindingDao(),
        secureStore = secureStore,
        panelRepository = panelRepository,
        coordinator = coordinator
    )
}

class StrataApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)
        schedulePeriodicMonitor()

        appScope.launch {
            val prefs = container.prefsStore.state.first()
            applyAppLanguage(prefs.appLanguage)
        }
    }

    private fun schedulePeriodicMonitor() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<PanelMonitorWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            PanelMonitorWorker.UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        fun applyAppLanguage(language: AppLanguage) {
            val locales = when (language) {
                AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                AppLanguage.ZH -> LocaleListCompat.forLanguageTags("zh-CN")
                AppLanguage.EN -> LocaleListCompat.forLanguageTags("en")
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }
}
