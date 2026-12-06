package com.example.musicspeed.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SortOrder(val label: String) {
    TITLE_ASC("Title (A to Z)"),
    TITLE_DESC("Title (Z to A)"),
    MODIFIED_NEWEST("Modified (newest first)"),
    MODIFIED_OLDEST("Modified (oldest first)")
}

@Serializable
enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

@Serializable
enum class AppThemeMode(val displayName: String) {
    BLACK("Pure Black"),
    DARK_BLUE("Dark Blue")
}

@Serializable
enum class ReverbPreset(
    val displayName: String,
    val roomSize: Float,
    val damping: Float,
    val mix: Float
) {
    SMALL_ROOM("Small Room", 0.35f, 0.55f, 0.18f),
    STUDIO("Studio", 0.52f, 0.45f, 0.24f),
    HALL("Concert Hall", 0.76f, 0.40f, 0.34f),
    CATHEDRAL("Cathedral", 0.90f, 0.32f, 0.42f)
}

@Serializable
data class AudioProcessingState(
    val tempoPercent: Float = 100f,
    val pitchSemitones: Float = 0f,
    val reverbEnabled: Boolean = false,
    val reverbPreset: ReverbPreset = ReverbPreset.STUDIO
)
