package com.example.musicspeed.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.entity.PlaybackHistoryEntity
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MusicRepository(
    private val context: Context,
    db: AppDatabase
) {
    private val trackDao = db.trackDao()
    private val extrasDao = db.libraryExtrasDao()

    val allTracks: Flow<List<TrackEntity>> = trackDao.observeAllTracks()
    val queueItems: Flow<List<QueueItemEntity>> = extrasDao.observeQueue()

    suspend fun scanDeviceMediaStoreIncremental(): Int = withContext(Dispatchers.IO) {
        val existingMap = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
        val found = mutableListOf<TrackEntity>()
        val activeMediaStoreUris = HashSet<String>()

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED
        )

        val selection = "${MediaStore.Audio.Media.DURATION} > 500"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val isMusicCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                val uriStr = uri.toString()
                activeMediaStoreUris.add(uriStr)

                val modMs = cursor.getLong(modCol) * 1000L
                val existing = existingMap[uriStr]
                if (existing != null && existing.lastModifiedMs == modMs) {
                    continue
                }

                val rawArtist = cursor.getString(artistCol)?.trim()
                val artist = if (rawArtist.isNullOrBlank() || rawArtist.equals("<unknown>", ignoreCase = true)) {
                    "<unknown artist>"
                } else {
                    rawArtist
                }
                val rawAlbum = cursor.getString(albumCol)?.trim()
                val album = if (rawAlbum.isNullOrBlank() || rawAlbum.equals("<unknown>", ignoreCase = true)) {
                    "<unknown album>"
                } else {
                    rawAlbum
                }
                val mime = cursor.getString(mimeCol) ?: "audio/*"
                val format = mime.substringAfter('/').uppercase()
                    .replace("MPEG", "MP3")
                    .replace("MP4", "M4A")
                val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                val isMusicFlag = cursor.getInt(isMusicCol) != 0 || durationMs >= 30_000L

                found += TrackEntity(
                    id = existing?.id ?: "ms_$mediaId",
                    uriString = uriStr,
                    title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track",
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    format = format,
                    sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                    isMusic = isMusicFlag,
                    dateAddedMs = cursor.getLong(addedCol) * 1000L,
                    lastModifiedMs = modMs
                )
            }
        }

        // Remove stale MediaStore entries whose files were deleted outside the app
        val staleIds = existingMap.values
            .filter { it.id.startsWith("ms_") && it.uriString !in activeMediaStoreUris }
            .map { it.id }
        if (staleIds.isNotEmpty()) {
            trackDao.deleteTracksByIds(staleIds)
        }

        if (found.isNotEmpty()) {
            trackDao.upsertTracks(found)
        }
        found.size
    }

    suspend fun importAudioUri(uri: Uri): TrackEntity? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        var displayName = "Audio File"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }

        val retriever = android.media.MediaMetadataRetriever()
        var title = displayName.substringBeforeLast('.')
        var artist = "<unknown artist>"
        var album = "<unknown album>"
        var durationMs = 0L
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }?.let { artist = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }?.let { album = it }
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val ext = displayName.substringAfterLast('.', "AUDIO").uppercase()
        val now = System.currentTimeMillis()
        val id = "saf_${uri.toString().hashCode().toUInt()}"
        val entity = TrackEntity(
            id = id,
            uriString = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            format = ext,
            sizeBytes = size,
            isMusic = true,
            dateAddedMs = now,
            lastModifiedMs = now
        )
        trackDao.upsertTrack(entity)
        entity
    }

    suspend fun scanSafFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        var count = 0
        val audioExts = setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "wma")
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val pendingDirs = ArrayDeque<String>()
        pendingDirs.add(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        while (pendingDirs.isNotEmpty()) {
            val dirId = pendingDirs.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: ""
                    val mime = cursor.getString(mimeCol) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pendingDirs.add(docId)
                    } else {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext in audioExts || mime.startsWith("audio/")) {
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            importAudioUri(fileUri)
                            count++
                        }
                    }
                }
            }
        }
        count
    }

    suspend fun recordPlayback(trackId: String, positionMs: Long = 0L) = withContext(Dispatchers.IO) {
        extrasDao.upsertHistory(
            PlaybackHistoryEntity(
                trackId = trackId,
                playedAtMs = System.currentTimeMillis(),
                lastPositionMs = positionMs
            )
        )
    }

    suspend fun replaceQueue(trackIds: List<String>) = withContext(Dispatchers.IO) {
        extrasDao.clearQueue()
        extrasDao.insertQueueItems(trackIds.mapIndexed { index, id ->
            QueueItemEntity(trackId = id, position = index)
        })
    }

    suspend fun addToQueue(trackId: String, currentQueue: List<QueueItemEntity>) = withContext(Dispatchers.IO) {
        val nextPos = (currentQueue.maxOfOrNull { it.position } ?: -1) + 1
        extrasDao.insertQueueItems(listOf(QueueItemEntity(trackId = trackId, position = nextPos)))
    }

    suspend fun removeFromQueue(queueId: Long) = withContext(Dispatchers.IO) {
        extrasDao.removeQueueItem(queueId)
    }
}
