package com.flipperdevices.bridge.synchronization.impl.api

import androidx.datastore.core.DataStore
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureProvider
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureStatus
import com.flipperdevices.bridge.connection.feature.provider.api.get
import com.flipperdevices.bridge.connection.feature.storage.api.FStorageFeatureApi
import com.flipperdevices.bridge.synchronization.api.SynchronizationApi
import com.flipperdevices.bridge.synchronization.api.SynchronizationState
import com.flipperdevices.bridge.synchronization.impl.SynchronizationTask
import com.flipperdevices.core.buildkonfig.BuildKonfig
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.ktx.jre.FlipperDispatchers
import com.flipperdevices.core.ktx.jre.runBlockingWithLog
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import com.flipperdevices.core.preference.pb.Settings
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

@SingleIn(AppGraph::class)
@ContributesBinding(AppGraph::class, binding<SynchronizationApi>())
@Suppress("LongParameterList")
class SynchronizationApiImpl @Inject constructor(
    private val synchronizationTaskBuilder: SynchronizationTask.Builder,
    private val dataStore: DataStore<Settings>,
    featureProvider: FFeatureProvider
) : SynchronizationApi, LogTagProvider {
    override val TAG = "SynchronizationApi-${hashCode()}"

    private val scope = CoroutineScope(SupervisorJob() + FlipperDispatchers.workStealingDispatcher)
    private val isLaunched = AtomicBoolean(false)
    private val synchronizationState = MutableStateFlow<SynchronizationState>(
        SynchronizationState.NotStarted
    )
    private var synchronizationTask: SynchronizationTask? = null
    private var markDirty = false
    private var lastStorageApi: FStorageFeatureApi? = null

    init {
        // Automatically trigger sync whenever a new Flipper storage session becomes ready,
        // even if connection happened long after app startup.
        featureProvider.get<FStorageFeatureApi>()
            .distinctUntilChangedBy { status ->
                when (status) {
                    is FFeatureStatus.Supported -> status.featureApi
                    else -> null
                }
            }
            .onEach { status ->
                if (status is FFeatureStatus.Supported && status.featureApi !== lastStorageApi) {
                    lastStorageApi = status.featureApi
                    info { "Storage feature ready, auto-starting synchronization" }
                    startSynchronization(force = false)
                } else if (status !is FFeatureStatus.Supported) {
                    lastStorageApi = null
                }
            }
            .launchIn(scope)
    }

    @Synchronized
    override fun startSynchronization(force: Boolean) {
        info { "Request synchronization..." }
        if (!isLaunched.compareAndSet(false, true)) {
            if (force) {
                markDirty = true
            }
            info { "Synchronization skipped, because we already in synchronization" }
            return
        }
        if (BuildKonfig.CRASH_APP_ON_FAILED_CHECKS && !force) { // Option only for debug build
            if (runBlockingWithLog { dataStore.data.first().skip_auto_sync_in_debug }) {
                isLaunched.compareAndSet(true, false)
                return
            }
        }
        markDirty = false
        val localSynchronizationTask = synchronizationTaskBuilder.build()
        info { "Create synchronization task ${localSynchronizationTask.hashCode()}" }

        localSynchronizationTask.start(input = Unit) { taskState ->
            synchronizationState.update { taskState }
            if (taskState == SynchronizationState.Finished) {
                localSynchronizationTask.onStop()
                isLaunched.compareAndSet(true, false)
                info { "Mark launched false" }
                if (markDirty) {
                    startSynchronization()
                }
            }
        }
        synchronizationTask = localSynchronizationTask
    }

    override suspend fun stop() {
        markDirty = false
        synchronizationTask?.onStop()
    }

    override fun isSynchronizationRunning() = isLaunched.get()

    override fun getSynchronizationState(): StateFlow<SynchronizationState> {
        return synchronizationState
    }
}
