package com.example.musicspeed

import android.app.Application
import com.example.musicspeed.data.datastore.SettingsRepository
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.repository.MusicRepository
import com.example.musicspeed.playback.PlaybackCoordinator

class MusicSpeedApplication : Application() {
    val database by lazy { AppDatabase.getInstance(this) }
    val settingsRepository by lazy { SettingsRepository(this) }
    val musicRepository by lazy { MusicRepository(this, database) }
    val playbackCoordinator by lazy { PlaybackCoordinator(this, musicRepository, settingsRepository) }
}
