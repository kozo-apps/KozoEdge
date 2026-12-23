package com.kozo.kozoedge

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.repository.KozoEdgeRepository
import com.kozo.kozoedge.data.settings.AppSettingsStore
import com.kozo.kozoedge.domain.ModelResolver
import com.kozo.kozoedge.domain.PromptBuilder
import com.kozo.kozoedge.download.ModelStorageManager
import com.kozo.kozoedge.inference.InferenceManager
import com.kozo.kozoedge.inference.LiteRtLmEngineFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: KozoEdgeDatabase = KozoEdgeDatabase.create(appContext)
    val settingsStore: AppSettingsStore = AppSettingsStore(appContext)
    val repository: KozoEdgeRepository = KozoEdgeRepository(database, settingsStore)
    val modelResolver: ModelResolver = ModelResolver()
    val promptBuilder: PromptBuilder = PromptBuilder()
    val storageManager: ModelStorageManager = ModelStorageManager(appContext, repository)
    val inferenceManager: InferenceManager = InferenceManager(
        cacheDirPath = appContext.cacheDir.absolutePath,
        nativeLibraryDir = appContext.applicationInfo.nativeLibraryDir,
        engineFactory = LiteRtLmEngineFactory(),
    )
}

class KozoEdgeApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        appScope.launch {
            container.repository.seedStarterPresetsIfNeeded()
            container.storageManager.reconcileModelFiles()
        }

        // Respect `auto_unload_on_background`: cleanly release the LiteRT-LM engine when
        // the app moves to the background to free RAM and avoid battery drain.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    appScope.launch {
                        if (container.repository.getSettings().autoUnloadOnBackground) {
                            container.inferenceManager.unloadEngine()
                        }
                    }
                }
            },
        )
    }
}
