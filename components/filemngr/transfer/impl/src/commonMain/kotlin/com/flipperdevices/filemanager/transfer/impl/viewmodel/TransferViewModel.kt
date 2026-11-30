package com.flipperdevices.filemanager.transfer.impl.viewmodel

import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureProvider
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureStatus
import com.flipperdevices.bridge.connection.feature.provider.api.get
import com.flipperdevices.bridge.connection.feature.storage.api.FStorageFeatureApi
import com.flipperdevices.bridge.connection.feature.storage.api.fm.FFileUploadApi
import com.flipperdevices.core.FlipperStorageProvider
import com.flipperdevices.core.log.LogTagProvider
import com.flipperdevices.core.log.error
import com.flipperdevices.core.ui.lifecycle.DecomposeViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import dev.zacsweers.metro.Inject

class TransferViewModel @Inject constructor(
    private val featureProvider: FFeatureProvider,
    private val storageProvider: FlipperStorageProvider,
) : DecomposeViewModel(), LogTagProvider {
    override val TAG = "FilesViewModel"

    private val _state = MutableStateFlow<State>(State.Pending)
    val state = _state.asStateFlow()

    private val featureMutex = Mutex()
    private var featureJob: Job? = null
    private val moveMutex = Mutex()
    private var moveJob: Job? = null

    private suspend fun move(
        uploadApi: FFileUploadApi,
        oldPaths: List<Path>,
        targetDir: Path
    ) {
        oldPaths.map { oldPath ->
            val targetPath = targetDir.resolve(oldPath.name)
            uploadApi.move(
                oldPath = oldPath,
                newPath = targetPath
            ).onFailure {
                error(it) { "#onFinish could not move file $oldPaths -> $targetPath" }
            }
        }.firstOrNull { result -> result.isSuccess }?.onSuccess {
            _state.emit(State.Moved(targetDir))
        }
    }

    fun move(oldPaths: List<Path>, targetDir: Path) =
        transfer(oldPaths, targetDir) { storageApi ->
            move(
                uploadApi = storageApi.uploadApi(),
                oldPaths = oldPaths,
                targetDir = targetDir
            )
        }

    fun copy(oldPaths: List<Path>, targetDir: Path) =
        transfer(oldPaths, targetDir) { storageApi ->
            copy(
                storageApi = storageApi,
                oldPaths = oldPaths,
                targetDir = targetDir
            )
        }

    private suspend fun copyPath(
        storageApi: FStorageFeatureApi,
        source: Path,
        target: Path
    ) {
        val listing = storageApi.listingApi().ls(source.toString())
        if (listing.isSuccess) {
            storageApi.uploadApi().mkdir(target.toString()).getOrThrow()
            listing.getOrThrow().forEach { item ->
                copyPath(
                    storageApi = storageApi,
                    source = source.resolve(item.fileName),
                    target = target.resolve(item.fileName)
                )
            }
        } else {
            storageProvider.useTemporaryFile { temporaryFile ->
                storageApi.downloadApi()
                    .download(source.toString(), temporaryFile)
                    .getOrThrow()
                storageApi.uploadApi()
                    .upload(target.toString(), temporaryFile)
                    .getOrThrow()
            }
        }
    }

    private suspend fun copy(
        storageApi: FStorageFeatureApi,
        oldPaths: List<Path>,
        targetDir: Path
    ) {
        var copiedAny = false
        oldPaths.forEach { oldPath ->
            val targetPath = uniqueTargetPath(
                storageApi = storageApi,
                targetDir = targetDir,
                fileName = oldPath.name
            )
            runCatching {
                copyPath(storageApi, oldPath, targetPath)
            }.onSuccess {
                copiedAny = true
            }.onFailure {
                error(it) { "#copy could not copy $oldPath -> $targetPath" }
            }
        }
        if (copiedAny) {
            _state.emit(State.Moved(targetDir))
        }
    }

    private suspend fun uniqueTargetPath(
        storageApi: FStorageFeatureApi,
        targetDir: Path,
        fileName: String
    ): Path {
        val existingNames = storageApi.listingApi()
            .ls(targetDir.toString())
            .getOrNull()
            .orEmpty()
            .mapTo(HashSet()) { it.fileName }
        if (fileName !in existingNames) {
            return targetDir.resolve(fileName)
        }
        var index = 1
        while (true) {
            val candidate = autoRenamedName(fileName, index)
            if (candidate !in existingNames) {
                return targetDir.resolve(candidate)
            }
            index++
        }
    }

    private fun autoRenamedName(fileName: String, index: Int): String {
        val dotIndex = fileName.lastIndexOf('.')
        return if (dotIndex <= 0) {
            "$fileName ($index)"
        } else {
            "${fileName.substring(0, dotIndex)} ($index)${fileName.substring(dotIndex)}"
        }
    }

    private fun transfer(
        oldPaths: List<Path>,
        targetDir: Path,
        block: suspend (FStorageFeatureApi) -> Unit
    ) {
        viewModelScope.launch {
            featureJob?.cancelAndJoin()
            featureMutex.withLock {
                featureJob = featureProvider.get<FStorageFeatureApi>()
                    .onEach { status ->
                        moveJob?.cancelAndJoin()
                        moveMutex.withLock {
                            when (status) {
                                FFeatureStatus.NotFound -> _state.emit(State.Unsupported)
                                FFeatureStatus.Retrieving -> _state.emit(State.Moving)
                                is FFeatureStatus.Supported -> {
                                    moveJob = viewModelScope.launch {
                                        _state.emit(State.Moving)
                                        block(status.featureApi)
                                    }
                                }

                                FFeatureStatus.Unsupported -> _state.emit(State.Unsupported)
                            }
                            moveJob?.join()
                        }
                    }.launchIn(viewModelScope)
                featureJob?.join()
            }
        }
    }

    sealed interface State {
        data object Unsupported : State
        data object Pending : State
        data object Moving : State
        data class Moved(val targetDir: Path) : State
    }
}
