package com.flipperdevices.bridge.connection.device.fzero.impl.api

import com.flipperdevices.bridge.connection.device.fzero.api.FZeroDeviceApi
import com.flipperdevices.bridge.connection.device.fzero.impl.utils.FZeroFeatureClassToEnumMapper
import com.flipperdevices.bridge.connection.feature.common.api.FDeviceFeature
import com.flipperdevices.bridge.connection.feature.common.api.FDeviceFeatureApi
import com.flipperdevices.bridge.connection.feature.common.api.FOnDeviceReadyFeatureApi
import com.flipperdevices.bridge.connection.feature.common.api.FUnsafeDeviceFeatureApi
import com.flipperdevices.bridge.connection.transport.common.api.FConnectedDeviceApi
import com.flipperdevices.core.buildkonfig.BuildKonfig
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.error
import com.flipperdevices.core.log.info
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.kulikov.metro.assisted.ContributesAssistedFactory
import java.util.EnumMap
import kotlin.reflect.KClass

@ContributesAssistedFactory(AppGraph::class, FZeroDeviceApi.Factory::class)
class FZeroDeviceApiImpl @AssistedInject constructor(
    @Assisted private val scope: CoroutineScope,
    @Assisted private val connectedDevice: FConnectedDeviceApi,
    onReadyFeaturesApiFactories: Set<FOnDeviceReadyFeatureApi.Factory>,
    private val factories: Map<FDeviceFeature, FDeviceFeatureApi.Factory>
) : FZeroDeviceApi, FUnsafeDeviceFeatureApi, LogTagProvider {
    override val TAG = "FZeroDeviceApi"

    private val deferredFeatures = EnumMap<FDeviceFeature, CompletableDeferred<FDeviceFeatureApi?>>(
        FDeviceFeature::class.java
    )
    private val mapLock = Any()

    init {
        if (BuildKonfig.CRASH_APP_ON_FAILED_CHECKS) {
            FDeviceFeature.entries.forEach { key ->
                checkNotNull(factories[key]) { "Not found factory for $key" }
            }
        }

        scope.launch {
            callAllOnReadyDeviceFeatures(onReadyFeaturesApiFactories)
        }
    }

    override suspend fun <T : FDeviceFeatureApi> get(clazz: KClass<T>): T? = getUnsafe(clazz)

    override suspend fun <T : FDeviceFeatureApi> getUnsafe(clazz: KClass<T>): T? {
        val deviceFeature = FZeroFeatureClassToEnumMapper.get(clazz) ?: return null
        val featureApi = getFeatureApi(deviceFeature)
        if (!clazz.isInstance(featureApi)) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return featureApi as? T
    }

    private suspend fun getFeatureApi(feature: FDeviceFeature): FDeviceFeatureApi? {
        val existing: CompletableDeferred<FDeviceFeatureApi?>?
        val created: CompletableDeferred<FDeviceFeatureApi?>?
        synchronized(mapLock) {
            val cached = deferredFeatures[feature]
            if (cached != null) {
                existing = cached
                created = null
            } else {
                existing = null
                created = CompletableDeferred<FDeviceFeatureApi?>().also {
                    deferredFeatures[feature] = it
                }
            }
        }
        if (existing != null) {
            return existing.await()
        }
        val newDeferred = requireNotNull(created)
        val featureApi = try {
            val factory = factories[feature]
            if (factory == null) {
                error { "Fail to find factory for feature $feature" }
                null
            } else {
                info { "$feature feature start creation..." }
                factory(
                    unsafeFeatureDeviceApi = this,
                    scope = scope,
                    connectedDevice = connectedDevice
                ).also {
                    if (it == null) {
                        error { "Fail to create $feature!" }
                    } else {
                        info { "$feature feature creation successful!" }
                    }
                }
            }
        } catch (t: Throwable) {
            newDeferred.completeExceptionally(t)
            throw t
        }
        newDeferred.complete(featureApi)
        return featureApi
    }

    private suspend fun callAllOnReadyDeviceFeatures(
        factories: Set<FOnDeviceReadyFeatureApi.Factory>
    ) = coroutineScope {
        factories.forEach { factory ->
            launch {
                try {
                    val featureApi = factory(
                        unsafeFeatureDeviceApi = this@FZeroDeviceApiImpl,
                        scope = scope,
                        connectedDevice = connectedDevice
                    )
                    featureApi?.onReady()
                } catch (e: Throwable) {
                    error(e) { "Failed init on ready device factory $factory" }
                }
            }
        }
    }
}
