package com.example.musicspeed.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val format: String,
    val sizeBytes: Long,
    val isMusic: Boolean = true,
    val dateAddedMs: Long = System.currentTimeMillis(),
    val lastModifiedMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey val trackId: String,
    val playedAtMs: Long = System.currentTimeMillis(),
    val lastPositionMs: Long = 0L
)

@Entity(tableName = "playback_queue")
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val queueId: Long = 0L,
    val trackId: String,
    val position: Int
)
