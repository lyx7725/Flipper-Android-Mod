package com.flipperdevices.filemanager.main.impl.api

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.router.stack.replaceCurrent
import com.arkivanov.essenty.lifecycle.coroutines.coroutineScope
import com.flipperdevices.bridge.dao.api.delegates.key.SimpleKeyApi
import com.flipperdevices.bridge.dao.api.model.FlipperFilePath
import com.flipperdevices.bridge.dao.api.model.FlipperKeyPath
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.ktx.jre.FlipperDispatchers
import com.flipperdevices.filemanager.editor.api.FileManagerEditorDecomposeComponent
import com.flipperdevices.filemanager.listing.api.FilesDecomposeComponent
import com.flipperdevices.filemanager.main.api.FileManagerDecomposeComponent
import com.flipperdevices.filemanager.main.impl.model.FileManagerNavigationConfig
import com.flipperdevices.filemanager.search.api.SearchDecomposeComponent
import com.flipperdevices.filemanager.transfer.api.TransferDecomposeComponent
import com.flipperdevices.filemanager.transfer.api.model.TransferType
import com.flipperdevices.keyparser.api.KeyParser
import com.flipperdevices.nfceditor.api.NfcEditorApi
import com.flipperdevices.nfceditor.api.NfcEditorDecomposeComponent
import com.flipperdevices.ui.decompose.DecomposeComponent
import com.flipperdevices.ui.decompose.DecomposeOnBackParameter
import com.flipperdevices.ui.decompose.findComponentByConfig
import com.flipperdevices.ui.decompose.popOr
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.kulikov.metro.assisted.ContributesAssistedFactory

@Suppress("LongParameterList")
@ContributesAssistedFactory(AppGraph::class, FileManagerDecomposeComponent.Factory::class)
class FileManagerDecomposeComponentImpl @AssistedInject constructor(
    @Assisted componentContext: ComponentContext,
    @Assisted private val onBack: DecomposeOnBackParameter,
    private val filesDecomposeComponentFactory: FilesDecomposeComponent.Factory,
    private val searchDecomposeComponentFactory: SearchDecomposeComponent.Factory,
    private val editorDecomposeComponentFactory: FileManagerEditorDecomposeComponent.Factory,
    private val transferDecomposeComponentFactory: TransferDecomposeComponent.Factory,
    private val nfcEditorComponentFactory: NfcEditorDecomposeComponent.Factory,
    private val simpleKeyApi: SimpleKeyApi,
    private val keyParser: KeyParser,
    private val nfcEditorApi: NfcEditorApi
) : FileManagerDecomposeComponent<FileManagerNavigationConfig>(),
    ComponentContext by componentContext {

    private val scope = coroutineScope(FlipperDispatchers.workStealingDispatcher)

    override val stack = childStack(
        source = navigation,
        serializer = FileManagerNavigationConfig.serializer(),
        initialConfiguration = FileManagerNavigationConfig.DefaultFileTree,
        handleBackButton = true,
        childFactory = ::child,
    )

    private fun openFile(path: okio.Path) {
        val nfcKeyPath = path.toNfcKeyPathOrNull()
        if (nfcKeyPath == null) {
            navigation.pushNew(FileManagerNavigationConfig.Edit(path))
            return
        }
        scope.launch {
            val canUseNfcEditor = runCatching {
                val key = simpleKeyApi.getKey(nfcKeyPath)
                key != null && nfcEditorApi.isSupportedByNfcEditor(keyParser.parseKey(key))
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (canUseNfcEditor) {
                    navigation.pushNew(FileManagerNavigationConfig.NfcEditor(nfcKeyPath))
                } else {
                    navigation.pushNew(FileManagerNavigationConfig.Edit(path))
                }
            }
        }
    }

    private fun okio.Path.toNfcKeyPathOrNull(): FlipperKeyPath? {
        if (name.substringAfterLast('.', "").lowercase() != "nfc") return null
        val parent = parent?.toString().orEmpty()
        val folder = when {
            parent == "/ext" -> ""
            parent.startsWith("/ext/") -> parent.removePrefix("/ext/")
            else -> return null
        }
        return FlipperKeyPath(
            path = FlipperFilePath(folder = folder, nameWithExtension = name),
            deleted = false
        )
    }

    @Suppress("LongMethod")
    private fun child(
        config: FileManagerNavigationConfig,
        componentContext: ComponentContext
    ): DecomposeComponent = when (config) {
        is FileManagerNavigationConfig.FileTree -> {
            filesDecomposeComponentFactory.invoke(
                componentContext = componentContext,
                path = config.path,
                onBack = { navigation.popOr(onBack::invoke) },
                pathChangedCallback = {
                    navigation.replaceCurrent(FileManagerNavigationConfig.FileTree(it))
                },
                fileSelectedCallback = { selectedPath ->
                    openFile(selectedPath)
                },
                moveToCallback = { fullPaths ->
                    navigation.pushNew(
                        FileManagerNavigationConfig.Transfer(
                            path = config.path,
                            transferType = TransferType.MOVE,
                            fullPathToMove = fullPaths
                        )
                    )
                },
                copyToCallback = { fullPaths ->
                    navigation.pushNew(
                        FileManagerNavigationConfig.Transfer(
                            path = config.path,
                            transferType = TransferType.COPY,
                            fullPathToMove = fullPaths
                        )
                    )
                },
                searchCallback = { navigation.pushNew(FileManagerNavigationConfig.Search(config.path)) },
            )
        }

        is FileManagerNavigationConfig.Search -> {
            searchDecomposeComponentFactory.invoke(
                componentContext = componentContext,
                path = config.path,
                onBack = navigation::pop,
                onFolderSelect = { navigation.replaceAll(FileManagerNavigationConfig.FileTree(it)) }
            )
        }

        is FileManagerNavigationConfig.Edit -> {
            editorDecomposeComponentFactory.invoke(
                componentContext = componentContext,
                path = config.path,
                onBack = { navigation.popOr(onBack::invoke) },
                onFileChanged = { item ->
                    val component = stack.findComponentByConfig(
                        configClazz = FileManagerNavigationConfig.FileTree::class
                    ) as? FilesDecomposeComponent
                    component?.onFileChanged(item)
                }
            )
        }

        is FileManagerNavigationConfig.NfcEditor -> {
            nfcEditorComponentFactory.invoke(
                componentContext = componentContext,
                flipperKeyPath = config.keyPath,
                onBack = { navigation.popOr(onBack::invoke) }
            )
        }

        is FileManagerNavigationConfig.Transfer -> {
            transferDecomposeComponentFactory.invoke(
                componentContext = componentContext,
                param = TransferDecomposeComponent.Param(
                    path = config.path,
                    transferType = config.transferType,
                    fullPathToMove = config.fullPathToMove
                ),
                onBack = { navigation.popOr(onBack::invoke) },
                onMoved = { path ->
                    navigation.replaceAll(FileManagerNavigationConfig.FileTree(path))
                },
                onPathChange = { path ->
                    navigation.replaceCurrent(
                        FileManagerNavigationConfig.Transfer(
                            path = path,
                            transferType = config.transferType,
                            fullPathToMove = config.fullPathToMove
                        )
                    )
                }
            )
        }
    }
}
