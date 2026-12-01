package com.flipperdevices.bottombar.impl.apps

import android.content.Context
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import com.flipperdevices.bridge.connection.feature.appstart.api.FAppStartFeatureApi
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureProvider
import com.flipperdevices.bridge.connection.feature.provider.api.getSync
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.ktx.jre.FlipperDispatchers
import com.flipperdevices.ui.decompose.ScreenDecomposeComponent
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path
import uk.kulikov.metro.assisted.ContributesAssistedFactory
import com.flipperdevices.core.ui.res.R as DesignSystem

data class BuiltInApp(
    val title: String,
    @DrawableRes val iconRes: Int,
    val flipperName: String,
    val color: Long
)

val BUILT_IN_APPS = listOf(
    BuiltInApp("Sub-GHz", DesignSystem.drawable.ic_fileformat_sub, "Sub-GHz", 0xFFFF8C29),
    BuiltInApp("RFID", DesignSystem.drawable.ic_fileformat_rf, "125 kHz RFID", 0xFF7B61FF),
    BuiltInApp("NFC", DesignSystem.drawable.ic_fileformat_nfc, "NFC", 0xFF21C063),
    BuiltInApp("Infrared", DesignSystem.drawable.ic_fileformat_ir, "Infrared", 0xFFE5484D)
)

data class FapApp(
    val name: String,
    val path: Path,
    val folder: String
)

@ContributesAssistedFactory(AppGraph::class, AppsScreenComponent.Factory::class)
class AppsScreenComponent @AssistedInject constructor(
    @Assisted componentContext: ComponentContext,
    private val fFeatureProvider: FFeatureProvider,
    private val repository: FapAppsRepository,
    private val context: Context
) : ScreenDecomposeComponent(componentContext) {
    private val scope = coroutineScope(FlipperDispatchers.workStealingDispatcher)
    private val openFolder = MutableStateFlow<String?>(null)

    private val backCallback = BackCallback(isEnabled = false) {
        closeFolder()
    }

    init {
        backHandler.register(backCallback)
        repository.ensureLoaded()
    }

    fun selectFolder(category: String) {
        openFolder.value = category
        backCallback.isEnabled = true
    }

    fun closeFolder() {
        openFolder.value = null
        backCallback.isEnabled = false
    }

    fun toggleFavorite(app: FapApp) {
        repository.toggleFavorite(app)
    }

    fun refresh() {
        repository.refresh()
    }

    fun openBuiltIn(app: BuiltInApp) {
        scope.launch {
            val api = fFeatureProvider.getSync<FAppStartFeatureApi>()
            if (api == null) {
                toast("Connect Flipper first")
                return@launch
            }
            toast("Opening ${app.title}...")
            val result = api.startAppByName(app.flipperName)
            if (result.isFailure) {
                toast("Can't open ${app.title}")
            }
        }
    }

    fun openFap(app: FapApp) {
        scope.launch {
            val api = fFeatureProvider.getSync<FAppStartFeatureApi>()
            if (api == null) {
                toast("Connect Flipper first")
                return@launch
            }
            val display = formatAppDisplayName(app.name)
            toast("Opening $display...")
            val result = api.startApp(app.path)
            if (result.isSuccess) {
                repository.recordLaunch(app.path.toString())
            } else {
                toast("Can't open $display")
            }
        }
    }

    private suspend fun toast(text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    @Composable
    override fun Render() {
        val uiState by repository.state.collectAsState()
        val currentFolder by openFolder.collectAsState()
        AppsScreen(
            state = uiState,
            openFolder = currentFolder,
            onOpenFolder = ::selectFolder,
            onCloseFolder = ::closeFolder,
            onToggleFavorite = ::toggleFavorite,
            onRefresh = ::refresh,
            onOpenBuiltIn = ::openBuiltIn,
            onOpenFap = ::openFap
        )
    }

    interface Factory {
        operator fun invoke(componentContext: ComponentContext): AppsScreenComponent
    }
}
