package com.example.musicspeed.feature.library

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.feature.LibraryTab
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.MediaGroup
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val songsTracks by viewModel.songsTracks.collectAsState()
    val otherAudioTracks by viewModel.otherAudioTracks.collectAsState()
    val albumGroups by viewModel.albumGroups.collectAsState()
    val artistGroups by viewModel.artistGroups.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val activeTab by viewModel.libraryTab.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val playerState by viewModel.playerState.collectAsState()

    var isSearchVisible by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var selectedAlbumGroup by remember { mutableStateOf<MediaGroup?>(null) }
    var selectedArtistGroup by remember { mutableStateOf<MediaGroup?>(null) }

    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importAudioFiles(uris)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.importFolder(it) }
    }

    val scanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.scanDeviceMusic()
    }

    fun triggerScan() {
        val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.scanDeviceMusic() else scanPermissionLauncher.launch(audioPermission)
    }

    BackHandler(enabled = drawerState.isOpen || selectedAlbumGroup != null || selectedArtistGroup != null || isSearchVisible) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            isSearchVisible -> {
                isSearchVisible = false
                viewModel.setSearchQuery("")
            }
            selectedAlbumGroup != null -> selectedAlbumGroup = null
            selectedArtistGroup != null -> selectedArtistGroup = null
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Music Speed",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Offline Tempo & Pitch Player",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text(
                        text = "Theme",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { viewModel.setThemeMode(mode) }
                                    .testTag("theme_option_${mode.name.lowercase()}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    NavigationDrawerItem(
                        label = { Text("Scan device music") },
                        icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            triggerScan()
                        },
                        modifier = Modifier.testTag("drawer_scan_music")
                    )

                    NavigationDrawerItem(
                        label = { Text("Open audio files") },
                        icon = { Icon(Icons.Rounded.AudioFile, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            audioPickerLauncher.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.testTag("drawer_open_files")
                    )

                    NavigationDrawerItem(
                        label = { Text("Add music folder") },
                        icon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            folderPickerLauncher.launch(null)
                        },
                        modifier = Modifier.testTag("drawer_add_folder")
                    )

                    NavigationDrawerItem(
                        label = { Text("Sort by") },
                        icon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showSortSheet = true
                        },
                        modifier = Modifier.testTag("drawer_sort_by")
                    )
                }
            }
        }
    ) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            // Top bar matching Screenshot 1
            if (isSearchVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            isSearchVisible = false
                            viewModel.setSearchQuery("")
                        },
                        modifier = Modifier.size(48.dp).testTag("close_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Close search",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    TextField(
                        value = searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text("Search music...") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("library_search_input")
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.setSearchQuery("") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { scope.launch { drawerState.open() } },
                        modifier = Modifier.size(48.dp).testTag("library_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "Open menu",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Text(
                        text = "Library",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                    )

                    IconButton(
                        onClick = { isSearchVisible = true },
                        modifier = Modifier.size(48.dp).testTag("library_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search library",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(48.dp).testTag("library_overflow_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Sort by") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showSortSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Scan device music") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    triggerScan()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Open audio files") },
                                leadingIcon = { Icon(Icons.Rounded.AudioFile, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    audioPickerLauncher.launch(arrayOf("audio/*"))
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (settings.themeMode == AppThemeMode.BLACK) {
                                            "Theme: Dark Blue"
                                        } else {
                                            "Theme: Pure Black"
                                        }
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    viewModel.toggleThemeMode()
                                }
                            )
                        }
                    }
                }
            }

            if (isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Tab Strip: Songs | Albums | Artists | Other audio
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibraryTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                selectedAlbumGroup = null
                                selectedArtistGroup = null
                                viewModel.setLibraryTab(tab)
                            }
                            .testTag("tab_${tab.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.height(44.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                ),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(3.dp)
                                .background(
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
                                    shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                                )
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Main Track / Group List
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    LibraryTab.SONGS -> {
                        TrackListBody(
                            tracks = songsTracks,
                            currentTrackId = playerState.currentTrack?.id,
                            emptyTitle = "No music found",
                            emptySubtitle = "Scan your device library or open MP3, WAV, FLAC, M4A, or OGG files.",
                            onPlayTrack = {
                                viewModel.playTrack(it)
                                onOpenPlayer()
                            },
                            onPlayNext = { viewModel.playNextInQueue(it.id) },
                            onAddToQueue = { viewModel.addToQueue(it.id) },
                            onScan = ::triggerScan,
                            onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                        )
                    }

                    LibraryTab.OTHER_AUDIO -> {
                        TrackListBody(
                            tracks = otherAudioTracks,
                            currentTrackId = playerState.currentTrack?.id,
                            emptyTitle = "No other audio files",
                            emptySubtitle = "Voice notes, clips, and non-music audio appear here after scanning.",
                            onPlayTrack = {
                                viewModel.playTrack(it)
                                onOpenPlayer()
                            },
                            onPlayNext = { viewModel.playNextInQueue(it.id) },
                            onAddToQueue = { viewModel.addToQueue(it.id) },
                            onScan = ::triggerScan,
                            onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                        )
                    }

                    LibraryTab.ALBUMS -> {
                        val group = selectedAlbumGroup
                        if (group == null) {
                            GroupListBody(
                                groups = albumGroups,
                                isAlbum = true,
                                emptyMessage = "No albums available yet.",
                                onSelectGroup = { selectedAlbumGroup = it },
                                onScan = ::triggerScan,
                                onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                            )
                        } else {
                            DrillDownTrackList(
                                headerTitle = group.name,
                                tracks = group.tracks,
                                currentTrackId = playerState.currentTrack?.id,
                                onBack = { selectedAlbumGroup = null },
                                onPlayTrack = {
                                    viewModel.playTrack(it)
                                    onOpenPlayer()
                                },
                                onPlayNext = { viewModel.playNextInQueue(it.id) },
                                onAddToQueue = { viewModel.addToQueue(it.id) }
                            )
                        }
                    }

                    LibraryTab.ARTISTS -> {
                        val group = selectedArtistGroup
                        if (group == null) {
                            GroupListBody(
                                groups = artistGroups,
                                isAlbum = false,
                                emptyMessage = "No artists available yet.",
                                onSelectGroup = { selectedArtistGroup = it },
                                onScan = ::triggerScan,
                                onImport = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                            )
                        } else {
                            DrillDownTrackList(
                                headerTitle = group.name,
                                tracks = group.tracks,
                                currentTrackId = playerState.currentTrack?.id,
                                onBack = { selectedArtistGroup = null },
                                onPlayTrack = {
                                    viewModel.playTrack(it)
                                    onOpenPlayer()
                                },
                                onPlayNext = { viewModel.playNextInQueue(it.id) },
                                onAddToQueue = { viewModel.addToQueue(it.id) }
                            )
                        }
                    }
                }
            }

            // Playback error banner if loading failed
            playerState.loadError?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = viewModel.coordinator::clearLoadError) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            // Bottom Mini Player matching Screenshot 1
            playerState.currentTrack?.let { current ->
                MiniPlayerStrip(
                    title = current.title,
                    isPlaying = playerState.isPlaying,
                    isLoading = playerState.isLoadingTrack,
                    onOpenPlayer = onOpenPlayer,
                    onTogglePlay = viewModel.coordinator::togglePlayPause
                )
            } ?: Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }

    // Sort By Modal Bottom Sheet matching Screenshot 2
    if (showSortSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Normal),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 4.dp, bottom = 14.dp)
                )

                SortOrder.entries.forEach { order ->
                    val selected = settings.sortOrder == order
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                            .clickable {
                                viewModel.setSortOrder(order)
                                showSortSheet = false
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("sort_option_${order.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                viewModel.setSortOrder(order)
                                showSortSheet = false
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = MaterialTheme.colorScheme.primary,
                                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                        Text(
                            text = order.label,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackListBody(
    tracks: List<TrackEntity>,
    currentTrackId: String?,
    emptyTitle: String,
    emptySubtitle: String,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit
) {
    if (tracks.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = emptyTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = emptySubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScan,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("empty_scan_button")
                ) {
                    Text("Scan Device")
                }
                OutlinedButton(
                    onClick = onImport,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("empty_import_button")
                ) {
                    Text("Open Files")
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("library_track_list")
    ) {
        items(tracks, key = { it.id }) { track ->
            ScreenshotTrackRow(
                track = track,
                isActive = track.id == currentTrackId,
                onClick = { onPlayTrack(track) },
                onPlayNext = { onPlayNext(track) },
                onAddToQueue = { onAddToQueue(track) }
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                thickness = 0.7.dp
            )
        }
    }
}

@Composable
private fun ScreenshotTrackRow(
    track: TrackEntity,
    isActive: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            .testTag("track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Muted gray-slate square artwork tile matching Screenshot 1
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.68f),
                modifier = Modifier.size(28.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Normal),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.ifBlank { "<unknown artist>" },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp).testTag("track_menu_${track.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Track options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Play") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    }
                )
            }
        }
    }
}

@Composable
private fun GroupListBody(
    groups: List<MediaGroup>,
    isAlbum: Boolean,
    emptyMessage: String,
    onSelectGroup: (MediaGroup) -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit
) {
    if (groups.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onScan, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text("Scan Device")
                }
                OutlinedButton(onClick = onImport, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text("Open Files")
                }
            }
        }
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(groups, key = { it.name }) { group ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 72.dp)
                    .clickable { onSelectGroup(group) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = if (isAlbum) Icons.Rounded.Album else Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).padding(start = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${group.tracks.size} song(s)",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
        }
    }
}

@Composable
private fun DrillDownTrackList(
    headerTitle: String,
    tracks: List<TrackEntity>,
    currentTrackId: String?,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(tracks, key = { it.id }) { track ->
                ScreenshotTrackRow(
                    track = track,
                    isActive = track.id == currentTrackId,
                    onClick = { onPlayTrack(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), thickness = 0.7.dp)
            }
        }
    }
}

@Composable
private fun MiniPlayerStrip(
    title: String,
    isPlaying: Boolean,
    isLoading: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPlayer)
            .testTag("mini_player_bar")
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenPlayer,
                    modifier = Modifier.size(48.dp).testTag("mini_player_expand")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Open player",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Normal),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                IconButton(
                    onClick = onTogglePlay,
                    enabled = !isLoading,
                    modifier = Modifier.size(48.dp).testTag("mini_player_play_pause")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
