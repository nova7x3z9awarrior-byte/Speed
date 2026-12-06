package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.data.local.AppDatabase
import com.example.musicspeed.data.local.entity.QueueItemEntity
import com.example.musicspeed.data.local.entity.TrackEntity
import com.example.ui.theme.MusicSpeedTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MusicSpeedRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `compact effect slider row updates value and resets cleanly`() {
        var tempo by mutableFloatStateOf(100f)

        composeRule.setContent {
            MusicSpeedTheme {
                CompactEffectSliderRow(
                    label = "Tempo",
                    value = tempo,
                    minValue = 15f,
                    maxValue = 500f,
                    defaultValue = 100f,
                    step = 1f,
                    formattedValue = "${tempo.toInt()}%",
                    onValueChange = { tempo = it },
                    testTagPrefix = "tempo",
                    unitSuffix = "%",
                    decimals = 0
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tempo_value_button").assertTextContains("100%")

        tempo = 150f
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tempo_value_button").assertTextContains("150%")

        composeRule.onNodeWithTag("tempo_reset_button").performClick()
        composeRule.waitForIdle()
        assertEquals(100f, tempo, 0.01f)
    }

    @Test
    fun `room database persists tracks and playback queue`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val track = TrackEntity(
                id = "t1",
                uriString = "file:///music/test.mp3",
                title = "Studio Test",
                artist = "<unknown artist>",
                album = "<unknown album>",
                durationMs = 180_000L,
                format = "MP3",
                sizeBytes = 4_200_000L,
                isMusic = true
            )
            db.trackDao().upsertTrack(track)
            assertEquals("Studio Test", db.trackDao().getTrackById("t1")?.title)

            db.libraryExtrasDao().insertQueueItems(listOf(QueueItemEntity(trackId = "t1", position = 0)))
            val queue = db.libraryExtrasDao().observeQueue().first()
            assertEquals(1, queue.size)
            assertEquals("t1", queue.first().trackId)
        } finally {
            db.close()
        }
    }
}
