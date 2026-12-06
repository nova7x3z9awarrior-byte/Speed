package com.example.musicspeed.feature

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicspeed.MusicSpeedApplication
import com.example.musicspeed.data.datastore.AppSettings
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.AudioProcessingState
import com.example.musicspeed.domain.model.ReverbPreset
import com.example.musicspeed.domain.model.SortOrder
import com.example.musicspeed.playback.PlayerUiState
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.round

enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    OTHER_AUDIO("Other audio")
}

data class MediaGroup(
    val name: String,
    val tracks: List<TrackEntity>
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MusicSpeedApplication
    private val repo = app.musicRepository
    private val settingsRepo = app.settingsRepository
    val coordinator = app.playbackCoordinator

    val playerState: StateFlow<PlayerUiState> = coordinator.uiState
    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _libraryTab = MutableStateFlow(LibraryTab.SONGS)
    val libraryTab: StateFlow<LibraryTab> = _libraryTab.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val allTracks: StateFlow<List<TrackEntity>> = repo.allTracks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val queueItems: StateFlow<List<QueueItemEntity>> = repo.queueItems
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sortedTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        searchQuery,
        settings
    ) { tracks, query, appSettings ->
        val searched = filterByQuery(tracks, query)
        sortTracks(searched, appSettings.sortOrder)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val songsTracks: StateFlow<List<TrackEntity>> = sortedTracks
        .map { list -> list.filter { it.isMusic } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val otherAudioTracks: StateFlow<List<TrackEntity>> = sortedTracks
        .map { list -> list.filter { !it.isMusic } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val albumGroups: StateFlow<List<MediaGroup>> = combine(allTracks, searchQuery) { tracks, query ->
        val music = filterByQuery(tracks.filter { it.isMusic }, query)
        music.groupBy { it.album }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { MediaGroup(name = it.key, tracks = it.value.sortedBy { t -> t.title.lowercase() }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val artistGroups: StateFlow<List<MediaGroup>> = combine(allTracks, searchQuery) { tracks, query ->
        val music = filterByQuery(tracks.filter { it.isMusic }, query)
        music.groupBy { it.artist }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { MediaGroup(name = it.key, tracks = it.value.sortedBy { t -> t.title.lowercase() }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playingNextTrack: StateFlow<TrackEntity?> = combine(
        playerState,
        queueItems,
        allTracks
    ) { player, queue, tracks ->
        val orderedIds = if (queue.isNotEmpty()) queue.map { it.trackId } else tracks.map { it.id }
        if (orderedIds.isEmpty()) return@combine null
        val currentId = player.currentTrack?.id
        val nextId = if (player.shuffleEnabled && orderedIds.size > 1) {
            orderedIds.firstOrNull { it != currentId }
        } else {
            val idx = orderedIds.indexOf(currentId)
            when {
                idx < 0 -> orderedIds.firstOrNull()
                idx + 1 < orderedIds.size -> orderedIds[idx + 1]
                else -> orderedIds.firstOrNull()?.takeIf { it != currentId }
            }
        }
        tracks.find { it.id == nextId }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var didAutoScan = false

    init {
        autoScanIfPermissionGranted()
    }

    fun autoScanIfPermissionGranted() {
        if (didAutoScan) return
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(app, perm) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            didAutoScan = true
            scanDeviceMusic(silentIfUpToDate = true)
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setLibraryTab(tab: LibraryTab) {
        _libraryTab.value = tab
    }

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(sortOrder = order) }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(themeMode = mode) }
        }
    }

    fun toggleThemeMode() {
        val next = if (settings.value.themeMode == AppThemeMode.BLACK) {
            AppThemeMode.DARK_BLUE
        } else {
            AppThemeMode.BLACK
        }
        setThemeMode(next)
    }

    fun scanDeviceMusic(silentIfUpToDate: Boolean = false) {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val count = repo.scanDeviceMediaStoreIncremental()
                if (!silentIfUpToDate || count > 0) {
                    _statusMessage.value = if (count > 0) {
                        "Updated $count audio file(s)"
                    } else {
                        "Library is up to date"
                    }
                }
            } catch (e: Exception) {
                _statusMessage.value = "Scan error: ${e.message ?: "Unable to read media store"}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            var firstTrack: TrackEntity? = null
            var imported = 0
            for (uri in uris) {
                val t = repo.importAudioUri(uri)
                if (t != null) {
                    if (firstTrack == null) firstTrack = t
                    imported++
                }
            }
            _isScanning.value = false
            if (imported > 0) {
                _statusMessage.value = "Added $imported audio file(s)"
                if (playerState.value.currentTrack == null && firstTrack != null) {
                    coordinator.loadAndPlayTrack(firstTrack, autoPlay = true)
                }
            } else {
                _statusMessage.value = "Could not import selected file"
            }
        }
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val count = repo.scanSafFolder(treeUri)
                _statusMessage.value = "Added $count track(s) from folder"
            } catch (e: Exception) {
                _statusMessage.value = "Folder import failed: ${e.message}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun playTrack(track: TrackEntity) {
        coordinator.loadAndPlayTrack(track, autoPlay = true)
    }

    fun playNextInQueue(trackId: String) {
        viewModelScope.launch {
            val currentId = playerState.value.currentTrack?.id
            val existing = queueItems.value.map { it.trackId }.toMutableList()
            existing.remove(trackId)
            val insertIdx = if (currentId != null) {
                val idx = existing.indexOf(currentId)
                if (idx >= 0) idx + 1 else 0
            } else 0
            existing.add(insertIdx, trackId)
            repo.replaceQueue(existing)
            _statusMessage.value = "Playing next"
        }
    }

    fun addToQueue(trackId: String) {
        viewModelScope.launch {
            repo.addToQueue(trackId, queueItems.value)
            _statusMessage.value = "Added to queue"
        }
    }

    fun removeFromQueue(queueId: Long) {
        viewModelScope.launch { repo.removeFromQueue(queueId) }
    }

    // Essential Audio Processing Controls: Tempo, Pitch, Reverb

    fun setTempoPercent(tempoPercent: Float) {
        val rounded = round(tempoPercent.coerceIn(15f, 500f))
        coordinator.applyDspState(playerState.value.dspState.copy(tempoPercent = rounded))
    }

    fun adjustTempo(deltaPercent: Float) {
        setTempoPercent(playerState.value.dspState.tempoPercent + deltaPercent)
    }

    fun resetTempo() {
        setTempoPercent(100f)
    }

    fun setPitchSemitones(semitones: Float) {
        val snapped = (round(semitones.coerceIn(-24f, 24f) * 20f) / 20f)
        val clean = if (snapped == -0.0f) 0f else snapped
        coordinator.applyDspState(playerState.value.dspState.copy(pitchSemitones = clean))
    }

    fun adjustPitch(deltaSemitones: Float) {
        setPitchSemitones(playerState.value.dspState.pitchSemitones + deltaSemitones)
    }

    fun resetPitch() {
        setPitchSemitones(0f)
    }

    fun setReverbEnabled(enabled: Boolean) {
        coordinator.applyDspState(playerState.value.dspState.copy(reverbEnabled = enabled))
    }

    fun setReverbPreset(preset: ReverbPreset) {
        coordinator.applyDspState(
            playerState.value.dspState.copy(
                reverbEnabled = true,
                reverbPreset = preset
            )
        )
    }

    fun resetReverb() {
        coordinator.applyDspState(
            playerState.value.dspState.copy(
                reverbEnabled = false,
                reverbPreset = ReverbPreset.STUDIO
            )
        )
    }

    fun resetAllEffects() {
        coordinator.applyDspState(AudioProcessingState())
    }

    companion object {
        fun filterByQuery(tracks: List<TrackEntity>, query: String): List<TrackEntity> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return tracks
            return tracks.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }

        fun sortTracks(tracks: List<TrackEntity>, order: SortOrder): List<TrackEntity> = when (order) {
            SortOrder.TITLE_ASC -> tracks.sortedBy { it.title.lowercase() }
            SortOrder.TITLE_DESC -> tracks.sortedByDescending { it.title.lowercase() }
            SortOrder.MODIFIED_NEWEST -> tracks.sortedByDescending { it.lastModifiedMs }
            SortOrder.MODIFIED_OLDEST -> tracks.sortedBy { it.lastModifiedMs }
        }
    }
}
