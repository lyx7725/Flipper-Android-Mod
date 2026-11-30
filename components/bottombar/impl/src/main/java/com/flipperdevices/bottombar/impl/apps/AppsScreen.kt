package com.flipperdevices.bottombar.impl.apps

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipperdevices.bottombar.impl.R
import com.flipperdevices.core.ui.ktx.OrangeAppBar
import com.flipperdevices.core.ui.theme.LocalPallet
import com.flipperdevices.core.ui.theme.LocalPalletV2
import kotlinx.coroutines.launch
import com.flipperdevices.core.ui.res.R as DesignSystem

private enum class AppsBrowseMode {
    FOLDERS,
    ALL_ALPHA
}

@Composable
fun AppsScreen(
    state: AppsUiState,
    openFolder: String?,
    onOpenFolder: (String) -> Unit,
    onCloseFolder: () -> Unit,
    onToggleFavorite: (FapApp) -> Unit,
    onRefresh: () -> Unit,
    onOpenBuiltIn: (BuiltInApp) -> Unit,
    onOpenFap: (FapApp) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var browseMode by rememberSaveable { mutableStateOf(AppsBrowseMode.FOLDERS) }

    val categorizedApps = remember(state.apps) { groupAllAppsByCategory(state.apps) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LocalPallet.current.background)
    ) {
        OrangeAppBar(
            title = openFolder ?: stringResource(R.string.bar_title_apps),
            onBack = if (openFolder != null) onCloseFolder else null,
            endBlock = {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !state.isRefreshing, onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = LocalPalletV2.current.icon.blackAndWhite.blackOnColor,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            tint = LocalPalletV2.current.icon.blackAndWhite.blackOnColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        )

        AnimatedContent(
            targetState = openFolder,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (targetState != null) {
                    (slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally(tween(180)) { -it / 6 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(220)) { -it / 4 } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(140)))
                }
            },
            label = "apps_folder_nav"
        ) { activeFolder ->
            if (activeFolder != null) {
                val folderApps = remember(categorizedApps, activeFolder) {
                    categorizedApps.firstOrNull { it.first == activeFolder }?.second.orEmpty()
                }
                FolderDetailContent(
                    category = activeFolder,
                    apps = folderApps,
                    favoritePaths = state.favoritePaths,
                    manifestIcons = state.manifestIcons,
                    onToggleFavorite = onToggleFavorite,
                    onOpenFap = onOpenFap
                )
            } else {
                AppsRootContent(
                    state = state,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    browseMode = browseMode,
                    onBrowseModeChange = { browseMode = it },
                    categorizedApps = categorizedApps,
                    onOpenFolder = onOpenFolder,
                    onToggleFavorite = onToggleFavorite,
                    onOpenBuiltIn = onOpenBuiltIn,
                    onOpenFap = onOpenFap
                )
            }
        }
    }
}

@Composable
private fun AppsRootContent(
    state: AppsUiState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    browseMode: AppsBrowseMode,
    onBrowseModeChange: (AppsBrowseMode) -> Unit,
    categorizedApps: List<Pair<String, List<FapApp>>>,
    onOpenFolder: (String) -> Unit,
    onToggleFavorite: (FapApp) -> Unit,
    onOpenBuiltIn: (BuiltInApp) -> Unit,
    onOpenFap: (FapApp) -> Unit
) {
    val isSearching = searchQuery.isNotBlank()
    val filteredBuiltIn = remember(searchQuery) { filterBuiltInByQuery(BUILT_IN_APPS, searchQuery) }
    val filteredFaps = remember(state.apps, searchQuery) { filterAppsByQuery(state.apps, searchQuery) }
    val pinnedApps = remember(state.apps, state.favoritePaths) {
        state.apps.filter { it.path.toString() in state.favoritePaths }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppsSearchBar(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (isSearching) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (filteredBuiltIn.isNotEmpty()) {
                    item(key = "search_builtin") {
                        SectionLabel(title = stringResource(R.string.apps_builtin_section))
                        BuiltInQuickStrip(apps = filteredBuiltIn, onOpenBuiltIn = onOpenBuiltIn)
                    }
                }
                if (filteredFaps.isNotEmpty()) {
                    item(key = "search_sd_header") {
                        SectionLabel(title = stringResource(R.string.apps_sd_section))
                    }
                    item(key = "search_results_card") {
                        GroupedFapCard(
                            apps = filteredFaps,
                            favoritePaths = state.favoritePaths,
                            manifestIcons = state.manifestIcons,
                            onToggleFavorite = onToggleFavorite,
                            onOpenFap = onOpenFap
                        )
                    }
                }
                if (filteredBuiltIn.isEmpty() && filteredFaps.isEmpty()) {
                    item(key = "search_empty") {
                        EmptyHintCard(text = stringResource(R.string.apps_search_empty))
                    }
                }
            }
        } else if (browseMode == AppsBrowseMode.ALL_ALPHA && state.apps.isNotEmpty()) {
            AlphabeticalAppsList(
                state = state,
                browseMode = browseMode,
                onBrowseModeChange = onBrowseModeChange,
                onToggleFavorite = onToggleFavorite,
                onOpenFap = onOpenFap
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "builtin_strip") {
                    BuiltInQuickStrip(apps = BUILT_IN_APPS, onOpenBuiltIn = onOpenBuiltIn)
                }

                if (pinnedApps.isNotEmpty()) {
                    item(key = "pinned_strip") {
                        SectionLabel(title = stringResource(R.string.apps_favorites_section))
                        PinnedQuickRow(
                            apps = pinnedApps,
                            manifestIcons = state.manifestIcons,
                            onOpenFap = onOpenFap
                        )
                    }
                }

                item(key = "sd_section_header") {
                    SdSectionHeader(
                        hasApps = state.apps.isNotEmpty(),
                        isConnected = state.isConnected,
                        isRefreshing = state.isRefreshing,
                        browseMode = browseMode,
                        onBrowseModeChange = onBrowseModeChange
                    )
                }

                if (categorizedApps.isEmpty()) {
                    item(key = "sd_empty") {
                        val hintText = when {
                            state.isRefreshing -> stringResource(R.string.apps_scanning)
                            state.isConnected -> stringResource(R.string.apps_empty)
                            else -> stringResource(R.string.apps_no_device)
                        }
                        EmptyHintCard(text = hintText, showSpinner = state.isRefreshing)
                    }
                } else {
                    val rows = categorizedApps.chunked(2)
                    items(rows.size, key = { "folder_row:$it" }) { rowIndex ->
                        val pair = rows[rowIndex]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { (category, categoryApps) ->
                                FolderGridCard(
                                    title = category,
                                    apps = categoryApps,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onOpenFolder(category) }
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderDetailContent(
    category: String,
    apps: List<FapApp>,
    favoritePaths: Set<String>,
    manifestIcons: Map<String, ByteArray>,
    onToggleFavorite: (FapApp) -> Unit,
    onOpenFap: (FapApp) -> Unit
) {
    var filterQuery by rememberSaveable(category) { mutableStateOf("") }
    val filteredApps = remember(apps, filterQuery) {
        if (filterQuery.isBlank()) apps else filterAppsByQuery(apps, filterQuery)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (apps.size >= 6) {
            AppsSearchBar(
                query = filterQuery,
                onQueryChange = { filterQuery = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        } else {
            Spacer(Modifier.height(8.dp))
        }

        if (filteredApps.isEmpty()) {
            EmptyHintCard(text = stringResource(R.string.apps_search_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
            ) {
                item(key = "folder_apps_card") {
                    GroupedFapCard(
                        apps = filteredApps,
                        favoritePaths = favoritePaths,
                        manifestIcons = manifestIcons,
                        onToggleFavorite = onToggleFavorite,
                        onOpenFap = onOpenFap
                    )
                }
            }
        }
    }
}

@Composable
private fun AlphabeticalAppsList(
    state: AppsUiState,
    browseMode: AppsBrowseMode,
    onBrowseModeChange: (AppsBrowseMode) -> Unit,
    onToggleFavorite: (FapApp) -> Unit,
    onOpenFap: (FapApp) -> Unit
) {
    val sections = remember(state.apps, state.favoritePaths) {
        groupAppsAlphabetically(state.apps, state.favoritePaths)
    }
    val letters = remember(sections) { sections.map { it.first } }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var activeLetter by remember { mutableStateOf<String?>(null) }

    // Item index for each letter header in LazyColumn:
    // each section takes 2 items (header + card).
    val letterToIndex = remember(sections) {
        buildMap {
            sections.forEachIndexed { idx, (letter, _) ->
                put(letter, idx * 2)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SdSectionHeader(
            hasApps = state.apps.isNotEmpty(),
            isConnected = state.isConnected,
            isRefreshing = state.isRefreshing,
            browseMode = browseMode,
            onBrowseModeChange = onBrowseModeChange
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 26.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                sections.forEach { (letter, sectionApps) ->
                    item(key = "letter_header:$letter") {
                        Text(
                            text = if (letter == "★") stringResource(R.string.apps_favorites_section) else letter,
                            modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp),
                            color = LocalPallet.current.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    item(key = "letter_card:$letter") {
                        GroupedFapCard(
                            apps = sectionApps,
                            favoritePaths = state.favoritePaths,
                            manifestIcons = state.manifestIcons,
                            onToggleFavorite = onToggleFavorite,
                            onOpenFap = onOpenFap
                        )
                    }
                }
            }

            if (letters.isNotEmpty()) {
                AlphabetIndexRail(
                    letters = letters,
                    activeLetter = activeLetter,
                    onSelectLetter = { letter ->
                        activeLetter = letter
                        val target = letterToIndex[letter]
                        if (target != null) {
                            coroutineScope.launch { listState.scrollToItem(target) }
                        }
                    },
                    onRelease = { activeLetter = null },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 4.dp, top = 8.dp, bottom = 16.dp)
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = activeLetter != null,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 44.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(LocalPallet.current.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activeLetter.orEmpty(),
                        color = LocalPalletV2.current.text.label.blackOnColor,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun AlphabetIndexRail(
    letters: List<String>,
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    var railHeightPx by remember { mutableIntStateOf(1) }

    fun letterAtOffset(y: Float): String {
        val ratio = (y / railHeightPx.coerceAtLeast(1)).coerceIn(0f, 0.9999f)
        val idx = (ratio * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[idx]
    }

    Column(
        modifier = modifier
            .width(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(LocalPalletV2.current.surface.popUp.body.default.copy(alpha = 0.72f))
            .padding(vertical = 6.dp)
            .onSizeChanged { railHeightPx = it.height }
            .pointerInput(letters) {
                detectTapGestures(
                    onPress = { offset ->
                        onSelectLetter(letterAtOffset(offset.y))
                        tryAwaitRelease()
                        onRelease()
                    }
                )
            }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> onSelectLetter(letterAtOffset(offset.y)) },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        onSelectLetter(letterAtOffset(change.position.y))
                    },
                    onDragEnd = onRelease,
                    onDragCancel = onRelease
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        letters.forEach { letter ->
            val isSelected = letter == activeLetter
            Text(
                text = letter,
                color = if (isSelected) {
                    LocalPallet.current.accent
                } else {
                    LocalPalletV2.current.text.body.secondary
                },
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun BuiltInQuickStrip(
    apps: List<BuiltInApp>,
    onOpenBuiltIn: (BuiltInApp) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        apps.forEach { app ->
            val accent = Color(app.color)
            val shape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(72.dp)
                    .clip(shape)
                    .background(LocalPalletV2.current.surface.popUp.body.default)
                    .clickable { onOpenBuiltIn(app) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(app.iconRes),
                        contentDescription = app.title,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = app.title,
                    color = LocalPalletV2.current.text.title.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PinnedQuickRow(
    apps: List<FapApp>,
    manifestIcons: Map<String, ByteArray>,
    onOpenFap: (FapApp) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(apps, key = { "pin_pill:${it.path}" }) { app ->
            val category = categoryOf(app)
            val accent = Color(categoryColorHex(category))
            val shape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(LocalPalletV2.current.surface.popUp.body.default)
                    .clickable { onOpenFap(app) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FapSmallIcon(
                    app = app,
                    category = category,
                    accent = accent,
                    iconBytes = manifestIcons[app.path.toString()],
                    sizeDp = 18
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = formatAppDisplayName(app.name),
                    color = LocalPalletV2.current.text.title.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SdSectionHeader(
    hasApps: Boolean,
    isConnected: Boolean,
    isRefreshing: Boolean,
    browseMode: AppsBrowseMode,
    onBrowseModeChange: (AppsBrowseMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.apps_sd_section).uppercase(),
                modifier = Modifier.weight(1f),
                color = LocalPalletV2.current.text.body.secondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            if (hasApps) {
                BrowseModeToggle(
                    mode = browseMode,
                    onModeChange = onBrowseModeChange
                )
            }
        }
        if (hasApps && !isConnected && !isRefreshing) {
            Text(
                text = stringResource(R.string.apps_cached_offline),
                modifier = Modifier.padding(top = 4.dp),
                color = LocalPalletV2.current.text.body.secondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun BrowseModeToggle(
    mode: AppsBrowseMode,
    onModeChange: (AppsBrowseMode) -> Unit
) {
    val containerShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(containerShape)
            .background(LocalPalletV2.current.surface.popUp.body.default)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModePill(
            label = stringResource(R.string.apps_tab_folders),
            selected = mode == AppsBrowseMode.FOLDERS,
            onClick = { onModeChange(AppsBrowseMode.FOLDERS) }
        )
        ModePill(
            label = stringResource(R.string.apps_tab_all),
            selected = mode == AppsBrowseMode.ALL_ALPHA,
            onClick = { onModeChange(AppsBrowseMode.ALL_ALPHA) }
        )
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (selected) LocalPallet.current.accent else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) {
                LocalPalletV2.current.text.label.blackOnColor
            } else {
                LocalPalletV2.current.text.body.secondary
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun FolderGridCard(
    title: String,
    apps: List<FapApp>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = Color(categoryColorHex(title))
    val previewNames = remember(apps) {
        apps.take(2).joinToString(" · ") { formatAppDisplayName(it.name) }
    }
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .height(106.dp)
            .clip(cardShape)
            .background(LocalPalletV2.current.surface.popUp.body.default)
            .clickable(onClick = onClick)
            .padding(13.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(categoryIconRes(title)),
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(LocalPallet.current.background.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = apps.size.toString(),
                    color = LocalPalletV2.current.text.body.secondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Column {
            Text(
                text = title,
                color = LocalPalletV2.current.text.title.primary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = previewNames,
                color = LocalPalletV2.current.text.body.secondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AppsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(LocalPalletV2.current.surface.popUp.body.default)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(DesignSystem.drawable.ic_search),
            contentDescription = null,
            tint = LocalPalletV2.current.text.body.secondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.apps_search_placeholder),
                    color = LocalPalletV2.current.text.body.secondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = LocalPalletV2.current.text.title.primary,
                    fontSize = 14.sp
                ),
                cursorBrush = SolidColor(LocalPallet.current.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(DesignSystem.drawable.ic_close_icon),
                    contentDescription = null,
                    tint = LocalPalletV2.current.text.body.secondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title.uppercase(),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        color = LocalPalletV2.current.text.body.secondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp
    )
}

@Composable
private fun EmptyHintCard(
    text: String,
    showSpinner: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LocalPalletV2.current.surface.popUp.body.default)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (showSpinner) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = LocalPallet.current.accent,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            color = LocalPalletV2.current.text.body.secondary,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun GroupedFapCard(
    apps: List<FapApp>,
    favoritePaths: Set<String>,
    manifestIcons: Map<String, ByteArray>,
    onToggleFavorite: (FapApp) -> Unit,
    onOpenFap: (FapApp) -> Unit
) {
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(cardShape)
            .background(LocalPalletV2.current.surface.popUp.body.default)
    ) {
        apps.forEachIndexed { index, app ->
            val category = categoryOf(app)
            FapRow(
                app = app,
                category = category,
                isFavorite = app.path.toString() in favoritePaths,
                iconBytes = manifestIcons[app.path.toString()],
                onToggleFavorite = { onToggleFavorite(app) },
                onClick = { onOpenFap(app) }
            )
            if (index < apps.lastIndex) {
                Divider(
                    color = LocalPallet.current.background.copy(alpha = 0.4f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 64.dp, end = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun FapRow(
    app: FapApp,
    category: String,
    isFavorite: Boolean,
    iconBytes: ByteArray?,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit
) {
    val accent = Color(categoryColorHex(category))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            FapSmallIcon(
                app = app,
                category = category,
                accent = accent,
                iconBytes = iconBytes,
                sizeDp = 21
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = formatAppDisplayName(app.name),
                color = LocalPalletV2.current.text.title.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = category,
                color = LocalPalletV2.current.text.body.secondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleFavorite),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(
                    if (isFavorite) {
                        DesignSystem.drawable.ic_star_enabled
                    } else {
                        DesignSystem.drawable.ic_star_disabled
                    }
                ),
                contentDescription = null,
                tint = if (isFavorite) Color(0xFFFFB547) else LocalPalletV2.current.text.body.secondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun FapSmallIcon(
    app: FapApp,
    category: String,
    accent: Color,
    iconBytes: ByteArray?,
    sizeDp: Int
) {
    val decodedBitmap = remember(app.path, iconBytes) {
        iconBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                .getOrNull()
        }
    }
    if (decodedBitmap != null) {
        Image(
            bitmap = decodedBitmap,
            contentDescription = app.name,
            filterQuality = FilterQuality.None,
            colorFilter = ColorFilter.tint(accent),
            modifier = Modifier.size(sizeDp.dp)
        )
    } else {
        Icon(
            painter = painterResource(categoryIconRes(category)),
            contentDescription = app.name,
            tint = accent,
            modifier = Modifier.size(sizeDp.dp)
        )
    }
}
