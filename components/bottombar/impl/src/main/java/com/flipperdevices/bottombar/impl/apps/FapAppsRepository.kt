package com.flipperdevices.bottombar.impl.apps

import android.content.Context
import android.util.Base64
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureProvider
import com.flipperdevices.bridge.connection.feature.provider.api.FFeatureStatus
import com.flipperdevices.bridge.connection.feature.provider.api.get
import com.flipperdevices.bridge.connection.feature.storage.api.FStorageFeatureApi
import com.flipperdevices.bridge.connection.feature.storage.api.model.FileType
import com.flipperdevices.bridge.synchronization.api.SynchronizationApi
import com.flipperdevices.bridge.synchronization.api.SynchronizationState
import com.flipperdevices.core.di.AppGraph
import com.flipperdevices.core.ktx.jre.FlipperDispatchers
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toPath
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class AppsUiState(
    val apps: List<FapApp> = emptyList(),
    val isConnected: Boolean = false,
    val isRefreshing: Boolean = false,
    val favoritePaths: Set<String> = emptySet(),
    val manifestIcons: Map<String, ByteArray> = emptyMap()
)

@SingleIn(AppGraph::class)
class FapAppsRepository @Inject constructor(
    private val context: Context,
    private val fFeatureProvider: FFeatureProvider,
    private val synchronizationApi: SynchronizationApi
) {
    private val scope = CoroutineScope(SupervisorJob() + FlipperDispatchers.workStealingDispatcher)
    private val started = AtomicBoolean(false)
    private val scanMutex = Mutex()
    @Volatile
    private var storageApi: FStorageFeatureApi? = null
    @Volatile
    private var hasScannedThisSession: Boolean = false
    private var scanJob: Job? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<AppsUiState> = _state.asStateFlow()

    fun startObserving() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            combine(
                fFeatureProvider.get<FStorageFeatureApi>(),
                synchronizationApi.getSynchronizationState()
            ) { storageStatus, syncState ->
                storageStatus to syncState
            }.collect { (storageStatus, syncState) ->
                when (storageStatus) {
                    is FFeatureStatus.Supported -> {
                        val isNewStorage = storageApi !== storageStatus.featureApi
                        storageApi = storageStatus.featureApi
                        if (isNewStorage) {
                            hasScannedThisSession = false
                        }
                        _state.update { it.copy(isConnected = true) }
                        // Preload right after connection (or when not mid-initial-sync) so Apps SD list is ready ASAP.
                        if (!hasScannedThisSession && syncState !is SynchronizationState.InProgress) {
                            triggerScan(force = false)
                        }
                    }

                    FFeatureStatus.Retrieving -> {
                        // Keep cached apps visible; don't wipe list while reconnecting.
                    }

                    FFeatureStatus.NotFound,
                    FFeatureStatus.Unsupported -> {
                        storageApi = null
                        hasScannedThisSession = false
                        scanJob?.cancel()
                        _state.update { it.copy(isConnected = false, isRefreshing = false) }
                    }
                }
            }
        }
    }

    fun ensureLoaded() {
        startObserving()
        if (storageApi != null && !hasScannedThisSession && !synchronizationApi.isSynchronizationRunning()) {
            triggerScan(force = false)
        }
    }

    fun refresh() {
        startObserving()
        triggerScan(force = true)
    }

    fun toggleFavorite(app: FapApp) {
        val path = app.path.toString()
        val updatedFavorites = _state.value.favoritePaths.let { existing ->
            if (path in existing) existing - path else existing + path
        }
        writeFavoritePaths(updatedFavorites)
        val usage = readUsageCounts()
        _state.update { current ->
            current.copy(
                favoritePaths = updatedFavorites,
                apps = sortApps(current.apps, updatedFavorites, usage)
            )
        }
    }

    fun recordLaunch(path: String) {
        runCatching {
            val counts = readUsageCounts().toMutableMap()
            counts[path] = (counts[path] ?: 0) + 1
            usageFile().writeText(counts.entries.joinToString("\n") { "${it.value}\t${it.key}" })
            _state.update { current ->
                current.copy(apps = sortApps(current.apps, current.favoritePaths, counts))
            }
        }
    }

    private fun triggerScan(force: Boolean) {
        val storage = storageApi ?: run {
            _state.update { it.copy(isConnected = false, isRefreshing = false) }
            return
        }
        if (!force && scanJob?.isActive == true) return
        if (force) {
            scanJob?.cancel()
        }
        scanJob = scope.launch {
            scanMutex.withLock {
                if (!force && hasScannedThisSession) return@withLock
                _state.update { it.copy(isConnected = true, isRefreshing = true) }
                val discovered = java.util.Collections.synchronizedList(mutableListOf<FapApp>())
                val usage = readUsageCounts()
                val favorites = _state.value.favoritePaths

                val rootItems = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                    storage.listingApi().ls(APPS_ROOT_DIR)
                }?.getOrNull()

                if (rootItems != null) {
                    val rootFiles = mutableListOf<FapApp>()
                    val rootDirs = mutableListOf<String>()
                    rootItems.forEach { item ->
                        if (item.fileType == FileType.DIR) {
                            if (!shouldSkipFolder(item.fileName)) {
                                rootDirs += item.fileName
                            }
                        } else if (item.fileName.endsWith(".fap", ignoreCase = true)) {
                            rootFiles += FapApp(
                                name = item.fileName.substringBeforeLast('.', item.fileName),
                                path = "$APPS_ROOT_DIR/${item.fileName}".toPath(),
                                folder = ""
                            )
                        }
                    }

                    if (rootFiles.isNotEmpty()) {
                        discovered += rootFiles
                        emitIncrementalIfCacheEmpty(discovered, favorites, usage)
                    }

                    val sortedDirs = rootDirs.sortedWith(
                        compareBy({ folderScanPriority(it) }, { it.lowercase() })
                    )

                    val dirSemaphore = Semaphore(SCAN_CONCURRENCY)
                    suspend fun scanDir(path: String, folder: String, depth: Int) {
                        if (depth > MAX_SCAN_DEPTH) return
                        val items = dirSemaphore.withPermit {
                            withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                                storage.listingApi().ls(path)
                            }?.getOrNull()
                        } ?: return
                        val subDirs = mutableListOf<Pair<String, String>>()
                        val localApps = mutableListOf<FapApp>()
                        items.forEach { item ->
                            if (item.fileType == FileType.DIR) {
                                if (depth < MAX_SCAN_DEPTH && !shouldSkipFolder(item.fileName)) {
                                    subDirs += "$path/${item.fileName}" to "$folder/${item.fileName}"
                                }
                            } else if (item.fileName.endsWith(".fap", ignoreCase = true)) {
                                localApps += FapApp(
                                    name = item.fileName.substringBeforeLast('.', item.fileName),
                                    path = "$path/${item.fileName}".toPath(),
                                    folder = folder
                                )
                            }
                        }
                        if (localApps.isNotEmpty()) {
                            discovered += localApps
                            emitIncrementalIfCacheEmpty(discovered, favorites, usage)
                        }
                        if (subDirs.isNotEmpty()) {
                            coroutineScope {
                                subDirs.map { (subPath, subFolder) ->
                                    async { scanDir(subPath, subFolder, depth + 1) }
                                }.awaitAll()
                            }
                        }
                    }

                    coroutineScope {
                        sortedDirs.map { dirName ->
                            async {
                                scanDir("$APPS_ROOT_DIR/$dirName", dirName, 1)
                            }
                        }.awaitAll()
                    }

                    val finalSorted = sortApps(discovered.toList(), favorites, usage)
                    writeCachedApps(finalSorted)
                    val icons = readCachedManifestIcons()
                    hasScannedThisSession = true
                    _state.update {
                        it.copy(
                            apps = finalSorted,
                            isRefreshing = false,
                            manifestIcons = icons
                        )
                    }
                } else {
                    _state.update { it.copy(isRefreshing = false) }
                }
            }
        }
    }

    private fun emitIncrementalIfCacheEmpty(
        discovered: List<FapApp>,
        favorites: Set<String>,
        usage: Map<String, Int>
    ) {
        // Stream newly discovered folders immediately if there's no full cache yet,
        // or if we already discovered at least as many items as the old cache.
        val existingCount = _state.value.apps.size
        val copy = synchronized(discovered) { discovered.toList() }
        if (existingCount == 0 || copy.size >= existingCount) {
            val snapshot = sortApps(copy, favorites, usage)
            _state.update { it.copy(apps = snapshot) }
        }
    }

    private fun loadInitialState(): AppsUiState {
        val favorites = readFavoritePaths()
        val usage = readUsageCounts()
        val cached = sortApps(readCachedApps(), favorites, usage)
        val icons = readCachedManifestIcons()
        return AppsUiState(
            apps = cached,
            isConnected = false,
            isRefreshing = false,
            favoritePaths = favorites,
            manifestIcons = icons
        )
    }

    private fun sortApps(
        apps: List<FapApp>,
        favorites: Set<String>,
        usage: Map<String, Int>
    ): List<FapApp> {
        return apps.sortedWith(
            compareByDescending<FapApp> { it.path.toString() in favorites }
                .thenByDescending { usage[it.path.toString()] ?: 0 }
                .thenBy {
                    DEFAULT_PRIORITY.indexOfFirst { keyword -> it.name.contains(keyword, true) }
                        .let { index -> if (index < 0) DEFAULT_PRIORITY.size else index }
                }
                .thenBy { it.folder.lowercase() }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun cacheFile() = File(context.filesDir, "fap_apps_cache.tsv")

    private fun readCachedApps(): List<FapApp> = runCatching {
        val file = cacheFile()
        if (!file.exists()) return@runCatching emptyList()
        file.readLines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val name = parts[0]
            val pathStr = parts[1]
            val folder = parts[2]
            if (name.isBlank() || pathStr.isBlank() || folder.startsWith("ibutton", ignoreCase = true)) {
                return@mapNotNull null
            }
            FapApp(name = name, path = pathStr.toPath(), folder = folder)
        }
    }.getOrDefault(emptyList())

    private fun writeCachedApps(apps: List<FapApp>) {
        runCatching {
            val content = apps.joinToString("\n") { "${it.name}\t${it.path}\t${it.folder}" }
            cacheFile().writeText(content)
        }
    }

    private fun readCachedManifestIcons(): Map<String, ByteArray> = runCatching {
        val dir = File(context.cacheDir, "fap_manifests")
        if (!dir.exists() || !dir.isDirectory) return@runCatching emptyMap()
        val result = mutableMapOf<String, ByteArray>()
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            var path: String? = null
            var iconBase64: String? = null
            file.readLines().forEach { line ->
                when {
                    line.startsWith("Path:") -> path = line.substringAfter("Path:").trim()
                    line.startsWith("Icon:") -> iconBase64 = line.substringAfter("Icon:").trim()
                }
            }
            val p = path
            val b64 = iconBase64
            if (!p.isNullOrBlank() && !b64.isNullOrBlank()) {
                runCatching { Base64.decode(b64, Base64.DEFAULT) }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { result[p] = it }
            }
        }
        result
    }.getOrDefault(emptyMap())

    private fun favoriteFile() = File(context.filesDir, "fap_favorites.txt")

    private fun readFavoritePaths(): Set<String> = runCatching {
        favoriteFile().takeIf(File::exists)?.readLines()?.filter(String::isNotBlank)?.toSet().orEmpty()
    }.getOrDefault(emptySet())

    private fun writeFavoritePaths(paths: Set<String>) {
        runCatching { favoriteFile().writeText(paths.sorted().joinToString("\n")) }
    }

    private fun usageFile() = File(context.filesDir, "fap_launch_counts.txt")

    private fun readUsageCounts(): Map<String, Int> = runCatching {
        val file = usageFile()
        if (!file.exists()) return@runCatching emptyMap()
        file.readLines().mapNotNull { line ->
            val tabIndex = line.indexOf('\t')
            if (tabIndex <= 0) return@mapNotNull null
            val count = line.substring(0, tabIndex).toIntOrNull() ?: return@mapNotNull null
            line.substring(tabIndex + 1) to count
        }.toMap()
    }.getOrDefault(emptyMap())

    private companion object {
        const val APPS_ROOT_DIR = "/ext/apps"
        const val MAX_SCAN_DEPTH = 2
        const val SCAN_TIMEOUT_MS = 8_000L
        const val SCAN_CONCURRENCY = 4

        val DEFAULT_PRIORITY = listOf(
            "sub-ghz",
            "nfc",
            "rfid",
            "infrared",
            "universal remote",
            "gpio",
            "usb",
            "bluetooth",
            "wifi",
            "proto",
            "snake",
            "2048"
        )
    }
}
