package com.flipperdevices.bridge.connection.feature.appstart.impl.api

import com.flipperdevices.bridge.connection.feature.appstart.api.FAppStartFeatureApi
import com.flipperdevices.bridge.connection.feature.rpc.api.FRpcFeatureApi
import com.flipperdevices.bridge.connection.feature.rpc.model.wrapToRequest
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.info
import com.flipperdevices.protobuf.Main
import com.flipperdevices.protobuf.app.StartRequest
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import okio.Path

class FAppStartFeatureApiImpl @AssistedInject constructor(
    @Assisted private val rpcFeatureApi: FRpcFeatureApi,
) : FAppStartFeatureApi,
    LogTagProvider {
    override val TAG = "FAlarmFeatureApi"

    override suspend fun startApp(path: Path): Result<Unit> {
        info { "#startApp path: $path" }
        return rpcFeatureApi.requestOnce(
            Main(
                app_start_request = StartRequest(path.toString())
            ).wrapToRequest()
        ).map { }
    }

    override suspend fun startAppByName(name: String, args: String): Result<Unit> {
        info { "#startAppByName name: $name" }
        return rpcFeatureApi.requestOnce(
            Main(
                app_start_request = StartRequest(
                    name = name,
                    args = args
                )
            ).wrapToRequest()
        ).map { }
    }

    @AssistedFactory
    fun interface InternalFactory {
        operator fun invoke(
            rpcFeatureApi: FRpcFeatureApi,
        ): FAppStartFeatureApiImpl
    }
}
